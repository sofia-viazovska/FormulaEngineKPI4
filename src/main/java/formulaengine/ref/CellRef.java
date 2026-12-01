package formulaengine.ref;

import java.util.Objects;

/** Клітинка книги: ім'я аркуша та адреса на ньому. Публічний тип подій і трасування, не залежить від графа. */
public record CellRef(String sheet, CellAddress address) {

    public CellRef {
        Objects.requireNonNull(sheet, "sheet");
        Objects.requireNonNull(address, "address");
    }

    @Override
    public String toString() {
        return sheet + "!" + address;
    }
}
