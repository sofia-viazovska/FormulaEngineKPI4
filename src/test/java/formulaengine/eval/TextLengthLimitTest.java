package formulaengine.eval;

import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.eval.functions.FunctionRegistry;
import formulaengine.ref.CellAddress;
import formulaengine.value.ErrorValue;
import formulaengine.value.NumberValue;
import formulaengine.value.TextValue;
import formulaengine.value.Value;
import formulaengine.workbook.Sheet;
import formulaengine.workbook.Workbook;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * DEV-59: будь-яка функція чи оператор, що будує новий текст довший за 32767 символів, дає #VALUE!, і всі однаково, навіть
 * коли результат збігається з вхідним текстом. Перевіряється кожна функція й оператор, що повертають текст, на межі
 * (n−1, n, n+1) і далеко за нею, для тексту з однієї кодової одиниці UTF-16 на символ і для символів поза BMP, які
 * займають дві одиниці, але одну кодову точку.
 */
class TextLengthLimitTest {

    private static final int LIMIT = TextValue.MAX_LENGTH;

    /** Функція або оператор над клітинкою A1; результат — текст тієї самої довжини, що й вхід (або порожній). */
    private static final List<String> TEXT_FORMULAS = List.of(
            "TRIM([.A1])",
            "LEFT([.A1];99999)",
            "RIGHT([.A1];99999)",
            "MID([.A1];1;99999)",
            "UPPER([.A1])",
            "LOWER([.A1])",
            "SUBSTITUTE([.A1];\"_\";\"_\")",
            "SUBSTITUTE([.A1];\"\";\"x\")",
            "[.A1]&\"\"",
            "\"\"&[.A1]",
            "REPT([.A1];1)");

    static Stream<org.junit.jupiter.params.provider.Arguments> cases() {
        Stream.Builder<org.junit.jupiter.params.provider.Arguments> all = Stream.builder();
        for (String formula : TEXT_FORMULAS) {
            for (int length : new int[] {LIMIT - 1, LIMIT, LIMIT + 1, 40_000}) {
                all.add(org.junit.jupiter.params.provider.Arguments.of(formula, "_", length));
            }
            // 20000 символів поза BMP: 40000 одиниць UTF-16, але 20000 кодових точок, тож вміщується
            all.add(org.junit.jupiter.params.provider.Arguments.of(formula, "\uD83D\uDE00", 20_000));
            all.add(org.junit.jupiter.params.provider.Arguments.of(formula, "\uD83D\uDE00", LIMIT));
            all.add(org.junit.jupiter.params.provider.Arguments.of(formula, "\uD83D\uDE00", LIMIT + 1));
        }
        return all.build();
    }

    @ParameterizedTest(name = "{0} над {2} × U+{1}")
    @MethodSource("cases")
    void aResultThatFitsIsKeptAndALongerOneIsAValueError(String formula, String unit, int codePoints) {
        Workbook wb = new Workbook();
        Sheet s = wb.addSheet("S");
        String input = unit.repeat(codePoints);
        s.setCell("A1", input);
        s.setCell("B1", "=" + formula);
        Value result = s.getValue(CellAddress.of("B1"));
        if (codePoints <= LIMIT) {
            // у клітинці довгий текст лишається довільної довжини (DEV-59), результат вміщується в ліміт
            assertThat(result).isEqualTo(new TextValue(input));
        } else {
            assertThat(result).isEqualTo(ErrorValue.VALUE);
        }
    }

    /** Власне обрізання (а не повернення всього тексту): результат довжини n вміщується тоді й лише тоді, коли n ≤ 32767. */
    @ParameterizedTest(name = "{0} з {1} символів")
    @MethodSource("cuts")
    void aCutOfAVeryLongTextIsLimitedByTheLengthOfTheCutNotOfTheSource(String function, int cut) {
        Workbook wb = new Workbook();
        Sheet s = wb.addSheet("S");
        s.setCell("A1", "_".repeat(50_000));
        String call = switch (function) {
            case "LEFT" -> "LEFT([.A1];" + cut + ")";
            case "RIGHT" -> "RIGHT([.A1];" + cut + ")";
            default -> "MID([.A1];2;" + cut + ")";
        };
        s.setCell("B1", "=" + call);
        Value expected = cut <= LIMIT ? new TextValue("_".repeat(cut)) : ErrorValue.VALUE;
        assertThat(s.getValue(CellAddress.of("B1"))).isEqualTo(expected);
    }

    static Stream<org.junit.jupiter.params.provider.Arguments> cuts() {
        Stream.Builder<org.junit.jupiter.params.provider.Arguments> all = Stream.builder();
        for (String function : new String[] {"LEFT", "RIGHT", "MID"}) {
            for (int cut : new int[] {LIMIT - 1, LIMIT, LIMIT + 1, 40_000}) {
                all.add(org.junit.jupiter.params.provider.Arguments.of(function, cut));
            }
        }
        return all.build();
    }

    @Test
    void lengthOfATypedTextOverTheLimitIsStillComputable() {
        Workbook wb = new Workbook();
        Sheet s = wb.addSheet("S");
        s.setCell("A1", "q".repeat(40_000));
        s.setCell("B1", "=LEN([.A1])");
        assertThat(s.getValue(CellAddress.of("B1"))).isEqualTo(new NumberValue(40_000));
    }

    // DEV-74: лічильник, що не вміщується в int, — #VALUE! (LibreOffice: Err:502); усе до 2^31−1 працює
    @ParameterizedTest(name = "{0}")
    @org.junit.jupiter.params.provider.CsvSource(delimiter = '|', textBlock = """
            LEFT("hello";2147483647)                  | hello
            LEFT("hello";2147483647.9)                | hello
            LEFT("hello";2147483648)                  | #VALUE!
            LEFT("hello";1E300)                       | #VALUE!
            RIGHT("hello";2147483647)                 | hello
            RIGHT("hello";2147483648)                 | #VALUE!
            RIGHT("hello";1E300)                      | #VALUE!
            MID("hello";2;2147483647)                 | ello
            MID("hello";2;2147483648)                 | #VALUE!
            MID("hello";2147483647;1)                 |
            MID("hello";2147483648;1)                 | #VALUE!
            MID("hello";1E300;1)                      | #VALUE!
            SUBSTITUTE("aaa";"a";"b";2147483647)      | aaa
            SUBSTITUTE("aaa";"a";"b";2147483648)      | #VALUE!
            SUBSTITUTE("aaa";"a";"b";1E300)           | #VALUE!
            SUBSTITUTE("aaa";"a";"b";3)               | aab
            """)
    void aHugeCountIsAnErrorUpToTheIntegerLimitOnly(String formula, String expected) {
        String text = expected == null ? "" : expected;
        assertThat(EvalTestSupport.eval(formula)).isEqualTo(text.startsWith("#") ? text : "\"" + text + "\"");
    }

    /**
     * Ліміт стоїть в одному місці (реєстр функцій), а не в кожній функції, тож його тримає й функція, якої сьогодні
     * ще немає. Тест перебирає всі функції реєстру з усіма комбінаціями аргументів із пулу (довгий текст, порожній
     * текст, малі й великі числа) і вимагає, щоб жодна, окрім названих, не повернула текст довший за ліміт.
     */
    @Test
    void noFunctionOtherThanTheCellValuePassersReturnsATextOverTheLimit() {
        Workbook wb = new Workbook();
        Sheet s = wb.addSheet("S");
        s.setCell("A1", "_".repeat(40_000));
        List<String> pool = List.of("[.A1]", "\"\"", "1", "50000");
        List<String> formulas = new ArrayList<>();
        for (String name : FunctionRegistry.names()) {
            if (FunctionRegistry.returningCellValuesAsTheyAre().contains(name)) {
                continue;
            }
            formulas.add(name + "()");
            formulas.addAll(allCalls(name, pool, 4));
        }
        int row = 1;
        for (String formula : formulas) {
            String cell = "C" + row++;
            s.setCell(cell, "=" + formula);
            Value value = s.getValue(CellAddress.of(cell));
            if (value instanceof TextValue text) {
                assertThat(TextValue.length(text.value())).as(formula).isLessThanOrEqualTo(LIMIT);
            }
        }
        assertThat(formulas).hasSizeGreaterThan(5000);
    }

    private static List<String> allCalls(String name, List<String> pool, int maxArity) {
        List<String> calls = new ArrayList<>();
        List<List<String>> level = List.of(List.of());
        for (int arity = 1; arity <= maxArity; arity++) {
            List<List<String>> next = new ArrayList<>();
            for (List<String> prefix : level) {
                for (String argument : pool) {
                    List<String> extended = new ArrayList<>(prefix);
                    extended.add(argument);
                    next.add(extended);
                    calls.add(name + "(" + String.join(";", extended) + ")");
                }
            }
            level = next;
        }
        return calls;
    }

    @Test
    void theFunctionsThatPassCellValuesOnAreExactlyIfIndexAndVlookupAndKeepALongTextOfACell() {
        assertThat(FunctionRegistry.returningCellValuesAsTheyAre()).isEqualTo(Set.of("IF", "INDEX", "VLOOKUP"));
        Workbook wb = new Workbook();
        Sheet s = wb.addSheet("S");
        s.setCell("A1", "_".repeat(40_000));
        s.setCell("B1", "=IF(TRUE();[.A1];\"\")");
        s.setCell("B2", "=INDEX([.A1:.A1];1)");
        s.setCell("B3", "=VLOOKUP(\"_\";[.A1:.A1];1;FALSE())");
        s.setCell("B4", "=[.A1]");
        for (String cell : new String[] {"B1", "B2", "B4"}) {
            assertThat(s.getValue(CellAddress.of(cell))).as(cell).isEqualTo(new TextValue("_".repeat(40_000)));
        }
    }
}
