package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import formulaengine.eval.CellReader;
import formulaengine.eval.Evaluator;
import formulaengine.eval.FormulaEvaluator;
import formulaengine.parser.Ast;
import formulaengine.ref.CellAddress;
import formulaengine.ref.CellRef;
import formulaengine.value.Value;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * FI-01, FI-03: обчислювач «падає» на N-му виклику для кожного N. Після збою книга дорівнює стану до операції
 * (вміст, значення, журнал), нічого не повідомлено слухачам, і та сама операція згодом виконується успішно.
 */
class FailureInjectionTest {

    /** Обчислювач, що кидає виняток на заданому за порядком виклику. */
    private static final class Flaky implements Evaluator {
        private final Evaluator real = new FormulaEvaluator();
        private final Failure kind;
        int calls;
        int failAt = -1;

        Flaky() {
            this(Failure.EXCEPTION);
        }

        Flaky(Failure kind) {
            this.kind = kind;
        }

        @Override
        public Value evaluate(Ast ast, CellAddress origin, CellReader cells) {
            calls++;
            if (calls == failAt) {
                kind.raise("injected failure #" + calls);
            }
            return real.evaluate(ast, origin, cells);
        }
    }

    /** Вид збою: відкат має працювати однаково для винятку й для {@link Error}. */
    private enum Failure {
        EXCEPTION(IllegalStateException.class) {
            @Override
            void raise(String message) {
                throw new IllegalStateException(message);
            }
        },
        ERROR(OutOfMemoryError.class) {
            @Override
            void raise(String message) {
                throw new OutOfMemoryError(message);
            }
        };

        final Class<? extends Throwable> type;

        Failure(Class<? extends Throwable> type) {
            this.type = type;
        }

        abstract void raise(String message);
    }

    private static Workbook seeded(Flaky flaky) {
        Workbook book = new Workbook(flaky);
        Sheet s = book.addSheet("S");
        Sheet d = book.addSheet("D");
        s.setCell("A1", "1");
        s.setCell("A2", "=[.A1]+1");
        s.setCell("A3", "=[.A2]*2");
        s.setCell("B1", "=SUM([.A1:.A3])");
        s.setCell("B2", "==[.B1]+[.A3]");
        s.setCell("C1", "=[.B1]&\"x\"");
        d.setCell("A1", "=[$S.B1]+[$S.A2]");
        d.setCell("A2", "=[.A1]*[.A1]");
        return book;
    }

    private static Map<CellRef, CellView> snapshot(Workbook book) {
        Map<CellRef, CellView> state = new LinkedHashMap<>();
        for (String sheet : book.sheetNames()) {
            book.cells(sheet).forEach((address, view) -> state.put(new CellRef(sheet, address), view));
        }
        return state;
    }

    /** Проганяє операцію з відмовою на кожному виклику, поки відмова ще настає. */
    private static void interruptEverywhere(Consumer<Workbook> prepare, Consumer<Workbook> operation) {
        for (Failure kind : Failure.values()) {
            interruptEverywhere(kind, prepare, operation);
        }
    }

    private static void interruptEverywhere(Failure kind, Consumer<Workbook> prepare, Consumer<Workbook> operation) {
        // еталон: чистий запуск і скільки викликів обчислювача робить сама операція
        Flaky reference = new Flaky();
        Workbook expectedBook = seeded(reference);
        prepare.accept(expectedBook);
        int base = reference.calls;
        operation.accept(expectedBook);
        int total = reference.calls - base;
        Map<CellRef, CellView> expected = snapshot(expectedBook);
        assertThat(total).as("операція має щось обчислювати").isPositive();

        for (int n = 1; n <= total; n++) {
            Flaky flaky = new Flaky(kind);
            Workbook book = seeded(flaky);
            prepare.accept(book);
            Map<CellRef, CellView> before = snapshot(book);
            List<String> history = book.history();
            boolean canUndo = book.canUndo();
            boolean canRedo = book.canRedo();
            List<ChangeSet> events = new ArrayList<>();
            book.subscribe(events::add);

            flaky.failAt = flaky.calls + n;
            assertThatThrownBy(() -> operation.accept(book)).as("%s на виклику %d", kind, n)
                    .isInstanceOf(kind.type).hasMessageContaining("injected");
            flaky.failAt = -1;

            assertThat(snapshot(book)).as("стан після збою на виклику %d", n).isEqualTo(before);
            assertThat(book.history()).isEqualTo(history);
            assertThat(book.canUndo()).isEqualTo(canUndo);
            assertThat(book.canRedo()).isEqualTo(canRedo);
            assertThat(events).as("слухачі не повідомлені").isEmpty();

            operation.accept(book);
            assertThat(snapshot(book)).as("повторна спроба після збою на виклику %d", n).isEqualTo(expected);
        }
    }

    @Test
    void settingACellInterruptedAtEveryStep() {
        interruptEverywhere(b -> { }, b -> b.sheet("S").setCell("A1", "5"));
    }

    @Test
    void settingAFormulaThatChangesTheDependencyShapeInterruptedAtEveryStep() {
        interruptEverywhere(b -> { }, b -> b.sheet("S").setCell("A2", "=[$D.A2]+1"));
    }

    @Test
    void aStructuralOperationInterruptedAtEveryStep() {
        interruptEverywhere(b -> { }, b -> b.sheet("S").insertRows(2, 1));
        interruptEverywhere(b -> { }, b -> b.sheet("S").deleteRows(1, 1));
    }

    @Test
    void aFillInterruptedAtEveryStep() {
        interruptEverywhere(b -> { }, b -> b.sheet("S").fill(
                formulaengine.ref.RangeAddress.of("A2:A3"), formulaengine.ref.RangeAddress.of("A4:A7")));
    }

    @Test
    void aTransactionInterruptedAtEveryStepIsRolledBackWholly() {
        interruptEverywhere(b -> { }, b -> b.transaction("group", () -> {
            b.sheet("S").setCell("A1", "7");
            b.sheet("S").insertRows(1, 1);
            b.sheet("D").setCell("A1", "=[$S.A3]");
        }));
    }

    @Test
    void aTransactionThatReadsBetweenItsEditsIsRolledBackWhenTheFailureHitsAReadOrAnEdit() {
        interruptEverywhere(b -> { }, b -> b.transaction("edit, read, edit", () -> {
            Sheet s = b.sheet("S");
            s.setCell("A1", "10");
            s.getValue("B1");
            s.setCell("A2", "=[.A1]*3");
            s.getValue("D1");
            b.sheet("D").setCell("A2", "=[.A1]+[$S.A2]");
            b.sheet("D").getValue("A2");
        }));
    }

    @Test
    void aTransactionThatSwallowsAFailureOfAReadStillLeavesTheBookUnchanged() {
        Flaky flaky = new Flaky(Failure.EXCEPTION);
        Workbook book = seeded(flaky);
        Map<CellRef, CellView> before = snapshot(book);
        List<String> history = book.history();
        flaky.failAt = flaky.calls + 2;
        assertThatThrownBy(() -> book.transaction("swallow", () -> {
            Sheet s = book.sheet("S");
            s.setCell("A1", "10");
            try {
                s.getValue("B1");
            } catch (IllegalStateException swallowed) {
                // викликач проковтнув збій читання й іде далі
            }
            s.setCell("C2", "5");
        })).isInstanceOf(IllegalStateException.class);
        flaky.failAt = -1;
        assertThat(snapshot(book)).isEqualTo(before);
        assertThat(book.history()).isEqualTo(history);
    }

    @Test
    void undoAndRedoInterruptedAtEveryStepKeepTheirPlaceInTheJournal() {
        interruptEverywhere(b -> b.sheet("S").setCell("A1", "9"), Workbook::undo);
        interruptEverywhere(b -> {
            b.sheet("S").setCell("A1", "9");
            b.undo();
        }, Workbook::redo);
    }

    @Test
    void restoringAVersionInterruptedAtEveryStepChangesNeitherTheBookNorTheVersions() {
        formulaengine.version.VersionId[] saved = new formulaengine.version.VersionId[1];
        interruptEverywhere(b -> {
            saved[0] = b.versions().save("start");
            b.sheet("S").setCell("A1", "50");
            b.sheet("D").setCell("A2", "=[.A1]+100");
            b.sheet("S").setCell("C1", "");
        }, b -> b.versions().restore(saved[0]));
    }
}
