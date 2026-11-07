package formulaengine.journal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import formulaengine.graph.CellKey;
import formulaengine.ref.CellAddress;
import java.util.List;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.Test;

/** U-тести журналу: запис, стеки скасування й повторення, стиснення операції. */
class JournalTest {

    private static CellKey key(String a1) {
        return new CellKey("S", CellAddress.of(a1));
    }

    private static Edit edit(String a1, String before, String after) {
        return new Edit(key(a1), before, after);
    }

    @Test
    void anEditKnowsItsInverseAndWhetherItDoesNothing() {
        Edit edit = edit("A1", "1", "2");
        assertThat(edit.inverse()).isEqualTo(edit("A1", "2", "1"));
        assertThat(edit.isNoop()).isFalse();
        assertThat(edit("A1", "x", "x").isNoop()).isTrue();
        assertThatThrownBy(() -> new Edit(key("A1"), null, "")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Edit(key("A1"), "", null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Edit(null, "", "")).isInstanceOf(NullPointerException.class);
    }

    @Test
    void anOperationKeepsOneNetEditPerCellAndDropsEditsWithoutEffect() {
        Operation op = Operation.of("tx", List.of(
                edit("A1", "", "1"), edit("B1", "x", "y"), edit("A1", "1", "2"), edit("C1", "a", "b"), edit("C1", "b", "a")));
        assertThat(op.edits()).containsExactly(edit("A1", "", "2"), edit("B1", "x", "y"));
        assertThat(op.label()).isEqualTo("tx");
        assertThat(op.isEmpty()).isFalse();
        assertThat(Operation.of("none", List.of(edit("A1", "1", "1"))).isEmpty()).isTrue();
        assertThat(Operation.of("none", List.of()).isEmpty()).isTrue();
    }

    @Test
    void theInverseOfAnOperationReversesOrderAndEachEdit() {
        Operation op = new Operation("op", List.of(edit("A1", "", "1"), edit("B1", "1", "2")));
        Operation inverse = op.inverse();
        assertThat(inverse.edits()).containsExactly(edit("B1", "2", "1"), edit("A1", "1", ""));
        assertThat(inverse.label()).isEqualTo("op");
        assertThat(inverse.inverse()).isEqualTo(op);
    }

    @Test
    void operationsAreCopiedOnConstruction() {
        java.util.ArrayList<Edit> edits = new java.util.ArrayList<>(List.of(edit("A1", "", "1")));
        Operation op = new Operation("op", edits);
        edits.clear();
        assertThat(op.edits()).hasSize(1);
        assertThatThrownBy(() -> new Operation(null, List.of())).isInstanceOf(NullPointerException.class);
    }

    @Test
    void undoAndRedoMoveOperationsBetweenTheStacks() {
        Journal journal = new Journal();
        assertThat(journal.canUndo()).isFalse();
        assertThat(journal.canRedo()).isFalse();
        Operation first = new Operation("first", List.of(edit("A1", "", "1")));
        Operation second = new Operation("second", List.of(edit("A2", "", "2")));
        journal.record(first);
        journal.record(second);
        assertThat(journal.undoLabels()).containsExactly("second", "first");
        assertThat(journal.peekUndo()).isEqualTo(second);

        journal.markUndone();
        assertThat(journal.undoLabels()).containsExactly("first");
        assertThat(journal.redoLabels()).containsExactly("second");
        assertThat(journal.peekRedo()).isEqualTo(second);
        assertThat(journal.canRedo()).isTrue();

        journal.markRedone();
        assertThat(journal.undoLabels()).containsExactly("second", "first");
        assertThat(journal.canRedo()).isFalse();
    }

    @Test
    void aNewOperationClearsTheRedoStack() {
        Journal journal = new Journal();
        journal.record(new Operation("a", List.of(edit("A1", "", "1"))));
        journal.markUndone();
        assertThat(journal.canRedo()).isTrue();
        journal.record(new Operation("b", List.of(edit("A1", "", "2"))));
        assertThat(journal.canRedo()).isFalse();
        assertThat(journal.redoLabels()).isEmpty();
    }

    @Test
    void peekingAnEmptyStackFailsAndNullsAreRejected() {
        Journal journal = new Journal();
        assertThatThrownBy(journal::peekUndo).isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(journal::peekRedo).isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> journal.record(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(journal::markUndone).isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(journal::markRedone).isInstanceOf(NoSuchElementException.class);
    }
}
