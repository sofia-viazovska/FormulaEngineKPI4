package formulaengine.graph;

import formulaengine.ref.RangeAddress;
import java.util.Objects;

/** Залежність формули від області аркуша. Діапазон зберігається цілим, а не розгорнутим у клітинки. */
public record Dependency(String sheet, RangeAddress range) {

    public Dependency {
        Objects.requireNonNull(sheet, "sheet");
        Objects.requireNonNull(range, "range");
    }

    boolean isSingleCell() {
        return range.cellCount() == 1;
    }
}
