package formulaengine.parser;

import java.util.List;
import java.util.Objects;
import formulaengine.ref.CellAddress;
import formulaengine.ref.RangeAddress;

/**
 * Синтаксичне дерево формули OpenFormula. Усі вузли незмінні; дужки групування в дереві не зберігаються
 * (їх відновлює принтер за пріоритетами), тому {@code parse(print(ast)).equals(ast)}.
 */
public sealed interface Ast {

    record NumberLit(double value) implements Ast {
        public NumberLit {
            if (Double.isNaN(value) || Double.isInfinite(value) || value < 0 || (value == 0 && 1 / value < 0)) {
                throw new IllegalArgumentException("number literal must be finite and non-negative: " + value);
            }
        }
    }

    record TextLit(String value) implements Ast {
        public TextLit {
            Objects.requireNonNull(value, "value");
        }
    }

    /** Посилання {@code [#REF!]}: адреса, що перестала існувати. */
    record BrokenRef() implements Ast {
    }

    record Unary(UnaryOp op, Ast operand) implements Ast {
        public Unary {
            Objects.requireNonNull(op, "op");
            requireValue(operand);
        }
    }

    /** Постфіксний відсоток: {@code 50%}. */
    record Percent(Ast operand) implements Ast {
        public Percent {
            requireValue(operand);
        }
    }

    record Binary(BinaryOp op, Ast left, Ast right) implements Ast {
        public Binary {
            Objects.requireNonNull(op, "op");
            requireValue(left);
            requireValue(right);
        }
    }

    /** Виклик функції. Ім'я завжди у верхньому регістрі. {@code IF(a;;b)} має {@link EmptyArg} на місці порожнього аргументу. */
    record Call(String name, List<Ast> args) implements Ast {
        public Call {
            Objects.requireNonNull(name, "name");
            args = List.copyOf(args);
            if (args.size() == 1 && args.get(0) instanceof EmptyArg) {
                throw new IllegalArgumentException("a single empty argument is the same as no arguments");
            }
        }
    }

    /** Порожній аргумент між роздільниками: {@code F(1;;3)}. Зустрічається лише у списку аргументів {@link Call}. */
    record EmptyArg() implements Ast {
    }

    /**
     * Посилання на клітинку, діапазон, діапазон колонок або діапазон рядків. Аркуш {@code null} — поточний.
     * Для одиничної клітинки {@code to == null}.
     */
    record Reference(String sheet, boolean sheetAbsolute, Part from, Part to) implements Ast {
        public Reference {
            Objects.requireNonNull(from, "from");
            if (sheet != null && sheet.isEmpty()) {
                throw new IllegalArgumentException("empty sheet name");
            }
            if (sheet == null && sheetAbsolute) {
                throw new IllegalArgumentException("absolute marker without a sheet");
            }
            if (to == null) {
                if (!from.isCell()) {
                    throw new IllegalArgumentException("a single reference must be a cell");
                }
            } else if (from.kind() != to.kind()) {
                throw new IllegalArgumentException("range ends must be of the same kind");
            }
        }

        public boolean isRange() {
            return to != null;
        }

        /** Область сітки, яку покриває посилання; відсутні колонка чи рядок означають всю колонку або весь рядок. */
        public RangeAddress toRange() {
            Part end = to == null ? from : to;
            CellAddress start = new CellAddress(from.column() == null ? 1 : from.column(), from.row() == null ? 1 : from.row());
            CellAddress last = new CellAddress(
                    end.column() == null ? CellAddress.MAX_COLUMN : end.column(),
                    end.row() == null ? CellAddress.MAX_ROW : end.row());
            return RangeAddress.between(start, last);
        }
    }

    /** Один кінець посилання. Колонка або рядок може бути {@code null} для цілих колонок/рядків. */
    record Part(Integer column, boolean columnAbsolute, Integer row, boolean rowAbsolute) {
        public enum Kind { CELL, COLUMN, ROW }

        public Part {
            if (column == null && row == null) {
                throw new IllegalArgumentException("empty reference part");
            }
            if (column != null && (column < 1 || column > CellAddress.MAX_COLUMN)) {
                throw new IllegalArgumentException("column out of range: " + column);
            }
            if (row != null && (row < 1 || row > CellAddress.MAX_ROW)) {
                throw new IllegalArgumentException("row out of range: " + row);
            }
            if (column == null && columnAbsolute) {
                throw new IllegalArgumentException("absolute marker without a column");
            }
            if (row == null && rowAbsolute) {
                throw new IllegalArgumentException("absolute marker without a row");
            }
        }

        public boolean isCell() {
            return column != null && row != null;
        }

        public Kind kind() {
            return isCell() ? Kind.CELL : column != null ? Kind.COLUMN : Kind.ROW;
        }
    }

    enum UnaryOp {
        PLUS("+"), MINUS("-");

        private final String symbol;

        UnaryOp(String symbol) {
            this.symbol = symbol;
        }

        public String symbol() {
            return symbol;
        }
    }

    /** Бінарні оператори; вищий {@code precedence} зв'язує сильніше. Усі лівоасоціативні. */
    enum BinaryOp {
        EQ("=", 1), NE("<>", 1), LT("<", 1), LE("<=", 1), GT(">", 1), GE(">=", 1),
        CONCAT("&", 2),
        ADD("+", 3), SUB("-", 3),
        MUL("*", 4), DIV("/", 4),
        POW("^", 5);

        private final String symbol;
        private final int precedence;

        BinaryOp(String symbol, int precedence) {
            this.symbol = symbol;
            this.precedence = precedence;
        }

        public String symbol() {
            return symbol;
        }

        public int precedence() {
            return precedence;
        }
    }

    private static void requireValue(Ast operand) {
        Objects.requireNonNull(operand, "operand");
        if (operand instanceof EmptyArg) {
            throw new IllegalArgumentException("an empty argument can only appear in a function call");
        }
    }
}
