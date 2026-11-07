package formulaengine.ref;

import java.util.Objects;

/**
 * Адреса клітинки на аркуші: колонка й рядок, обидва з 1 (A1 = колонка 1, рядок 1).
 * Незмінний тип. Межі сітки — параметр хоста (див. docs/deviations.md), тут зафіксовані константами.
 */
public record CellAddress(int column, int row) {

    public static final int MAX_COLUMN = 16_384; // XFD
    public static final int MAX_ROW = 1_048_576;

    public CellAddress {
        if (column < 1 || column > MAX_COLUMN) {
            throw new IllegalArgumentException("column out of range: " + column);
        }
        if (row < 1 || row > MAX_ROW) {
            throw new IllegalArgumentException("row out of range: " + row);
        }
    }

    /** Розбирає A1-запис без {@code $} ("A1", "xfd1048576"); регістр літер не важливий. */
    public static CellAddress of(String a1) {
        Objects.requireNonNull(a1, "a1");
        int i = 0;
        while (i < a1.length() && ColumnLetters.isAsciiLetter(a1.charAt(i))) {
            i++;
        }
        if (i == 0 || i == a1.length()) {
            throw new IllegalArgumentException("not an A1 address: " + a1);
        }
        int column = ColumnLetters.parse(a1.substring(0, i));
        int row = 0;
        for (int j = i; j < a1.length(); j++) {
            char c = a1.charAt(j);
            if (c < '0' || c > '9') {
                throw new IllegalArgumentException("not an A1 address: " + a1);
            }
            row = row * 10 + (c - '0');
            if (row > MAX_ROW) {
                throw new IllegalArgumentException("row out of range: " + a1);
            }
        }
        return new CellAddress(column, row);
    }

    /** Канонічний A1-запис у верхньому регістрі, наприклад "AB12". */
    @Override
    public String toString() {
        return ColumnLetters.format(column) + row;
    }
}
