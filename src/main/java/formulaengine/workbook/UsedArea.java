package formulaengine.workbook;

import formulaengine.ref.CellAddress;
import java.util.Map;
import java.util.TreeMap;

/** Використана область аркуша: правий нижній кут за непорожніми клітинками. Підтримується інкрементно, без обходу аркуша. */
final class UsedArea {

    private final TreeMap<Integer, Integer> columns = new TreeMap<>();
    private final TreeMap<Integer, Integer> rows = new TreeMap<>();

    void add(CellAddress address) {
        columns.merge(address.column(), 1, Integer::sum);
        rows.merge(address.row(), 1, Integer::sum);
    }

    void remove(CellAddress address) {
        release(columns, address.column());
        release(rows, address.row());
    }

    /** A1 для порожнього аркуша. */
    CellAddress extent() {
        return new CellAddress(columns.isEmpty() ? 1 : columns.lastKey(), rows.isEmpty() ? 1 : rows.lastKey());
    }

    private static void release(Map<Integer, Integer> counts, int key) {
        int left = counts.get(key) - 1;
        if (left == 0) {
            counts.remove(key);
        } else {
            counts.put(key, left);
        }
    }
}
