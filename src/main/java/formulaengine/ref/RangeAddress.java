package formulaengine.ref;

import java.util.Objects;

/** Прямокутний діапазон клітинок одного аркуша. Завжди нормалізований: topLeft <= bottomRight по обох осях. */
public record RangeAddress(CellAddress topLeft, CellAddress bottomRight) {

    public RangeAddress {
        Objects.requireNonNull(topLeft, "topLeft");
        Objects.requireNonNull(bottomRight, "bottomRight");
        if (topLeft.column() > bottomRight.column() || topLeft.row() > bottomRight.row()) {
            throw new IllegalArgumentException("range is not normalized: " + topLeft + ":" + bottomRight);
        }
    }

    /** Будує діапазон між двома довільними кутами, у будь-якому порядку. */
    public static RangeAddress between(CellAddress a, CellAddress b) {
        return new RangeAddress(
                new CellAddress(Math.min(a.column(), b.column()), Math.min(a.row(), b.row())),
                new CellAddress(Math.max(a.column(), b.column()), Math.max(a.row(), b.row())));
    }

    /** Розбирає "A1:B3" або "A1" (діапазон з однієї клітинки). */
    public static RangeAddress of(String text) {
        int colon = text.indexOf(':');
        if (colon == -1) {
            CellAddress single = CellAddress.of(text);
            return new RangeAddress(single, single);
        }
        return between(CellAddress.of(text.substring(0, colon)), CellAddress.of(text.substring(colon + 1)));
    }

    public int width() {
        return bottomRight.column() - topLeft.column() + 1;
    }

    public int height() {
        return bottomRight.row() - topLeft.row() + 1;
    }

    public long cellCount() {
        return (long) width() * height();
    }

    public boolean contains(CellAddress address) {
        return address.column() >= topLeft.column() && address.column() <= bottomRight.column()
                && address.row() >= topLeft.row() && address.row() <= bottomRight.row();
    }

    public boolean intersects(RangeAddress other) {
        return topLeft.column() <= other.bottomRight.column() && other.topLeft.column() <= bottomRight.column()
                && topLeft.row() <= other.bottomRight.row() && other.topLeft.row() <= bottomRight.row();
    }

    @Override
    public String toString() {
        return topLeft + ":" + bottomRight;
    }
}
