package formulaengine.journal;

import formulaengine.ref.CellRef;
import java.util.Objects;

/**
 * Одна зміна введеного тексту клітинки: було → стало (порожній рядок — порожня клітинка).
 * Усі зміни стану книги зводяться до таких записів, тому скасування — це застосування обернених записів.
 */
public record Edit(CellRef cell, String before, String after) {

    public Edit {
        Objects.requireNonNull(cell, "cell");
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
    }

    public Edit inverse() {
        return new Edit(cell, after, before);
    }

    public boolean isNoop() {
        return before.equals(after);
    }
}
