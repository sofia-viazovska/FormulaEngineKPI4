package formulaengine.eval;

import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.value.ErrorValue;
import formulaengine.value.LogicalValue;
import formulaengine.value.NumberValue;
import formulaengine.value.Value;
import formulaengine.workbook.Sheet;
import formulaengine.workbook.Workbook;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

/**
 * P-25: незалежний оракул значень. Цей клас має власну, окрему від рушія реалізацію семантики частини мови (арифметика
 * над числами й логічними значеннями, порівняння чисел, логічних значень і тексту, {@code IF}, {@code AND}, {@code OR},
 * {@code ABS}, {@code SQRT}, {@code LEN} від тексту, {@code SUM}, {@code MIN}, {@code MAX}, {@code AVERAGE}, {@code COUNT},
 * {@code PRODUCT}, {@code MEDIAN} над діапазоном клітинок), написану за описом у README і {@code docs/deviations.md}, а не
 * за кодом рушія: вона не викликає ні парсера, ні обчислювача, ні форматування чисел. Випадкова формула обчислюється
 * обома шляхами, значення мусять збігатися. Решта оракулів («з нуля», {@code NaiveBook}) перевіряє граф, порядок і
 * структуру, а значення бере в самого рушія; тут навпаки. Числа порівнюються з відносним допуском 1e-12 (не вище за
 * похибку подвійної точності), а порівняння й рівність у самих формулах — точні, як у рушія (DEV-47).
 *
 * <p>Межі незалежності. Спільне з рушієм — лише арифметика {@code double} і {@code Math} (клас не імпортує жодного класу
 * {@code formulaengine.eval}, {@code parser} чи {@code value.NumberText}; з пакета {@code workbook} бере тільки книгу, яку перевіряє).
 * Це незалежність за кодом, а не за автором: правила написано за тими самими README і DEV, тож спільне хибне прочитання
 * специфікації пройшло б обидва шляхи. Ззовні його перевіряє лише LibreOffice ({@code DifferentialTest}). Охоплено лише
 * перелічені вище функції й оператори, решта функцій перевіряється іншими тестами.
 */
class IndependentOracleProperties {

    private static final int CELLS = 6;

    /** Порожня клітинка, що потрапила в скалярний вираз: у арифметиці нуль, у порівнянні набуває типу іншого операнда. */
    private enum Empty { CELL }

    /** Вузол дерева формули: друкується в запис рушія й обчислюється незалежно від нього. */
    private interface Node {
        String text();

        /** {@code Double}, {@code Boolean}, {@link Empty} або рядок-помилка. */
        Object eval(Double[] cells);
    }

    private static boolean isError(Object x) {
        return x instanceof String;
    }

    /** Число з аргумента скалярної функції чи оператора: TRUE = 1, FALSE = 0, порожня клітинка = 0. */
    private static double number(Object x) {
        if (x instanceof Boolean b) {
            return b ? 1 : 0;
        }
        return x == Empty.CELL ? 0 : (Double) x;
    }

    private static boolean truth(Object x) {
        if (x instanceof Boolean b) {
            return b;
        }
        return number(x) != 0;
    }

    private record Num(double value) implements Node {
        public String text() {
            String shown = value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
            return value < 0 ? "(" + shown + ")" : shown;
        }

        public Object eval(Double[] cells) {
            return value;
        }
    }

    private record Logical(boolean value) implements Node {
        public String text() {
            return value ? "TRUE()" : "FALSE()";
        }

        public Object eval(Double[] cells) {
            return value;
        }
    }

    private record Ref(int index) implements Node {
        public String text() {
            return "[.A" + (index + 1) + "]";
        }

        public Object eval(Double[] cells) {
            return cells[index] == null ? Empty.CELL : (Object) cells[index];
        }
    }

    private record Arith(char op, Node left, Node right) implements Node {
        public String text() {
            return "(" + left.text() + op + right.text() + ")";
        }

        public Object eval(Double[] cells) {
            Object l = left.eval(cells);
            if (isError(l)) {
                return l;
            }
            Object r = right.eval(cells);
            if (isError(r)) {
                return r;
            }
            double a = number(l);
            double b = number(r);
            return switch (op) {
                case '+' -> a + b;
                case '-' -> a - b;
                case '*' -> a * b;
                default -> b == 0 ? "#DIV/0!" : a / b;
            };
        }
    }

    private record Negate(Node operand) implements Node {
        public String text() {
            return "(-" + operand.text() + ")";
        }

        public Object eval(Double[] cells) {
            Object x = operand.eval(cells);
            return isError(x) ? x : (Object) (-number(x));
        }
    }

    private record Abs(Node operand) implements Node {
        public String text() {
            return "ABS(" + operand.text() + ")";
        }

        public Object eval(Double[] cells) {
            Object x = operand.eval(cells);
            return isError(x) ? x : (Object) Math.abs(number(x));
        }
    }

    private record Sqrt(Node operand) implements Node {
        public String text() {
            return "SQRT(" + operand.text() + ")";
        }

        public Object eval(Double[] cells) {
            Object x = operand.eval(cells);
            if (isError(x)) {
                return x;
            }
            return number(x) < 0 ? "#NUM!" : (Object) Math.sqrt(number(x));
        }
    }

    /** Порівняння двох значень одного виду: числа, логічні значення (FALSE &lt; TRUE) або порожня клітинка проти іншого. */
    private record Compare(String op, Node left, Node right) implements Node {
        public String text() {
            return "(" + left.text() + op + right.text() + ")";
        }

        public Object eval(Double[] cells) {
            Object l = left.eval(cells);
            if (isError(l)) {
                return l;
            }
            Object r = right.eval(cells);
            if (isError(r)) {
                return r;
            }
            return applyOrder(op, order(l, r));
        }

        /** Знак порівняння за правилами DEV-45 (логічний тип окремий і більший за число) і DEV-16 (порожнє набуває типу іншого). */
        private static int order(Object l, Object r) {
            if (l == Empty.CELL && r instanceof Boolean) {
                l = false;
            }
            if (r == Empty.CELL && l instanceof Boolean) {
                r = false;
            }
            boolean lb = l instanceof Boolean;
            boolean rb = r instanceof Boolean;
            if (lb && rb) {
                return Boolean.compare((Boolean) l, (Boolean) r);
            }
            if (lb) {
                return 1;
            }
            if (rb) {
                return -1;
            }
            return Double.compare(number(l) + 0.0, number(r) + 0.0);
        }
    }

    private static Object applyOrder(String op, int order) {
        return switch (op) {
            case "<" -> order < 0;
            case ">" -> order > 0;
            case "=" -> order == 0;
            case "<>" -> order != 0;
            case "<=" -> order <= 0;
            default -> order >= 0;
        };
    }

    /** Текстовий вираз без клітинок: літерал або літерал, склеєний з цілим числом. */
    private record Text(String literal, Integer suffix) {
        String print() {
            String quoted = "\"" + literal + "\"";
            return suffix == null ? quoted : "(" + quoted + "&" + suffix + ")";
        }

        String value() {
            return suffix == null ? literal : literal + suffix;
        }
    }

    private record TextCompare(String op, Text left, Text right) implements Node {
        public String text() {
            return "(" + left.print() + op + right.print() + ")";
        }

        public Object eval(Double[] cells) {
            // порівняння тексту не залежить від регістру (DEV-46); у ASCII це порівняння після приведення до нижнього регістру
            return applyOrder(op, left.value().toLowerCase(java.util.Locale.ROOT).compareTo(right.value().toLowerCase(java.util.Locale.ROOT)));
        }
    }

    private record Length(Text of) implements Node {
        public String text() {
            return "LEN(" + of.print() + ")";
        }

        public Object eval(Double[] cells) {
            return (double) of.value().length();
        }
    }

    private record If(Node condition, Node then, Node otherwise) implements Node {
        public String text() {
            return "IF(" + condition.text() + ";" + then.text() + ";" + otherwise.text() + ")";
        }

        public Object eval(Double[] cells) {
            Object c = condition.eval(cells);
            if (isError(c)) {
                return c;
            }
            return (truth(c) ? then : otherwise).eval(cells); // вираз невибраної гілки не обчислюється
        }
    }

    /** {@code AND}/{@code OR} над скалярними аргументами без посилань: усі аргументи обчислюються, перша помилка зліва перемагає. */
    private record Junction(boolean and, List<Node> arguments) implements Node {
        public String text() {
            StringBuilder text = new StringBuilder(and ? "AND(" : "OR(");
            for (int i = 0; i < arguments.size(); i++) {
                text.append(i == 0 ? "" : ";").append(arguments.get(i).text());
            }
            return text.append(')').toString();
        }

        public Object eval(Double[] cells) {
            boolean result = and;
            for (Node argument : arguments) {
                Object x = argument.eval(cells);
                if (isError(x)) {
                    return x;
                }
                result = and ? result && truth(x) : result || truth(x);
            }
            return result;
        }
    }

    /** Агрегат над діапазоном клітинок A{from}:A{to} і, можливо, ще одним числовим аргументом. */
    private record Aggregate(String name, int from, int to, Node extra) implements Node {
        public String text() {
            return name + "([.A" + (from + 1) + ":.A" + (to + 1) + "]" + (extra == null ? "" : ";" + extra.text()) + ")";
        }

        public Object eval(Double[] cells) {
            List<Double> numbers = new ArrayList<>();
            for (int i = from; i <= to; i++) {
                if (cells[i] != null) { // порожні клітинки діапазону пропускаються
                    numbers.add(cells[i]);
                }
            }
            // посилання на порожню клітинку як окремий аргумент агрегата пропускається (специфікація OpenFormula), а не стає нулем
            boolean skippedEmptyReference = extra instanceof Ref r && cells[r.index()] == null;
            if (extra != null && !skippedEmptyReference) {
                Object x = extra.eval(cells);
                if (isError(x)) {
                    return x;
                }
                numbers.add(number(x)); // прямий логічний аргумент рахується як 1 або 0 (DEV-57)
            }
            switch (name) {
                case "COUNT":
                    return (double) numbers.size();
                case "SUM":
                    return numbers.stream().mapToDouble(Double::doubleValue).sum();
                case "PRODUCT": {
                    if (numbers.isEmpty()) {
                        return 0.0; // DEV-51: без чисел — 0, а не 1
                    }
                    double product = 1;
                    for (double n : numbers) {
                        product *= n;
                    }
                    return product;
                }
                case "MEDIAN": {
                    if (numbers.isEmpty()) {
                        return "#NUM!"; // DEV-51
                    }
                    List<Double> sorted = new ArrayList<>(numbers);
                    Collections.sort(sorted);
                    int middle = sorted.size() / 2;
                    return sorted.size() % 2 == 1 ? sorted.get(middle) : (sorted.get(middle - 1) + sorted.get(middle)) / 2;
                }
                case "MIN":
                    return numbers.isEmpty() ? 0.0 : numbers.stream().mapToDouble(Double::doubleValue).min().getAsDouble();
                case "MAX":
                    return numbers.isEmpty() ? 0.0 : numbers.stream().mapToDouble(Double::doubleValue).max().getAsDouble();
                default:
                    return numbers.isEmpty() ? "#DIV/0!" : numbers.stream().mapToDouble(Double::doubleValue).sum() / numbers.size();
            }
        }
    }

    private static final String[] COMPARISONS = {"<", ">", "=", "<>", "<=", ">="};
    private static final String[] AGGREGATES = {"SUM", "MIN", "MAX", "AVERAGE", "COUNT", "PRODUCT", "MEDIAN"};
    private static final String[] WORDS = {"a", "B", "ab", "AB", "b", "x y", ""};

    private static Text text(Random random) {
        return new Text(WORDS[random.nextInt(WORDS.length)], random.nextInt(3) == 0 ? random.nextInt(20) : null);
    }

    /** @param refs чи можна брати клітинки: у аргументах {@code AND}/{@code OR} посилання на порожню клітинку не береться */
    private static Node generate(Random random, int depth, boolean refs) {
        int pick = depth <= 0 ? random.nextInt(3) : random.nextInt(13);
        switch (pick) {
            case 0:
                double[] literals = {0, 1, 2, 3, 5, 7, 10, -1, -4, 0.5, 2.5, -1.5};
                return new Num(literals[random.nextInt(literals.length)]);
            case 1:
                return refs ? new Ref(random.nextInt(CELLS)) : new Num(random.nextInt(5));
            case 2:
                return new Logical(random.nextBoolean());
            case 3:
            case 4: {
                char[] ops = {'+', '-', '*', '/'};
                return new Arith(ops[random.nextInt(ops.length)], generate(random, depth - 1, refs), generate(random, depth - 1, refs));
            }
            case 5:
                switch (random.nextInt(3)) {
                    case 0:
                        return new Negate(generate(random, depth - 1, refs));
                    case 1:
                        return new Abs(generate(random, depth - 1, refs));
                    default:
                        return new Sqrt(generate(random, depth - 1, refs));
                }
            case 6:
            case 7: {
                int from = random.nextInt(CELLS);
                int to = from + random.nextInt(CELLS - from);
                Node extra = random.nextInt(3) == 0 ? generate(random, depth - 1, refs) : null;
                if (extra != null && extra.text().contains("IF(")) {
                    // IF передає далі саме посилання, а порожнє посилання агрегат пропускає, тож такий випадок оракул не моделює
                    extra = new Num(random.nextInt(5));
                }
                String name = AGGREGATES[random.nextInt(AGGREGATES.length)];
                return new Aggregate(name, from, to, name.equals("COUNT") ? null : extra);
            }
            case 8:
                return new Length(text(random));
            case 9:
                return new TextCompare(COMPARISONS[random.nextInt(COMPARISONS.length)], text(random), text(random));
            case 10: {
                List<Node> arguments = new ArrayList<>();
                for (int i = 1 + random.nextInt(3); i > 0; i--) {
                    arguments.add(generate(random, depth - 1, false));
                }
                return new Junction(random.nextBoolean(), arguments);
            }
            default: {
                Node condition = new Compare(COMPARISONS[random.nextInt(COMPARISONS.length)], generate(random, depth - 1, refs),
                        generate(random, depth - 1, refs));
                return new If(condition, generate(random, depth - 1, refs), generate(random, depth - 1, refs));
            }
        }
    }

    @Property(tries = 6000)
    void randomFormulasHaveTheValueTheIndependentOracleComputes(@ForAll long seed) {
        Random random = new Random(seed);
        Double[] cells = new Double[CELLS];
        double[] contents = {0, 1, 2, 3, 4, 5, 6, 8, -2, -7, 0.5, 2.5};
        for (int i = 0; i < CELLS; i++) {
            cells[i] = random.nextInt(10) < 3 ? null : contents[random.nextInt(contents.length)];
        }
        Node formula = generate(random, 4, true);

        Workbook book = new Workbook();
        Sheet sheet = book.addSheet("S");
        for (int i = 0; i < CELLS; i++) {
            if (cells[i] != null) {
                sheet.setCell("A" + (i + 1), Double.toString(cells[i]));
            }
        }
        String text = "=" + formula.text();
        sheet.setCell("C1", text);
        Value actual = sheet.getValue("C1");

        Object expected = formula.eval(cells);
        String context = text + " при A1..A" + CELLS + " = " + java.util.Arrays.toString(cells);
        if (isError(expected)) {
            assertThat(actual).as(context).isInstanceOf(ErrorValue.class);
            assertThat(((ErrorValue) actual).code().literal()).as(context).isEqualTo(expected);
        } else if (expected instanceof Boolean wantedLogical) {
            // результат-логічне значення рушій віддає окремим типом, а не числом
            assertThat(actual).as(context).isInstanceOf(LogicalValue.class);
            assertThat(((LogicalValue) actual).value()).as(context).isEqualTo(wantedLogical);
        } else {
            double wanted = number(expected);
            assertThat(actual).as(context).isInstanceOf(NumberValue.class);
            double got = ((NumberValue) actual).value();
            assertThat(got).as(context).isCloseTo(wanted, org.assertj.core.data.Offset.offset(1e-12 * Math.max(1, Math.abs(wanted))));
        }
    }
}
