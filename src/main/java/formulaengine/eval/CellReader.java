package formulaengine.eval;

import formulaengine.ref.CellAddress;
import formulaengine.ref.RangeAddress;
import formulaengine.value.Value;
import java.util.List;

/** Доступ обчислювача до даних книги. Аркуш {@code null} означає поточний аркуш формули. */
public interface CellReader {

    /** Найбільша кількість клітинок, яку формула може прочитати одним діапазоном: 2^22; більший діапазон — {@link RangeTooLargeException}. */
    long MAX_RANGE_CELLS = 1L << 22;

    boolean hasSheet(String sheet);

    /** Значення однієї клітинки; {@code EmptyValue}, якщо вона порожня. */
    Value read(String sheet, CellAddress address);

    /**
     * Значення діапазону в порядку рядків (спочатку весь перший рядок, потім другий).
     *
     * @throws RangeTooLargeException якщо діапазон містить понад {@link #MAX_RANGE_CELLS} клітинок
     */
    List<Value> read(String sheet, RangeAddress range);

    /** Правий нижній кут використаної області аркуша; A1, якщо аркуш порожній. Цілі колонки й рядки обрізаються до нього. */
    CellAddress extent(String sheet);
}
