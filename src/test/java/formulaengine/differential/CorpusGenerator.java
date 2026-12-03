package formulaengine.differential;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Випадкові сценарії для D-02/D-03. Вирази типізовані: числа йдуть у числові контексти, текст — у текстові, логічні
 * значення — в умови. Так різниця у виборі типів (у LibreOffice логічного типу немає) не затуляє справжніх
 * розбіжностей; змішування типів перевіряє курований корпус D-01. Дані: стовпці A і C — числа, B — текст, частина
 * клітинок порожня; стовпець A відсортований за зростанням, бо пошук VLOOKUP без точного збігу на невпорядкованих даних
 * не визначений (двійковий пошук в одних реалізаціях, послідовний в інших). Генератор детермінований: однаковий seed дає ті самі формули.
 */
final class CorpusGenerator {

    private enum Type { NUM, TEXT, BOOL }

    private static final String[] NUMBERS = {"0", "1", "2", "3", "-1", "0.5", "-2.5", "10", "100", "1000000", "0.1", "7", "2.5", "1.005"};
    private static final String[] TEXTS = {"a", "abc", "hello", "x y", "apple", "banana", "10 apples", "ab", "b"};
    private static final String[] LITERAL_TEXTS = {"a", "abc", "", "hello", "apple", "b"};
    private static final String[] COMPUTED_DATA = {"=\"\"", "=1/0", "=\"\"&\"\""};
    private static final String[] EXPONENTS = {"0", "1", "2", "3", "0.5"}; // без від'ємних: 0^-n — DEV-44, його перевіряє курований корпус
    private static final String[] CRITERIA = {"\">1\"", "\"<=2\"", "\"<>0\"", "\"a\"", "\"apple\"", "\">=0.5\"", "\"=1\"", "1", "2", "\"abc\"",
            "\"<>\"", "\"\"", "\"<>a\"", "\"=\""};

    private final Random random;
    private final List<Type> formulaTypes = new ArrayList<>();

    CorpusGenerator(long seed) {
        this.random = new Random(seed);
    }

    List<Scenario> scenarios(int count, int formulasEach) {
        List<Scenario> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            result.add(scenario("R" + i, formulasEach));
        }
        return result;
    }

    private Scenario scenario(String name, int formulas) {
        Map<String, String> data = new LinkedHashMap<>();
        double[] sortedKeys = new double[6];
        for (int i = 0; i < sortedKeys.length; i++) {
            sortedKeys[i] = random.nextInt(40) / 4.0 - 3;
        }
        java.util.Arrays.sort(sortedKeys);
        for (int row = 1; row <= 6; row++) {
            data.put("A" + row, formulaengine.value.NumberText.format(sortedKeys[row - 1]));
            for (String column : new String[] {"B", "C"}) {
                if (random.nextInt(8) == 0) {
                    continue;
                }
                // Дані — не лише константи: порожній текст, логічне значення й помилка — це результат формули, і саме так їх
                // можна покласти в клітинку; тип значення клітинки так само потрапляє у функції над діапазонами
                data.put(column + row, random.nextInt(14) == 0 ? pick(COMPUTED_DATA) : column.equals("B") ? pick(TEXTS) : pick(NUMBERS));
            }
        }
        formulaTypes.clear();
        List<String> list = new ArrayList<>();
        for (int i = 0; i < formulas; i++) {
            Type type = Type.values()[random.nextInt(3)];
            list.add("=" + expression(type, 3, i));
            formulaTypes.add(type);
        }
        return new Scenario(name, data, list);
    }

    private String pick(String... options) {
        return options[random.nextInt(options.length)];
    }

    private String expression(Type type, int depth, int row) {
        return switch (type) {
            case NUM -> number(depth, row);
            case TEXT -> text(depth, row);
            case BOOL -> bool(depth, row);
        };
    }

    private String earlier(Type type, int row) {
        List<Integer> candidates = new ArrayList<>();
        for (int i = 0; i < row; i++) {
            if (formulaTypes.get(i) == type) {
                candidates.add(i + 1);
            }
        }
        return candidates.isEmpty() ? null : "[.E" + candidates.get(random.nextInt(candidates.size())) + "]";
    }

    private String numericCell() {
        return "[." + pick("A", "C") + (1 + random.nextInt(6)) + "]";
    }

    private String textCell() {
        return "[.B" + (1 + random.nextInt(6)) + "]";
    }

    private String range() {
        int column1 = random.nextInt(3);
        int column2 = column1 + random.nextInt(3 - column1);
        int row1 = 1 + random.nextInt(6);
        int row2 = row1 + random.nextInt(7 - row1);
        return "[." + "ABC".charAt(column1) + row1 + ":." + "ABC".charAt(column2) + row2 + "]";
    }

    private String wholeColumnOrRange() {
        if (random.nextInt(8) == 0) {
            char column = "ABC".charAt(random.nextInt(3));
            return "[." + column + ":." + column + "]";
        }
        return range();
    }

    private String number(int depth, int row) {
        if (depth == 0) {
            return random.nextInt(3) == 0 ? pick(NUMBERS) : numericLeaf(row);
        }
        return switch (random.nextInt(24)) {
            case 12 -> pick("COUNTIF", "AVERAGEIF") + "(" + columnRange(1 + random.nextInt(6)) + ";" + criterion(depth, row) + ")";
            case 13 -> "INDEX([.A1:.C6];" + (1 + random.nextInt(6)) + ";" + pick("1", "3") + ")";
            case 14 -> "MATCH(" + numericArgument(depth, row) + ";[.A" + (1 + random.nextInt(3)) + ":.A" + (4 + random.nextInt(3)) + "]"
                    + pick("", ";1", ";0", ";-1").replace(";-1", random.nextBoolean() ? ";0" : ";1") + ")";
            case 15 -> pick("LARGE", "SMALL") + "(" + sortedRange(true) + ")";
            case 16 -> pick("ROUNDUP", "ROUNDDOWN") + "(" + number(depth - 1, row) + ";" + (random.nextInt(7) - 3) + ")";
            case 17 -> "FIND(" + pick("\"a\"", "\"b\"", "\"lo\"", "\"p\"", "\" \"") + ";" + text(depth - 1, row) + (random.nextBoolean() ? ";" + (1 + random.nextInt(3)) : "") + ")";
            case 18 -> {
                int rows = 1 + random.nextInt(4);
                int first = 1 + random.nextInt(7 - rows);
                yield "SUMPRODUCT([.A" + first + ":.A" + (first + rows - 1) + "];[.C" + first + ":.C" + (first + rows - 1) + "])";
            }
            case 19 -> "RANK([.A" + (1 + random.nextInt(6)) + "];[.A1:.A6]" + pick("", ";0", ";1") + ")";
            case 20 -> "COUNTA(" + wholeColumnOrRange() + (random.nextBoolean() ? ";" + number(depth - 1, row) : "") + ")";
            case 21 -> "INT(" + number(depth - 1, row) + ")";
            case 22 -> "SQRT(" + number(depth - 1, row) + ")";
            case 23 -> "LEN(" + text(depth - 1, row) + ")";
            case 0 -> aggregate(depth, row);
            case 1 -> sumIf(depth, row);
            case 2 -> "ABS(" + number(depth - 1, row) + ")";
            case 3 -> "ROUND(" + number(depth - 1, row) + ";" + (random.nextInt(6) - 2) + ")";
            case 4 -> "MOD(" + number(depth - 1, row) + ";" + number(depth - 1, row) + ")";
            case 5 -> "IF(" + bool(depth - 1, row) + ";" + number(depth - 1, row) + ";" + number(depth - 1, row) + ")";
            case 6 -> "LEN(" + text(depth - 1, row) + ")";
            case 7 -> vlookup(depth, row, true);
            case 8 -> "DATE(" + (1900 + random.nextInt(200)) + ";" + (random.nextInt(30) - 6) + ";" + (random.nextInt(70) - 10) + ")";
            case 9 -> random.nextInt(5) == 0
                    ? "(" + number(depth - 1, row) + "^" + pick(EXPONENTS) + ")"
                    : "(" + number(depth - 1, row) + pick("+", "-", "*", "/") + number(depth - 1, row) + ")";
            case 10 -> random.nextBoolean() ? "-" + number(depth - 1, row) : "(" + number(depth - 1, row) + ")%";
            default -> numericLeaf(row);
        };
    }

    private String numericLeaf(int row) {
        String earlier = random.nextInt(5) == 0 ? earlier(Type.NUM, row) : null;
        return earlier != null ? earlier : numericCell();
    }

    private String text(int depth, int row) {
        if (depth == 0) {
            return random.nextBoolean() ? "\"" + pick(LITERAL_TEXTS) + "\"" : textCell();
        }
        return switch (random.nextInt(14)) {
            case 6 -> "RIGHT(" + text(depth - 1, row) + (random.nextBoolean() ? ";" + random.nextInt(6) : "") + ")";
            case 7 -> "MID(" + text(depth - 1, row) + ";" + (1 + random.nextInt(4)) + ";" + random.nextInt(5) + ")";
            case 8 -> pick("UPPER", "LOWER", "TRIM") + "(" + text(depth - 1, row) + ")";
            case 9 -> "SUBSTITUTE(" + text(depth - 1, row) + ";" + pick("\"a\"", "\"b\"", "\"p\"", "\" \"") + ";" + pick("\"x\"", "\"\"", "\"yy\"")
                    + (random.nextInt(3) == 0 ? ";" + (1 + random.nextInt(2)) : "") + ")";
            case 10 -> "REPT(" + text(depth - 1, row) + ";" + random.nextInt(4) + ")";
            case 11 -> "INDEX([.A1:.C6];" + (1 + random.nextInt(6)) + ";2)";
            case 12 -> "(" + text(depth - 1, row) + "&" + number(depth - 1, row) + ")";
            case 13 -> "LEFT(" + number(depth - 1, row) + ";" + (1 + random.nextInt(4)) + ")";
            case 0 -> "(" + text(depth - 1, row) + "&" + text(depth - 1, row) + ")";
            case 1 -> "LEFT(" + text(depth - 1, row) + (random.nextBoolean() ? ";" + random.nextInt(6) : "") + ")";
            case 2 -> "IF(" + bool(depth - 1, row) + ";" + text(depth - 1, row) + ";" + text(depth - 1, row) + ")";
            case 3 -> vlookup(depth, row, false);
            case 4 -> {
                String earlier = earlier(Type.TEXT, row);
                yield earlier != null ? earlier : textCell();
            }
            default -> textCell();
        };
    }

    private String bool(int depth, int row) {
        if (depth == 0) {
            return random.nextBoolean() ? "TRUE()" : "FALSE()";
        }
        return switch (random.nextInt(9)) {
            case 8 -> "EXACT(" + text(depth - 1, row) + ";" + text(depth - 1, row) + ")";
            case 0, 1 -> "(" + number(depth - 1, row) + pick("=", "<>", "<", "<=", ">", ">=") + number(depth - 1, row) + ")";
            case 2 -> "(" + text(depth - 1, row) + pick("=", "<>", "<", "<=", ">", ">=") + text(depth - 1, row) + ")";
            case 3 -> (random.nextBoolean() ? "AND(" : "OR(") + logicalArguments(depth, row) + ")";
            case 4 -> "ISERROR(" + expression(Type.values()[random.nextInt(3)], depth - 1, row) + ")";
            case 5 -> "ISBLANK([." + pick("A", "B", "C") + (1 + random.nextInt(6)) + "])";
            case 6 -> "IF(" + bool(depth - 1, row) + ";" + bool(depth - 1, row) + ";" + bool(depth - 1, row) + ")";
            default -> {
                String earlier = earlier(Type.BOOL, row);
                yield earlier != null ? earlier : (random.nextBoolean() ? "TRUE()" : "FALSE()");
            }
        };
    }

    private String logicalArguments(int depth, int row) {
        int count = 1 + random.nextInt(3);
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            parts.add(switch (random.nextInt(4)) {
                case 0 -> "[." + pick("A", "C") + (1 + random.nextInt(6)) + ":." + pick("A", "C") + (1 + random.nextInt(6)) + "]";
                case 1 -> number(depth - 1, row);
                default -> bool(depth - 1, row);
            });
        }
        return String.join(";", parts);
    }

    private String aggregate(int depth, int row) {
        int count = 1 + random.nextInt(3);
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            parts.add(random.nextInt(3) == 0 ? wholeColumnOrRange() : number(depth - 1, row));
        }
        return pick("SUM", "AVERAGE", "MIN", "MAX", "COUNT", "PRODUCT", "MEDIAN") + "(" + String.join(";", parts) + ")";
    }

    private String criterion(int depth, int row) {
        return random.nextInt(6) == 0 ? number(depth - 1, row) : pick(CRITERIA);
    }

    private String columnRange(int column) {
        char letter = "ABC".charAt(column % 3);
        int row1 = 1 + random.nextInt(6);
        int row2 = row1 + random.nextInt(7 - row1);
        return "[." + letter + row1 + ":." + letter + row2 + "]";
    }

    /** Діапазон зі стовпця A (там завжди числа) і номер, що вміщується в нього: {@code діапазон;k}. */
    private String sortedRange(boolean withIndex) {
        int row1 = 1 + random.nextInt(6);
        int row2 = row1 + random.nextInt(7 - row1);
        return "[.A" + row1 + ":.A" + row2 + "];" + (1 + random.nextInt(row2 - row1 + 1));
    }

    private String numericArgument(int depth, int row) {
        return random.nextBoolean() ? number(0, row) : pick(NUMBERS);
    }

    private String sumIf(int depth, int row) {
        String criterion = random.nextInt(6) == 0 ? number(depth - 1, row) : pick(CRITERIA);
        int column = random.nextInt(3);
        int row1 = 1 + random.nextInt(6);
        int row2 = row1 + random.nextInt(7 - row1);
        String testRange = "[." + "ABC".charAt(column) + row1 + ":." + "ABC".charAt(column) + row2 + "]";
        if (random.nextBoolean()) {
            return "SUMIF(" + testRange + ";" + criterion + ")";
        }
        char sumColumn = pick("A", "C").charAt(0);
        return "SUMIF(" + testRange + ";" + criterion + ";[." + sumColumn + row1 + ":." + sumColumn + row2 + "])";
    }

    private String vlookup(int depth, int row, boolean numericResult) {
        String table = "[.A" + (1 + random.nextInt(3)) + ":.C" + (4 + random.nextInt(3)) + "]";
        String tail = switch (random.nextInt(3)) {
            case 0 -> "";
            case 1 -> ";TRUE()";
            default -> ";FALSE()";
        };
        // ключ — лише аркушне значення чи посилання: порожній результат вкладеного VLOOKUP LibreOffice читає як 0, а ми — як порожній ключ
        String key = random.nextBoolean() ? number(0, row) : "\"" + pick(TEXTS) + "\"";
        int column = numericResult ? (random.nextBoolean() ? 1 : 3) : 2;
        return "VLOOKUP(" + key + ";" + table + ";" + column + tail + ")";
    }
}
