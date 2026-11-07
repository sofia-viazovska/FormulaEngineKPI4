package formulaengine.graph;

import formulaengine.ref.CellAddress;
import java.util.Objects;

/** Клітинка книги: ім'я аркуша та адреса на ньому. */
public record CellKey(String sheet, CellAddress address) {

    public CellKey {
        Objects.requireNonNull(sheet, "sheet");
        Objects.requireNonNull(address, "address");
    }

    @Override
    public String toString() {
        return sheet + "!" + address;
    }
}
