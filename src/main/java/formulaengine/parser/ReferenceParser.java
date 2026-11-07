package formulaengine.parser;

import formulaengine.parser.Ast.Part;
import formulaengine.parser.Ast.Reference;
import formulaengine.ref.CellAddress;
import formulaengine.ref.ColumnLetters;

/**
 * Розбір вмісту квадратних дужок (5.8): {@code .A1}, {@code .A1:.B3}, {@code $Sheet2.A1}, {@code 'My sheet'.A1},
 * {@code .$A$1}, цілі колонки {@code .A:.C} і рядки {@code .1:.3}, а також {@code #REF!}.
 * Кінець діапазону успадковує аркуш початку, тому власної назви аркуша на кінці не приймаємо.
 */
final class ReferenceParser {

    private final String s;
    private final int base;
    private int i;

    private ReferenceParser(String content, int basePosition) {
        this.s = content;
        this.base = basePosition;
    }

    /** @param basePosition позиція першого символу вмісту у вхідній формулі, для точних повідомлень про помилки */
    static Ast parse(String content, int basePosition) {
        return new ReferenceParser(content, basePosition).run();
    }

    private Ast run() {
        if (s.equalsIgnoreCase("#REF!")) {
            return new Ast.BrokenRef();
        }
        String sheet = null;
        boolean sheetAbsolute = false;
        if (peek() != '.') {
            if (peek() == '$') {
                sheetAbsolute = true;
                i++;
            }
            sheet = sheetName();
            if (peek() != '.') {
                throw error("expected '.' after the sheet name");
            }
        }
        i++; // '.'
        Part from = part();
        Part to = null;
        if (peek() == ':') {
            i++;
            if (peek() != '.') {
                throw error("expected '.' before the range end (a sheet name is not allowed there)");
            }
            i++;
            to = part();
        }
        if (i < s.length()) {
            throw error("unexpected character '" + s.charAt(i) + "' in reference");
        }
        if (to == null && !from.isCell()) {
            throw error("a single reference must be a cell, not a whole column or row");
        }
        if (to != null && from.kind() != to.kind()) {
            throw error("range ends must both be cells, columns or rows");
        }
        return new Reference(sheet, sheetAbsolute, from, to);
    }

    private String sheetName() {
        if (peek() == '\'') {
            StringBuilder name = new StringBuilder();
            i++;
            while (true) {
                if (i >= s.length()) {
                    throw error("unterminated sheet name");
                }
                char c = s.charAt(i++);
                if (c == '\'') {
                    if (peek() == '\'') {
                        name.append('\'');
                        i++;
                    } else {
                        break;
                    }
                } else {
                    name.append(c);
                }
            }
            if (name.isEmpty()) {
                throw error("empty sheet name");
            }
            return name.toString();
        }
        int start = i;
        while (i < s.length() && isSheetNameChar(s.charAt(i))) {
            i++;
        }
        if (i == start) {
            throw error("expected a sheet name or '.'");
        }
        return s.substring(start, i);
    }

    static boolean isSheetNameChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    private Part part() {
        boolean firstAbsolute = false;
        if (peek() == '$') {
            firstAbsolute = true;
            i++;
        }
        int lettersStart = i;
        while (i < s.length() && ColumnLetters.isAsciiLetterPublic(s.charAt(i))) {
            i++;
        }
        if (i == lettersStart) {
            Integer row = digits();
            if (row == null) {
                throw error("expected a column letter or a row number");
            }
            return new Part(null, false, row, firstAbsolute);
        }
        int column;
        try {
            column = ColumnLetters.parse(s.substring(lettersStart, i));
        } catch (IllegalArgumentException e) {
            throw error("column out of range");
        }
        boolean rowAbsolute = false;
        if (peek() == '$') {
            rowAbsolute = true;
            i++;
        }
        Integer row = digits();
        if (rowAbsolute && row == null) {
            throw error("expected a row number after '$'");
        }
        return new Part(column, firstAbsolute, row, rowAbsolute);
    }

    /** Ціле число або null, якщо цифр немає. */
    private Integer digits() {
        int start = i;
        long value = 0;
        while (i < s.length() && s.charAt(i) >= '0' && s.charAt(i) <= '9') {
            value = value * 10 + (s.charAt(i) - '0');
            if (value > CellAddress.MAX_ROW) {
                throw new SyntaxError(base + start, "row out of range");
            }
            i++;
        }
        if (i == start) {
            return null;
        }
        if (value < 1) {
            throw new SyntaxError(base + start, "row out of range");
        }
        return (int) value;
    }

    private char peek() {
        return i < s.length() ? s.charAt(i) : '\0';
    }

    private SyntaxError error(String message) {
        return new SyntaxError(base + i, message);
    }
}
