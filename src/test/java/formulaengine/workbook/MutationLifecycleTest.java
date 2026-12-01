package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import formulaengine.eval.Evaluator;
import formulaengine.eval.FormulaEvaluator;
import formulaengine.value.EmptyValue;
import formulaengine.value.NumberValue;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Життєвий цикл мутації: що відбувається, коли виклик приходить зі слухача, і коли збій — це {@link Error},
 * а не {@link RuntimeException}. Кожен тест перевіряє одну поведінку.
 */
class MutationLifecycleTest {

    private Workbook book;
    private Sheet s;

    @BeforeEach
    void setUp() {
        book = new Workbook();
        s = book.addSheet("S");
    }

    @AfterEach
    void valuesMatchRecalculationFromScratch() {
        FromScratch.assertMatches(book);
    }

    private static NumberValue num(double v) {
        return new NumberValue(v);
    }

    private static ChangeSet changesOf(SetCellResult result) {
        return Results.accepted(result).changes();
    }

    /** Слухач, що один раз після першої події записує вказану клітинку. */
    private void writeOnFirstEvent(String cell, String input) {
        boolean[] written = {false};
        book.subscribe(changes -> {
            if (!written[0]) {
                written[0] = true;
                s.setCell(cell, input);
            }
        });
    }

    /** Обчислювач, що кидає {@link Error} на кожній формулі, поки {@code failing[0]}. */
    private static Evaluator failingWithAnError(boolean[] failing) {
        FormulaEvaluator real = new FormulaEvaluator();
        return (ast, origin, cells) -> {
            if (failing[0]) {
                throw new OutOfMemoryError("injected");
            }
            return real.evaluate(ast, origin, cells);
        };
    }

    // ---- виклики зі слухача

    @Test
    void aCellWrittenByAListenerIsRecalculatedForItsDependents() {
        s.setCell("C1", "=[.B1]*2");
        writeOnFirstEvent("B1", "5");
        s.setCell("A1", "1");
        assertThat(s.getValue("C1")).isEqualTo(num(10));
    }

    @Test
    void aCellWrittenByAListenerIsItsOwnUndoStep() {
        writeOnFirstEvent("B1", "5");
        s.setCell("A1", "1");
        assertThat(book.history()).containsExactly("Set S!B1", "Set S!A1");
    }

    @Test
    void undoingEveryStepRemovesACellWrittenByAListener() {
        writeOnFirstEvent("B1", "5");
        s.setCell("A1", "1");
        while (book.undo()) {
            // скасовуємо все, що є в журналі
        }
        assertThat(s.cells()).isEmpty();
    }

    @Test
    void theWriteFromAListenerIsReportedToEveryListenerAfterTheEventThatCausedIt() {
        List<List<String>> first = new ArrayList<>();
        List<List<String>> second = new ArrayList<>();
        writeOnFirstEvent("B1", "5");
        book.subscribe(changes -> first.add(changes.changes().stream().map(c -> c.cell().toString()).toList()));
        book.subscribe(changes -> second.add(changes.changes().stream().map(c -> c.cell().toString()).toList()));
        s.setCell("A1", "1");
        assertThat(first).containsExactly(List.of("S!A1"), List.of("S!B1"));
        assertThat(second).isEqualTo(first);
    }

    @Test
    void aListenerThatWritesOnEveryEventDoesNotRecurseInsideTheNotification() {
        int[] depth = {0};
        int[] deepest = {0};
        int[] calls = {0};
        book.subscribe(changes -> {
            depth[0]++;
            deepest[0] = Math.max(deepest[0], depth[0]);
            if (calls[0]++ < 3) {
                s.setCell("B1", String.valueOf(calls[0]));
            }
            depth[0]--;
        });
        s.setCell("A1", "1");
        assertThat(deepest[0]).isEqualTo(1);
        assertThat(s.getValue("B1")).isEqualTo(num(3));
    }

    @Test
    void undoCalledFromAListenerUndoesTheOperationThatWasJustReported() {
        boolean[] done = {false};
        book.subscribe(changes -> {
            if (!done[0]) {
                done[0] = true;
                book.undo();
            }
        });
        s.setCell("A1", "1");
        assertThat(s.getCell("A1").input()).isEmpty();
        assertThat(book.canRedo()).isTrue();
    }

    @Test
    void theResultOfSetCellDescribesOnlyItsOwnChangesNotThoseOfAListenersWrite() {
        writeOnFirstEvent("B1", "5");
        ChangeSet changes = changesOf(s.setCell("A1", "1"));
        assertThat(changes.changes()).extracting(c -> c.cell().toString()).containsExactly("S!A1");
    }

    // ---- збої, що є Error

    @Test
    void anErrorDuringRecalculationLeavesNoTraceOfTheFailedWrite() {
        boolean[] failing = {false};
        Workbook b = new Workbook(failingWithAnError(failing));
        Sheet sheet = b.addSheet("S");
        sheet.setCell("A1", "1");
        failing[0] = true;
        assertThatThrownBy(() -> sheet.setCell("B1", "=[.A1]+1")).isInstanceOf(OutOfMemoryError.class);
        failing[0] = false;
        assertThat(sheet.getCell("B1")).isEqualTo(new CellView("", EmptyValue.INSTANCE, false));
    }

    @Test
    void anErrorDuringRecalculationAddsNothingToTheJournal() {
        boolean[] failing = {false};
        Workbook b = new Workbook(failingWithAnError(failing));
        Sheet sheet = b.addSheet("S");
        sheet.setCell("A1", "1");
        failing[0] = true;
        assertThatThrownBy(() -> sheet.setCell("B1", "=[.A1]+1")).isInstanceOf(OutOfMemoryError.class);
        assertThat(b.history()).containsExactly("Set S!A1");
    }

    @Test
    void afterAnErrorTheNextUndoUndoesThePreviousOperation() {
        boolean[] failing = {false};
        Workbook b = new Workbook(failingWithAnError(failing));
        Sheet sheet = b.addSheet("S");
        sheet.setCell("A1", "1");
        failing[0] = true;
        assertThatThrownBy(() -> sheet.setCell("B1", "=[.A1]+1")).isInstanceOf(OutOfMemoryError.class);
        failing[0] = false;
        b.undo();
        assertThat(sheet.cells()).isEmpty();
    }

    @Test
    void anErrorInsideATransactionActionRollsBackEverythingItDid() {
        assertThatThrownBy(() -> book.transaction("two writes", () -> {
            s.setCell("A1", "1");
            s.setCell("A2", "2");
            throw new StackOverflowError("injected");
        })).isInstanceOf(StackOverflowError.class);
        assertThat(s.cells()).isEmpty();
        assertThat(book.canUndo()).isFalse();
    }

    @Test
    void anErrorSwallowedInsideATransactionStillRollsBackTheTransaction() {
        boolean[] failing = {false};
        Workbook b = new Workbook(failingWithAnError(failing));
        Sheet sheet = b.addSheet("S");
        assertThatThrownBy(() -> b.transaction("swallow", () -> {
            sheet.setCell("A1", "1");
            failing[0] = true;
            try {
                sheet.setCell("B1", "=[.A1]+1");
                sheet.getValue("B1");
            } catch (OutOfMemoryError swallowed) {
                // викликач проковтнув помилку й іде далі
            }
            failing[0] = false;
            sheet.setCell("C1", "3");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(sheet.cells()).isEmpty();
        assertThat(b.canUndo()).isFalse();
    }

    @Test
    void anErrorWhileAddingASheetLeavesNoSheet() {
        boolean[] failing = {false};
        Workbook b = new Workbook(failingWithAnError(failing));
        Sheet sheet = b.addSheet("S");
        sheet.setCell("A1", "=[$Data.A1]");
        failing[0] = true;
        assertThatThrownBy(() -> b.addSheet("Data")).isInstanceOf(OutOfMemoryError.class);
        assertThat(b.hasSheet("Data")).isFalse();
    }

    @Test
    void anErrorThrownByAListenerPropagatesButTheCommitStands() {
        boolean[] first = {true};
        book.subscribe(changes -> {
            if (first[0]) {
                first[0] = false;
                throw new StackOverflowError("injected");
            }
        });
        assertThatThrownBy(() -> s.setCell("A1", "1")).isInstanceOf(StackOverflowError.class);
        assertThat(s.getValue("A1")).isEqualTo(num(1));
        assertThat(book.history()).containsExactly("Set S!A1");
    }

    @Test
    void afterAnErrorFromAListenerLaterEventsAreStillDelivered() {
        List<ChangeSet> received = new ArrayList<>();
        boolean[] first = {true};
        book.subscribe(changes -> {
            if (first[0]) {
                first[0] = false;
                throw new StackOverflowError("injected");
            }
        });
        book.subscribe(received::add);
        assertThatThrownBy(() -> s.setCell("A1", "1")).isInstanceOf(StackOverflowError.class);
        s.setCell("A2", "2");
        assertThat(received).hasSize(1);
    }

    // ---- результат мутації всередині транзакції (DEV-27)

    @Test
    void setCellInsideATransactionIsDeferredEvenAfterAnEarlierMutationChangedValues() {
        s.setCell("A1", "1");
        s.setCell("B1", "=[.A1]");
        SetCellResult[] inside = new SetCellResult[1];
        book.transaction("tx", () -> inside[0] = s.setCell("A1", "2"));
        assertThat(inside[0]).isEqualTo(new SetCellResult.Deferred());
    }

    @Test
    void aTransactionReturnsTheChangesItCommitted() {
        s.setCell("A1", "1");
        s.setCell("B1", "=[.A1]");
        ChangeSet committed = book.transaction("tx", () -> s.setCell("A1", "2"));
        assertThat(committed.changes()).extracting(c -> c.cell().toString()).containsExactly("S!A1", "S!B1");
    }

    @Test
    void aNestedTransactionReturnsAnEmptyChangeSetBecauseTheOuterOneCommits() {
        ChangeSet[] nested = new ChangeSet[1];
        ChangeSet outer = book.transaction("outer", () -> nested[0] = book.transaction("inner", () -> s.setCell("A1", "1")));
        assertThat(nested[0].isEmpty()).isTrue();
        assertThat(outer.isEmpty()).isFalse();
    }

    @Test
    void insertRowsInsideATransactionReturnsAnEmptyChangeSetEvenAfterAnEarlierMutationChangedValues() {
        s.setCell("A1", "1");
        s.setCell("B1", "=[.A1]");
        s.setCell("A1", "7");
        ChangeSet[] inside = new ChangeSet[1];
        book.transaction("tx", () -> inside[0] = s.insertRows(1, 1));
        assertThat(inside[0].isEmpty()).isTrue();
    }
}
