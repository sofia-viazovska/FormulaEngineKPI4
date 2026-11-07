package formulaengine.journal;

import formulaengine.graph.CellKey;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Складена операція: усе, що зробила одна мутація чи транзакція. Один запис у журналі — один крок скасування.
 * Зміни однієї клітинки стиснуті до «було до першої, стало після останньої»; зміни без ефекту відкинуті.
 */
public record Operation(String label, List<Edit> edits) {

    public Operation {
        Objects.requireNonNull(label, "label");
        edits = List.copyOf(edits);
    }

    /** @param edits зміни в порядку застосування, можливо з повторами для однієї клітинки */
    public static Operation of(String label, Collection<Edit> edits) {
        Map<CellKey, Edit> net = new LinkedHashMap<>();
        for (Edit edit : edits) {
            net.merge(edit.cell(), edit, (first, last) -> new Edit(first.cell(), first.before(), last.after()));
        }
        List<Edit> effective = new ArrayList<>();
        for (Edit edit : net.values()) {
            if (!edit.isNoop()) {
                effective.add(edit);
            }
        }
        return new Operation(label, effective);
    }

    public boolean isEmpty() {
        return edits.isEmpty();
    }

    /** Операція, що повертає стан до виконання цієї. */
    public Operation inverse() {
        List<Edit> reversed = new ArrayList<>(edits.size());
        for (int i = edits.size() - 1; i >= 0; i--) {
            reversed.add(edits.get(i).inverse());
        }
        return new Operation(label, reversed);
    }
}
