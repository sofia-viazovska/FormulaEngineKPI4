package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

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

    // ---- виклики під час зміни, що триває: одна таблиця дозволів (DEV-26, DEV-28)

    // DEV-26: Додавання аркуша (відкат прибирає аркуш, доданий транзакцією)
    @Test
    void aSheetAddedInsideAFailedTransactionIsRemovedByTheRollback() {
        s.setCell("A1", "=[$Data.B1]+1");
        assertThatThrownBy(() -> book.transaction("add a sheet, then fail", () -> {
            book.addSheet("Data");
            throw new IllegalStateException("the action fails after adding the sheet");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(book.hasSheet("Data")).isFalse();
        assertThat(s.getValue("A1")).isEqualTo(new formulaengine.value.ErrorValue(formulaengine.value.ErrorCode.REF));
    }

    // DEV-26: дескриптор аркуша, що зник після відкоту, не працює: кожен виклик кидає IllegalArgumentException
    @Test
    void aSheetHandleOfARolledBackSheetRefusesEveryCallWithAClearError() {
        formulaengine.workbook.Sheet[] stale = new formulaengine.workbook.Sheet[1];
        assertThatThrownBy(() -> book.transaction("add a sheet, then fail", () -> {
            stale[0] = book.addSheet("Data");
            stale[0].setCell("A1", "1");
            throw new IllegalStateException("fails");
        })).isInstanceOf(IllegalStateException.class);
        formulaengine.ref.CellAddress a1 = formulaengine.ref.CellAddress.of("A1");
        formulaengine.ref.RangeAddress range = new formulaengine.ref.RangeAddress(a1, a1);
        assertThatThrownBy(() -> stale[0].getValue("A1")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no such sheet");
        assertThatThrownBy(() -> stale[0].getCell("A1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> stale[0].setCell("A1", "2")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> stale[0].clear(a1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> stale[0].cells()).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> stale[0].insertRows(1, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> stale[0].deleteRows(1, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> stale[0].insertColumns(1, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> stale[0].deleteColumns(1, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> stale[0].fill(range, range)).isInstanceOf(IllegalArgumentException.class);
        // книга після цього цілком придатна: те саме ім'я можна використати знову
        book.addSheet("Data").setCell("A1", "5");
        assertThat(book.sheet("Data").getValue("A1")).isEqualTo(num(5));
    }

    @Test
    void aTransactionThatAddedASheetAndFailedCanBeRepeatedWithoutADuplicateSheetError() {
        Runnable addAndFail = () -> assertThatThrownBy(() -> book.transaction("import", () -> {
            book.addSheet("Data");
            throw new IllegalStateException("fails");
        })).hasMessage("fails");
        addAndFail.run();
        addAndFail.run();
        assertThat(book.sheetNames()).containsExactly("S");
    }

    @Test
    void aSheetAddedInsideACommittedTransactionStaysAndRecalculatesTheFormulasThatNamedIt() {
        s.setCell("A1", "=[$Data.B1]+1");
        book.transaction("import", () -> book.addSheet("Data").setCell("B1", "4"));
        assertThat(s.getValue("A1")).isEqualTo(num(5));
    }

    @Test
    void aTraceListenerMayReadWhileTheWorkbookRecalculates() {
        s.setCell("A1", "1");
        s.setCell("B1", "=[.A1]");
        List<Object> read = new ArrayList<>();
        book.setTrace((cell, circular) -> read.add(s.getValue("A1")));
        s.setCell("A1", "2");
        assertThat(read).containsExactly(num(2));
    }

    @Test
    void aTraceListenerSeesEveryRecalculatedCellInOrderAndWhetherItIsCyclic() {
        s.setCell("A1", "1");
        s.setCell("B1", "=[.A1]+1");
        List<String> seen = new ArrayList<>();
        book.setTrace((cell, circular) -> seen.add(cell.address() + (circular ? " cyclic" : "")));
        s.setCell("A1", "2");
        assertThat(seen).containsExactly("B1");
        seen.clear();
        s.setCell("C1", "=[.C2]");
        s.setCell("C2", "=[.C1]");
        assertThat(seen).anySatisfy(x -> assertThat(x).endsWith("cyclic"));
        assertThat(seen).anySatisfy(x -> assertThat(x).doesNotEndWith("cyclic"));
        book.setTrace(null);
        seen.clear();
        s.setCell("A1", "3");
        assertThat(seen).as("після setTrace(null) трасування вимкнено").isEmpty();
    }

    @Test
    void afterATraceListenerFailureTheBookAcceptsWritesAgain() {
        s.setCell("A1", "1");
        s.setCell("B1", "=[.A1]");
        boolean[] fail = {true};
        book.setTrace((cell, circular) -> {
            if (fail[0]) {
                throw new IllegalStateException("trace failed");
            }
        });
        assertThatThrownBy(() -> s.setCell("A1", "2")).isInstanceOf(IllegalStateException.class);
        assertThat(s.getValue("A1")).isEqualTo(num(1));
        fail[0] = false;
        assertThat(s.setCell("A1", "5").isAccepted()).isTrue();
        assertThat(s.getValue("B1")).isEqualTo(num(5));
    }

    @Test
    void aTraceListenerWriteIsRefusedWithAMessageThatNamesThePhase() {
        s.setCell("A1", "1");
        s.setCell("B1", "=[.A1]");
        s.setCell("D1", "=[.C1]*10");
        Throwable[] refused = new Throwable[1];
        book.setTrace((cell, circular) -> {
            if (refused[0] == null) {
                refused[0] = catchThrowable(() -> s.setCell("C1", "=[.A1]+100"));
            }
        });
        s.setCell("A1", "2");
        assertThat(refused[0]).isInstanceOf(IllegalStateException.class).hasMessageContaining("recalculating");
        assertThat(s.getCell("C1").input()).isEmpty();
        assertThat(s.getValue("D1")).isEqualTo(num(0));
    }

    @Test
    void aTraceListenerThatDoesNotCatchTheRefusalRollsTheWholeChangeBack() {
        s.setCell("A1", "1");
        s.setCell("B1", "=[.A1]");
        book.setTrace((cell, circular) -> s.setCell("C1", "5"));
        assertThatThrownBy(() -> s.setCell("A1", "2")).isInstanceOf(IllegalStateException.class);
        assertThat(s.getCell("A1").input()).isEqualTo("1");
        assertThat(s.getValue("B1")).isEqualTo(num(1));
    }

    @Test
    void aTraceListenerThatClearsAFormulaCellStillWaitingForItsTurnIsRefusedNotAnInternalError() {
        s.setCell("A1", "1");
        s.setCell("B1", "=[.A1]+1");
        s.setCell("C1", "=[.B1]+1");
        Throwable[] refused = new Throwable[1];
        book.setTrace((cell, circular) -> {
            if (refused[0] == null) {
                refused[0] = catchThrowable(() -> s.setCell("C1", ""));
            }
        });
        s.setCell("A1", "2");
        assertThat(refused[0]).isInstanceOf(IllegalStateException.class);
        assertThat(s.getValue("C1")).isEqualTo(num(4));
    }

    @Test
    void aFailedNestedTransactionFailsTheOuterOneAndNeitherWriteIsCommitted() {
        Throwable outer = catchThrowable(() -> book.transaction("outer", () -> {
            s.setCell("A1", "1");
            catchThrowable(() -> book.transaction("inner", () -> {
                s.setCell("A2", "2");
                throw new IllegalArgumentException("the inner action fails");
            }));
        }));
        assertThat(outer).isInstanceOf(IllegalStateException.class);
        assertThat(s.getCell("A1").input()).isEmpty();
        assertThat(s.getCell("A2").input()).isEmpty();
        assertThat(book.canUndo()).isFalse();
    }

    @Test
    void historyAndSavingAreRefusedInsideATransactionAndAnEmptyChangeSetMeansDeferred() {
        s.setCell("A1", "1");
        book.versions().save("v1");
        book.undo();
        book.transaction("tx", () -> {
            assertThatThrownBy(() -> book.undo()).isInstanceOf(IllegalStateException.class).hasMessageContaining("inside a transaction");
            assertThatThrownBy(() -> book.redo()).isInstanceOf(IllegalStateException.class).hasMessageContaining("inside a transaction");
            assertThatThrownBy(() -> book.versions().save("v2")).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> book.save(new java.io.ByteArrayOutputStream())).isInstanceOf(IllegalStateException.class);
            assertThat(s.setCell("A2", "2")).isInstanceOf(SetCellResult.Deferred.class);
            assertThat(s.insertRows(1, 1).isEmpty()).isTrue();
            assertThat(book.transaction("nested", () -> s.setCell("A3", "3")).isEmpty()).isTrue();
        });
        assertThat(book.history()).as("одна операція транзакції (setCell A1 скасовано)").hasSize(1);
    }

    @Test
    void listenersSeeTheEventsOfTwoListenerWritesInTheOrderTheyWereCommitted() {
        book.subscribe(changes -> {
            if (changes.changes().get(0).cell().toString().equals("S!A1")) {
                s.setCell("B1", "1");
                s.setCell("C1", "2");
            }
        });
        List<String> seen = new ArrayList<>();
        book.subscribe(changes -> seen.add(changes.changes().get(0).cell().toString()));
        s.setCell("A1", "1");
        assertThat(seen).containsExactly("S!A1", "S!B1", "S!C1");
    }

    @Test
    void savingToANullStreamIsANullPointerEvenInsideATransaction() {
        assertThatThrownBy(() -> book.save(null)).isInstanceOf(NullPointerException.class);
        book.transaction("tx", () ->
                assertThatThrownBy(() -> book.save(null)).as("перевірка аргументу йде перед перевіркою стану").isInstanceOf(NullPointerException.class));
    }

    @Test
    void savingToAFileInsideATransactionIsRefusedAndWritesNothing(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
        java.nio.file.Path file = dir.resolve("book.json");
        book.transaction("tx", () ->
                assertThatThrownBy(() -> book.saveToFile(file)).isInstanceOf(IllegalStateException.class).hasMessageContaining("inside a transaction"));
        assertThat(file).doesNotExist();
        assertThat(dir.toFile().list()).as("ні файлу, ні тимчасового файлу").isEmpty();
    }

    @Test
    void anErrorThrownByAListenerDropsTheEventsStillWaitingAndLaterChangesAreDeliveredAlone() {
        List<String> seen = new ArrayList<>();
        boolean[] first = {true};
        book.subscribe(changes -> {
            if (first[0]) {
                first[0] = false;
                s.setCell("B1", "2"); // стає в чергу за поточною подією
                throw new StackOverflowError("injected by the listener");
            }
        });
        book.subscribe(changes -> changes.changes().forEach(change -> seen.add(change.cell().address().toString())));
        assertThatThrownBy(() -> s.setCell("A1", "1")).isInstanceOf(StackOverflowError.class);
        seen.clear();
        s.setCell("C1", "3");
        assertThat(seen).as("лише подія C1: подія B1, що чекала в черзі, відкинута, а не доставлена згодом").containsExactly("C1");
        assertThat(s.getCell("B1").input()).as("сама клітинка B1 записана").isEqualTo("2");
    }

    @Test
    void aListenerThatUnsubscribesItselfDuringDeliveryDoesNotHideTheEventFromTheNext() {
        List<String> seen = new ArrayList<>();
        Runnable[] unsubscribe = new Runnable[1];
        unsubscribe[0] = book.subscribe(change -> {
            seen.add("first");
            unsubscribe[0].run();
        });
        book.subscribe(change -> seen.add("second"));
        s.setCell("A1", "1");
        s.setCell("A1", "2");
        assertThat(seen).as("перший слухач бачить одну подію, другий — обидві").containsExactly("first", "second", "second");
    }

    // DEV-28: підписка й відписка під час доставки діють з наступної події, а не з поточної
    @Test
    void aListenerRemovedByAnotherListenerStillGetsTheEventInProgressButNotTheNextOne() {
        List<String> seen = new ArrayList<>();
        Runnable[] removeSecond = new Runnable[1];
        book.subscribe(change -> {
            seen.add("first " + change.changes().get(0).cell().address());
            removeSecond[0].run();
        });
        removeSecond[0] = book.subscribe(change -> seen.add("second " + change.changes().get(0).cell().address()));
        s.setCell("A1", "1");
        s.setCell("B1", "2");
        assertThat(seen).containsExactly("first A1", "second A1", "first B1");
    }

    @Test
    void aListenerAddedDuringDeliveryMissesTheEventInProgressAndGetsTheEventsQueuedAfterIt() {
        List<String> late = new ArrayList<>();
        boolean[] added = {false};
        book.subscribe(change -> {
            if (!added[0]) {
                added[0] = true;
                book.subscribe(c -> late.add(c.changes().get(0).cell().address().toString()));
                s.setCell("B1", "2"); // подія B1 стає в чергу за поточною: нова підписка її вже бачить
            }
        });
        s.setCell("A1", "1");
        s.setCell("C1", "3");
        assertThat(late).as("A1 пропущено, B1 з черги й C1 після").containsExactly("B1", "C1");
    }

    @Test
    void severalQueuedEventsAreDeliveredInCommitOrderToEveryListenerEvenWhenOneUnsubscribesBetweenThem() {
        List<String> first = new ArrayList<>();
        List<String> second = new ArrayList<>();
        Runnable[] stop = new Runnable[1];
        book.subscribe(change -> {
            if (change.changes().get(0).cell().address().toString().equals("A1")) {
                s.setCell("B1", "1");
                s.setCell("C1", "2");
                s.setCell("D1", "3");
            }
        });
        stop[0] = book.subscribe(change -> {
            String cell = change.changes().get(0).cell().address().toString();
            first.add(cell);
            if (cell.equals("B1")) {
                stop[0].run(); // відписується посеред черги з чотирьох подій
            }
        });
        book.subscribe(change -> second.add(change.changes().get(0).cell().address().toString()));
        s.setCell("A1", "0");
        assertThat(first).containsExactly("A1", "B1");
        assertThat(second).containsExactly("A1", "B1", "C1", "D1");
        s.setCell("E1", "4");
        assertThat(first).as("після відписки нових подій немає").containsExactly("A1", "B1");
        assertThat(second).endsWith("E1");
    }

    @Test
    void aListenerThatReplacesItsOwnSubscriptionIsNotCalledAgainThroughTheOldOne() {
        List<String> seen = new ArrayList<>();
        Runnable[] current = new Runnable[1];
        ChangeListener resubscribing = change -> {
            seen.add(change.changes().get(0).cell().address().toString());
            current[0].run();
            current[0] = book.subscribe(this::unused);
        };
        current[0] = book.subscribe(resubscribing);
        s.setCell("A1", "1");
        s.setCell("B1", "2");
        assertThat(seen).as("перша підписка скасована під час першої події, нова — інший слухач").containsExactly("A1");
    }

    private void unused(ChangeSet changes) {
        // слухач, що нічого не робить: потрібен, щоб підписатися знову
    }

    // DEV-26: дескриптор прив'язаний до аркуша, а не до імені: повторне використання імені його не оживляє
    @Test
    void aSheetHandleOfARolledBackSheetStaysDeadWhenTheNameIsUsedAgain() {
        Sheet[] stale = new Sheet[1];
        assertThatThrownBy(() -> book.transaction("add a sheet, then fail", () -> {
            stale[0] = book.addSheet("Data");
            throw new IllegalStateException("fails");
        })).isInstanceOf(IllegalStateException.class);
        Sheet again = book.addSheet("Data");
        again.setCell("A1", "5");
        assertThatThrownBy(() -> stale[0].getValue("A1")).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no such sheet");
        assertThatThrownBy(() -> stale[0].setCell("A1", "9")).isInstanceOf(IllegalArgumentException.class);
        assertThat(stale[0].name()).isEqualTo("Data");
        assertThat(again.getValue("A1")).isEqualTo(num(5));
        assertThat(book.sheet("Data").getValue("A1")).isEqualTo(num(5));
        // дескриптор аркуша, що пережив транзакцію, і дескриптор, отриманий за іменем, працюють
        Sheet[] kept = new Sheet[1];
        book.transaction("add a sheet", () -> kept[0] = book.addSheet("Other"));
        kept[0].setCell("A1", "1");
        assertThat(book.sheet("Other").getValue("A1")).isEqualTo(num(1));
    }

    @Test
    void anEmptyTransactionRecalculatesNothingEvenWhenTheBookHasForcedFormulas() {
        s.setCell("A1", "==1"); // перераховується щоразу, коли щось змінилося
        int[] calls = {0};
        book.setTrace((cell, circular) -> calls[0]++);
        book.transaction("nothing", () -> { });
        assertThat(calls[0]).as("порожня транзакція нічого не змінила").isZero();
        s.setCell("B1", "5");
        assertThat(calls[0]).as("а справжня зміна перераховує і примусову формулу").isEqualTo(1);
    }

    @Test
    void aFormulaWrittenOverAnExistingOneKeepsTheOldValueUntilTheRecalculationReachesIt() {
        s.setCell("B1", "=4");
        List<Object> seen = new ArrayList<>();
        book.setTrace((cell, circular) -> {
            if (cell.address().toString().equals("A1")) {
                seen.add(s.getValue("B1"));
            }
        });
        book.transaction("two writes", () -> {
            s.setCell("B1", "=9");
            s.setCell("A1", "=7");
        });
        assertThat(seen).hasSize(1);
        assertThat(seen.get(0)).as("B1 перераховується після A1 у цьому плані, тож досі зберігає старе значення").isEqualTo(num(4));
    }
}
