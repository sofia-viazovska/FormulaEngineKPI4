package formulaengine.workbook;

import formulaengine.value.Value;
import java.util.Objects;

/**
 * Те, що UI бачить про клітинку.
 *
 * @param input   введений текст у вихідному вигляді (порожній для порожньої клітинки)
 * @param value   обчислене значення
 * @param formula ознака «це формула»
 */
public record CellView(String input, Value value, boolean formula) {

    public CellView {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(value, "value");
    }
}
