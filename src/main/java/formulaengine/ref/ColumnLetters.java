package formulaengine.ref;

/** Перетворення між літерами колонки (A, Z, AA, XFD) і номером колонки з 1. */
public final class ColumnLetters {

    private ColumnLetters() {
    }

    /** Розбирає літери колонки без урахування регістру; кидає IllegalArgumentException, якщо запис некоректний або поза межами. */
    public static int parse(String letters) {
        if (letters.isEmpty()) {
            throw new IllegalArgumentException("empty column");
        }
        int column = 0;
        for (int i = 0; i < letters.length(); i++) {
            char c = letters.charAt(i);
            if (!isAsciiLetter(c)) {
                throw new IllegalArgumentException("not a column: " + letters);
            }
            column = column * 26 + (Character.toUpperCase(c) - 'A' + 1);
            if (column > CellAddress.MAX_COLUMN) {
                throw new IllegalArgumentException("column out of range: " + letters);
            }
        }
        return column;
    }

    /** Канонічний запис великими літерами. */
    public static String format(int column) {
        if (column < 1 || column > CellAddress.MAX_COLUMN) {
            throw new IllegalArgumentException("column out of range: " + column);
        }
        StringBuilder letters = new StringBuilder();
        for (int c = column; c > 0; c = (c - 1) / 26) {
            letters.append((char) ('A' + (c - 1) % 26));
        }
        return letters.reverse().toString();
    }

    public static boolean isAsciiLetterPublic(char c) {
        return isAsciiLetter(c);
    }

    static boolean isAsciiLetter(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }
}
