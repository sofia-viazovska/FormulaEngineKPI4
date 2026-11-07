package formulaengine.workbook;

import formulaengine.graph.CellKey;
import formulaengine.value.Value;
import java.util.List;
import java.util.Objects;

/** Клітинки, значення яких справді змінилось після однієї мутації, у порядку перерахунку. */
public record ChangeSet(List<Change> changes) {

    public ChangeSet {
        changes = List.copyOf(changes);
    }

    public boolean isEmpty() {
        return changes.isEmpty();
    }

    public record Change(CellKey cell, Value before, Value after) {
        public Change {
            Objects.requireNonNull(cell, "cell");
            Objects.requireNonNull(before, "before");
            Objects.requireNonNull(after, "after");
        }
    }
}
