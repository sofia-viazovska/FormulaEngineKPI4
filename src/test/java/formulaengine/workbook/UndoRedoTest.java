package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import formulaengine.ref.CellAddress;
import formulaengine.ref.CellRef;
import formulaengine.value.EmptyValue;
import formulaengine.value.ErrorCode;
import formulaengine.value.ErrorValue;
import formulaengine.value.NumberValue;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** U/G-тести скасування, повторення й транзакцій. */
class UndoRedoTest {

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

    private static CellRef key(String a1) {
        return new CellRef("S", CellAddress.of(a1));
    }

    @Test
    void nothingToUndoOrRedoInANewBook() {
        assertThat(book.canUndo()).isFalse();
        assertThat(book.canRedo()).isFalse();
        assertThat(book.undo()).isFalse();
        assertThat(book.redo()).isFalse();
        assertThat(book.undoLabel()).isEmpty();
        assertThat(book.redoLabel()).isEmpty();
        assertThat(book.history()).isEmpty();
    }

    @Test
    void undoRestoresTheInputAndEverythingThatDependsOnIt() {
        s.setCell("A1", "1");
        s.setCell("B1", "=[.A1]+1");
        s.setCell("A1", "10");
        assertThat(s.getValue("B1")).isEqualTo(num(11));
        assertThat(book.undo()).isTrue();
        assertThat(s.getCell("A1").input()).isEqualTo("1");
        assertThat(s.getValue("B1")).isEqualTo(num(2));
        assertThat(book.redo()).isTrue();
        assertThat(s.getValue("A1")).isEqualTo(num(10));
        assertThat(s.getValue("B1")).isEqualTo(num(11));
    }

    @Test
    void undoingTheCreationOfACellEmptiesItAndRedoRestoresIt() {
        s.setCell("A1", "x");
        book.undo();
        assertThat(s.getCell("A1")).isEqualTo(new CellView("", EmptyValue.INSTANCE, false));
        assertThat(s.cells()).isEmpty();
        book.redo();
        assertThat(s.getCell("A1").input()).isEqualTo("x");
    }

    @Test
    void undoingAClearBringsTheCellBackWithItsFormula() {
        s.setCell("A1", "2");
        s.setCell("B1", "=[.A1]*3");
        s.clear(CellAddress.of("B1"));
        book.undo();
        assertThat(s.getCell("B1")).isEqualTo(new CellView("=[.A1]*3", num(6), true));
        s.setCell("A1", "5");
        assertThat(s.getValue("B1")).as("залежність повернулась у граф").isEqualTo(num(15));
    }

    @Test
    void manyStepsUndoInReverseAndRedoForward() {
        s.setCell("A1", "1");
        s.setCell("A1", "2");
        s.setCell("A1", "3");
        assertThat(book.history()).containsExactly("Set S!A1", "Set S!A1", "Set S!A1");
        book.undo();
        book.undo();
        assertThat(s.getValue("A1")).isEqualTo(num(1));
        assertThat(book.undoLabel()).contains("Set S!A1");
        assertThat(book.redoLabel()).contains("Set S!A1");
        book.undo();
        assertThat(s.getValue("A1")).isEqualTo(EmptyValue.INSTANCE);
        assertThat(book.canUndo()).isFalse();
        book.redo();
        book.redo();
        book.redo();
        assertThat(s.getValue("A1")).isEqualTo(num(3));
        assertThat(book.canRedo()).isFalse();
    }

    @Test
    void aNewMutationClearsRedo() {
        s.setCell("A1", "1");
        book.undo();
        assertThat(book.canRedo()).isTrue();
        s.setCell("A1", "2");
        assertThat(book.canRedo()).isFalse();
        assertThat(book.redo()).isFalse();
    }

    @Test
    void aRejectedInputAndAnInputWithNoEffectLeaveTheJournalAlone() {
        s.setCell("A1", "1");
        s.setCell("A2", "=(");
        s.setCell("A1", "1");
        s.clear(CellAddress.of("Z9"));
        assertThat(book.history()).hasSize(1);
        s.setCell("A1", "2");
        book.undo();
        s.setCell("A3", "=(");
        assertThat(book.canRedo()).as("відхилений ввід не очищає redo").isTrue();
    }

    @Test
    void undoAndRedoRaiseOneEventEachWithOnlyRealChanges() {
        s.setCell("A1", "1");
        s.setCell("B1", "=[.A1]+1");
        s.setCell("A1", "5");
        List<ChangeSet> events = new ArrayList<>();
        book.subscribe(events::add);
        book.undo();
        book.redo();
        assertThat(events).hasSize(2);
        assertThat(events.get(0).changes()).containsExactly(
                new ChangeSet.Change(key("A1"), num(5), num(1)), new ChangeSet.Change(key("B1"), num(6), num(2)));
        assertThat(events.get(1).changes()).containsExactly(
                new ChangeSet.Change(key("A1"), num(1), num(5)), new ChangeSet.Change(key("B1"), num(2), num(6)));
    }

    @Test
    void undoRecalculatesOnlyWhatDependsOnTheRestoredCells() {
        s.setCell("A1", "1");
        s.setCell("B1", "=[.A1]+1");
        s.setCell("X1", "=[.Y1]");
        s.setCell("A1", "5");
        List<CellRef> trace = new ArrayList<>();
        book.setTrace((cell, circular) -> trace.add(cell));
        book.undo();
        assertThat(trace).containsExactly(key("B1"));
    }

    @Test
    void undoingTheEditThatClosedACycleRestoresTheValues() {
        s.setCell("A1", "1");
        s.setCell("A2", "=[.A1]+1");
        s.setCell("A1", "=[.A2]");
        assertThat(s.getValue("A2")).isEqualTo(new ErrorValue(ErrorCode.CIRCULAR));
        book.undo();
        assertThat(s.getValue("A1")).isEqualTo(num(1));
        assertThat(s.getValue("A2")).isEqualTo(num(2));
        book.redo();
        assertThat(s.getValue("A2")).isEqualTo(new ErrorValue(ErrorCode.CIRCULAR));
    }

    @Test
    void undoAndRedoAreRejectedInsideATransaction() {
        s.setCell("A1", "1");
        book.undo();
        assertThatThrownBy(() -> book.transaction("t", book::undo)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> book.transaction("t", book::redo)).isInstanceOf(IllegalStateException.class);
        assertThat(book.canRedo()).isTrue();
        assertThat(s.getCell("A1").input()).isEmpty();
    }

    // ---- транзакції

    @Test
    void aTransactionIsOneUndoStepOneEventAndOneRecalculation() {
        s.setCell("D1", "=SUM([.A1:.C1])");
        List<ChangeSet> events = new ArrayList<>();
        List<CellRef> trace = new ArrayList<>();
        book.subscribe(events::add);
        book.setTrace((cell, circular) -> trace.add(cell));
        book.transaction("fill row", () -> {
            s.setCell("A1", "1");
            s.setCell("B1", "2");
            s.setCell("C1", "3");
        });
        assertThat(events).hasSize(1);
        assertThat(events.get(0).changes()).extracting(ChangeSet.Change::cell)
                .containsExactly(key("A1"), key("B1"), key("C1"), key("D1"));
        assertThat(trace).as("D1 перерахована один раз").containsExactly(key("D1"));
        assertThat(s.getValue("D1")).isEqualTo(num(6));
        assertThat(book.history()).containsExactly("fill row", "Set S!D1");
        book.undo();
        assertThat(s.cells().keySet()).containsExactly(CellAddress.of("D1"));
        assertThat(s.getValue("D1")).isEqualTo(num(0));
        book.redo();
        assertThat(s.getValue("D1")).isEqualTo(num(6));
    }

    @Test
    void valuesReadInsideATransactionAreAlreadyConsistent() {
        s.setCell("B1", "=[.A1]*2");
        book.transaction("t", () -> {
            s.setCell("A1", "4");
            assertThat(s.getValue("B1")).isEqualTo(num(8));
            s.setCell("A1", "5");
            assertThat(s.getValue("B1")).isEqualTo(num(10));
            assertThat(s.getCell("A1").input()).isEqualTo("5");
            assertThat(s.cells()).hasSize(2);
        });
        assertThat(s.getValue("B1")).isEqualTo(num(10));
        assertThat(book.history()).containsExactly("t", "Set S!B1");
    }

    @Test
    void anExceptionInATransactionRollsEverythingBackAndRaisesNoEvent() {
        s.setCell("A1", "1");
        s.setCell("B1", "=[.A1]+1");
        List<ChangeSet> events = new ArrayList<>();
        book.subscribe(events::add);
        assertThatThrownBy(() -> book.transaction("t", () -> {
            s.setCell("A1", "100");
            s.setCell("C1", "new");
            s.getValue("B1");
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class).hasMessage("boom");
        assertThat(events).isEmpty();
        assertThat(s.getValue("A1")).isEqualTo(num(1));
        assertThat(s.getValue("B1")).isEqualTo(num(2));
        assertThat(s.getCell("C1").input()).isEmpty();
        assertThat(book.history()).containsExactly("Set S!B1", "Set S!A1");
        s.setCell("A1", "7");
        assertThat(s.getValue("B1")).isEqualTo(num(8));
    }

    @Test
    void aTransactionWithoutEffectLeavesNoStep() {
        s.setCell("A1", "1");
        book.transaction("nothing", () -> {
            s.setCell("A1", "2");
            s.setCell("A1", "1");
        });
        book.transaction("empty", () -> { });
        assertThat(book.history()).containsExactly("Set S!A1");
    }

    @Test
    void nestedTransactionsJoinTheOuterOne() {
        List<ChangeSet> events = new ArrayList<>();
        book.subscribe(events::add);
        book.transaction("outer", () -> {
            s.setCell("A1", "1");
            book.transaction("inner", () -> s.setCell("A2", "2"));
            s.setCell("A3", "3");
        });
        assertThat(events).hasSize(1);
        assertThat(book.history()).containsExactly("outer");
        book.undo();
        assertThat(s.cells()).isEmpty();
    }

    @Test
    void setCellInsideATransactionIsDeferredToTheEnclosingTransaction() {
        SetCellResult[] inside = new SetCellResult[1];
        book.transaction("t", () -> inside[0] = s.setCell("A1", "1"));
        assertThat(inside[0]).isEqualTo(new SetCellResult.Deferred());
        assertThat(inside[0].isAccepted()).isTrue();
    }

    @Test
    void aSyntaxErrorInsideATransactionIsRejectedImmediately() {
        SetCellResult[] inside = new SetCellResult[1];
        book.transaction("t", () -> inside[0] = s.setCell("A2", "=("));
        assertThat(inside[0]).isInstanceOf(SetCellResult.Rejected.class);
    }

    @Test
    void theWriteInsideATransactionIsKeptWhenAnotherWriteIsRejected() {
        book.transaction("t", () -> {
            s.setCell("A1", "1");
            s.setCell("A2", "=(");
        });
        assertThat(s.cells()).hasSize(1);
    }

    @Test
    void aSwallowedFailureInsideATransactionRollsTheWholeTransactionBack() {
        class Boom extends RuntimeException { }
        Workbook failing = new Workbook((ast, origin, cells) -> {
            if (ast instanceof formulaengine.parser.Ast.Call) {
                throw new Boom();
            }
            return new NumberValue(1);
        });
        Sheet sheet = failing.addSheet("S");
        sheet.setCell("A1", "1");
        assertThatThrownBy(() -> failing.transaction("t", () -> {
            sheet.setCell("A1", "2");
            sheet.setCell("B1", "=ABS(1)");
            try {
                sheet.getValue("B1"); // перерахунок падає
            } catch (Boom swallowed) {
                // викликач проковтнув помилку й іде далі
            }
            sheet.setCell("C1", "3");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(sheet.getCell("A1").input()).isEqualTo("1");
        assertThat(sheet.cells()).hasSize(1);
        assertThat(failing.history()).containsExactly("Set S!A1");
    }

    // ---- слухачі

    @Test
    void aFailingListenerDoesNotStopOthersOrCorruptTheBook() {
        List<ChangeSet> received = new ArrayList<>();
        List<RuntimeException> failures = new ArrayList<>();
        book.setListenerFailureHandler(failures::add);
        book.subscribe(changes -> {
            throw new IllegalStateException("bad listener");
        });
        book.subscribe(received::add);
        assertThat(s.setCell("A1", "1").isAccepted()).isTrue();
        assertThat(received).hasSize(1);
        assertThat(failures).hasSize(1);
        assertThat(book.canUndo()).isTrue();
        assertThat(s.getValue("A1")).isEqualTo(num(1));
        assertThatThrownBy(() -> book.setListenerFailureHandler(null)).isInstanceOf(NullPointerException.class);
    }

    /** Якщо збій слухача розкидає й обробник збоїв, подія, що стояла в черзі, не дістається наступній мутації. */
    // DEV-28: Збій і виклики слухача
    @Test
    void anEventLeftInTheQueueByAThrowingFailureHandlerIsDroppedNotRedelivered() {
        List<ChangeSet> received = new ArrayList<>();
        boolean[] first = {true};
        book.setListenerFailureHandler(failure -> {
            throw failure;
        });
        book.subscribe(changes -> {
            if (first[0]) {
                first[0] = false;
                s.setCell("A2", "2"); // породжує подію, що стає в чергу за поточною
                throw new IllegalStateException("bad listener");
            }
        });
        book.subscribe(received::add);
        assertThatThrownBy(() -> s.setCell("A1", "1")).isInstanceOf(IllegalStateException.class);
        received.clear();
        assertThat(s.setCell("A3", "3").isAccepted()).isTrue();
        assertThat(received).hasSize(1);
        assertThat(received.get(0).toString()).contains("A3").doesNotContain("A2");
    }

    /** DEV-28: якщо обробник збоїв теж кидає виняток, решта слухачів усе одно отримує подію, а виняток іде викликачу. */
    // DEV-28: Збій і виклики слухача
    @Test
    void aThrowingFailureHandlerStillLetsTheRemainingListenersReceiveTheEvent() {
        book.setListenerFailureHandler(failure -> {
            throw new UnsupportedOperationException("handler");
        });
        book.subscribe(changes -> {
            throw new IllegalStateException("bad listener");
        });
        int[] counter = {0};
        book.subscribe(changes -> counter[0]++);
        assertThatThrownBy(() -> s.setCell("F1", "2")).isInstanceOf(UnsupportedOperationException.class);
        assertThat(counter[0]).isEqualTo(1);
        assertThat(s.getValue("F1")).isEqualTo(num(2));
    }

    // DEV-28: Збій і виклики слухача
    @Test
    void whenTheFailureHandlerThrowsForSeveralListenersTheFirstExceptionWinsAndTheOthersAreSuppressed() {
        book.setListenerFailureHandler(failure -> {
            throw new UnsupportedOperationException(failure.getMessage());
        });
        book.subscribe(changes -> {
            throw new IllegalStateException("first");
        });
        book.subscribe(changes -> {
            throw new IllegalStateException("second");
        });
        int[] counter = {0};
        book.subscribe(changes -> counter[0]++);
        assertThatThrownBy(() -> s.setCell("F1", "2"))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessage("first")
                .satisfies(thrown -> assertThat(thrown.getSuppressed()).hasSize(1).allSatisfy(x -> assertThat(x).hasMessage("second")));
        assertThat(counter[0]).isEqualTo(1);
    }

    // DEV-28: Збій і виклики слухача
    @Test
    void theSameExceptionInstanceThrownByTheHandlerTwiceIsNotSuppressedByItself() {
        UnsupportedOperationException same = new UnsupportedOperationException("same");
        book.setListenerFailureHandler(failure -> {
            throw same;
        });
        book.subscribe(changes -> {
            throw new IllegalStateException("first");
        });
        book.subscribe(changes -> {
            throw new IllegalStateException("second");
        });
        int[] counter = {0};
        book.subscribe(changes -> counter[0]++);
        assertThatThrownBy(() -> s.setCell("A1", "1")).isSameAs(same);
        assertThat(same.getSuppressed()).isEmpty();
        assertThat(counter[0]).isEqualTo(1);
    }

    // DEV-28: Збій і виклики слухача
    @Test
    void anErrorFromAListenerSkipsTheFailureHandlerReachesTheCallerAndKeepsTheChange() {
        List<RuntimeException> handled = new ArrayList<>();
        book.setListenerFailureHandler(handled::add);
        boolean[] once = {true};
        book.subscribe(changes -> {
            if (once[0]) {
                once[0] = false;
                throw new StackOverflowError("injected");
            }
        });
        assertThatThrownBy(() -> s.setCell("F1", "2")).isInstanceOf(StackOverflowError.class);
        assertThat(handled).isEmpty();
        assertThat(s.getValue("F1")).isEqualTo(num(2));
        assertThat(s.setCell("F2", "3").isAccepted()).as("книга після цього працює").isTrue();
    }

    // DEV-28: Збій і виклики слухача
    @Test
    void aFailureOfTheHandlerLeavesTheBookReadyForTheNextMutationAndItsDelivery() {
        book.setListenerFailureHandler(failure -> {
            throw failure;
        });
        boolean[] fail = {true};
        List<ChangeSet> received = new ArrayList<>();
        book.subscribe(changes -> {
            if (fail[0]) {
                throw new IllegalStateException("once");
            }
        });
        book.subscribe(received::add);
        assertThatThrownBy(() -> s.setCell("F1", "2")).isInstanceOf(IllegalStateException.class);
        fail[0] = false;
        received.clear();
        s.setCell("F2", "3");
        assertThat(received).hasSize(1);
    }

    /** Без обробника збій слухача не губиться мовчки: книга пише його в журнал з рівнем WARNING. */
    @Test
    void aFailingListenerWithoutAHandlerIsLoggedAsAWarning() {
        java.util.logging.Logger logger = java.util.logging.Logger.getLogger(Workbook.class.getName());
        List<java.util.logging.LogRecord> records = new ArrayList<>();
        java.util.logging.Handler capture = new java.util.logging.Handler() {
            @Override
            public void publish(java.util.logging.LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        logger.addHandler(capture);
        boolean wasUsingParents = logger.getUseParentHandlers();
        logger.setUseParentHandlers(false);
        try {
            book.subscribe(changes -> {
                throw new IllegalStateException("bad listener");
            });
            assertThat(s.setCell("A1", "1").isAccepted()).isTrue();
            assertThat(s.getValue("A1")).isEqualTo(num(1));
        } finally {
            logger.removeHandler(capture);
            logger.setUseParentHandlers(wasUsingParents);
        }
        assertThat(records).hasSize(1);
        assertThat(records.get(0).getLevel()).isEqualTo(java.util.logging.Level.WARNING);
        assertThat(records.get(0).getThrown()).isInstanceOf(IllegalStateException.class).hasMessage("bad listener");
    }

    @Test
    void sheetsAreNotPartOfTheJournal() {
        s.setCell("A1", "1");
        book.addSheet("Other");
        assertThat(book.history()).containsExactly("Set S!A1");
        book.undo();
        assertThat(book.hasSheet("Other")).isTrue();
    }

    @Test
    void transactionArgumentsAreChecked() {
        assertThatThrownBy(() -> book.transaction(null, () -> { })).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> book.transaction("t", null)).isInstanceOf(NullPointerException.class);
    }
}
