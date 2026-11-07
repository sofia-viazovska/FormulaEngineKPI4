package formulaengine.eval;

import formulaengine.ref.CellAddress;
import formulaengine.ref.RangeAddress;
import formulaengine.value.Value;
import java.util.List;

/** Доступ обчислювача до даних книги. Аркуш {@code null} означає поточний аркуш формули. */
public interface CellReader {

    boolean hasSheet(String sheet);

    /** Значення однієї клітинки; {@code EmptyValue}, якщо вона порожня. */
    Value read(String sheet, CellAddress address);

    /** Значення діапазону в порядку рядків (спочатку весь перший рядок, потім другий). */
    List<Value> read(String sheet, RangeAddress range);

    /** Правий нижній кут використаної області аркуша; A1, якщо аркуш порожній. Цілі колонки й рядки обрізаються до нього. */
    CellAddress extent(String sheet);
}
