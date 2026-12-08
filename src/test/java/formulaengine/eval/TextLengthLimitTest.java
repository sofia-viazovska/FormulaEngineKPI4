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

    /**
     * Узагальнення знахідки R10 про {@code &}: той самий ліміт для кожної текстової формули, коли в самому вході пари сурогатів
     * утворюються на швах повторів (низький сурогат, потім високий), тож довжина в кодових точках не дорівнює ні кількості
     * одиниць UTF-16, ні сумі довжин частин. Межа тримається за справжньою кількістю кодових точок.
     */
    @ParameterizedTest(name = "{0} над текстом із {1} кодових точок і швами сурогатів")
    @MethodSource("seamCases")
    void theLimitFollowsTheRealCodePointCountWhenPairsFormAtSeams(String formula, int codePoints) {
        Workbook wb = new Workbook();
        Sheet s = wb.addSheet("S");
        String input = "\uDE00" + "\uD83D\uDE00".repeat(codePoints - 2) + "\uD83D"; // 1 + (n − 2) + 1 кодових точок
        assertThat(TextValue.length(input)).isEqualTo(codePoints);
        s.setCell("A1", input);
        s.setCell("B1", "=" + formula);
        Value result = s.getValue(CellAddress.of("B1"));
        assertThat(result).isEqualTo(codePoints <= LIMIT ? new TextValue(input) : ErrorValue.VALUE);
    }

    static Stream<org.junit.jupiter.params.provider.Arguments> seamCases() {
        Stream.Builder<org.junit.jupiter.params.provider.Arguments> all = Stream.builder();
        for (String formula : TEXT_FORMULAS) {
            for (int codePoints : new int[] {LIMIT - 1, LIMIT, LIMIT + 1}) {
                all.add(org.junit.jupiter.params.provider.Arguments.of(formula, codePoints));
            }
        }
        return all.build();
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

    private static Value evaluate(String formula) {
        Workbook wb = new Workbook();
        Sheet s = wb.addSheet("S");
        s.setCell("A1", "=" + formula);
        return s.getValue(CellAddress.of("A1"));
    }

    /**
     * DEV-53, DEV-59: {@code SUBSTITUTE} вираховує довжину результату до побудови (кількість замін × різницю довжин).
     * Кожна складова цього обчислення має підтвердити себе на межі 32767: результат рівно 32767 приймається, 32768 — {@code #VALUE!}.
     */
    @ParameterizedTest(name = "{0} = {1}")
    @org.junit.jupiter.params.provider.CsvSource(delimiter = '|', textBlock = """
            LEN(SUBSTITUTE(REPT("a";32766);"a";"bb";1))                     | 32767
            LEN(SUBSTITUTE(REPT("a";32767);"a";"bb";1))                     | #VALUE!
            LEN(SUBSTITUTE(REPT("a";16383)&"b";"a";"bb"))                   | 32767
            LEN(SUBSTITUTE(REPT("a";16383)&"bb";"a";"bb"))                  | #VALUE!
            LEN(SUBSTITUTE(REPT("aa";16383)&"c";"aa";"b"))                  | 16384
            LEN(SUBSTITUTE(REPT("a";32767);"a";"bb";32767))                 | #VALUE!
            LEN(SUBSTITUTE(REPT("a";32767);"a";"bb";32768))                 | 32767
            LEN(SUBSTITUTE(REPT("a";32765)&"b";"a";"bb";2))                 | 32767
            LEN(SUBSTITUTE(REPT("a";32767);"b";"cc"))                       | 32767
            LEN(SUBSTITUTE(REPT("a";32767);"a";"a"))                        | 32767
            LEN(SUBSTITUTE("aaa"&REPT("b";32763);"aa";"aaa"))               | 32767
            LEN(SUBSTITUTE("aaa"&REPT("b";32764);"aa";"aaa"))               | #VALUE!
            LEN(SUBSTITUTE(REPT("😀";16383);"😀";"ab"))                      | 32766
            LEN(SUBSTITUTE(REPT("😀";16384);"😀";"ab"))                      | #VALUE!
            LEN(SUBSTITUTE(REPT("😀";20000);"😀";"a"))                       | 20000
            LEN(SUBSTITUTE(REPT("a";32767);"a";"😀"))                        | 32767
            LEN(SUBSTITUTE(REPT("a";32766)&"b";"b";"😀😀"))                  | #VALUE!
            LEN(SUBSTITUTE(REPT("a";32765)&"b";"b";"😀😀"))                  | 32767
            """)
    void substituteChecksItsResultLengthExactlyAtTheLimit(String formula, String expected) {
        Value v = evaluate(formula);
        if (expected.startsWith("#")) {
            assertThat(v).isEqualTo(ErrorValue.VALUE);
        } else {
            assertThat(v).isEqualTo(new NumberValue(Double.parseDouble(expected)));
        }
    }

    private static Value evaluateOver(String a1, String formula) {
        Workbook wb = new Workbook();
        Sheet s = wb.addSheet("S");
        s.setCell("A1", a1);
        s.setCell("B1", "=" + formula);
        return s.getValue(CellAddress.of("B1"));
    }

    /**
     * Текст, побудований з частин, може склеїти розділену сурогатну пару: довжина в кодових точках тоді менша за суму довжин частин.
     * Попередній підрахунок не вправі відхиляти результат, який насправді вміщується.
     */
    @Test
    void aSurrogatePairJoinedAtASeamIsCountedAsOneCharacter() {
        String seam = "\uDE00\uD83D"; // низький сурогат, потім високий: на стиках повторів утворюється пара
        assertThat(evaluateOver(seam, "LEN(REPT([.A1];16384))")).isEqualTo(new NumberValue(16385));
        assertThat(evaluateOver(seam, "LEN(REPT([.A1];32766))")).isEqualTo(new NumberValue(32767));
        assertThat(evaluateOver(seam, "LEN(REPT([.A1];32767))")).isEqualTo(ErrorValue.VALUE);
        assertThat(evaluateOver(seam, "LEN(REPT([.A1];40000))")).isEqualTo(ErrorValue.VALUE);
    }

    // DEV-53, DEV-59: SUBSTITUTE не відхиляє результат, що вміщується, навіть коли введений текст довший за ліміт або заміна склеює пару
    @Test
    void substituteAcceptsAResultThatFitsEvenWhenTheTypedInputIsLongerOrASubstitutionJoinsAPair() {
        String filler = "b".repeat(32767);
        assertThat(evaluateOver("a" + filler, "LEN(SUBSTITUTE([.A1];\"a\";\"\"))")).isEqualTo(new NumberValue(32767));
        assertThat(evaluateOver("a" + filler, "LEN(SUBSTITUTE([.A1];\"a\";\"\";1))")).isEqualTo(new NumberValue(32767));
        assertThat(evaluateOver("aa" + filler, "LEN(SUBSTITUTE([.A1];\"a\";\"\"))")).isEqualTo(new NumberValue(32767));
        assertThat(evaluateOver("a" + filler, "LEN(SUBSTITUTE([.A1];\"a\";\"\";2))")).as("другого входження немає: текст не змінюється, а він довший за ліміт")
                .isEqualTo(ErrorValue.VALUE);
        String joins = "b".repeat(32766) + "\uD83Dx\uDE00";
        assertThat(evaluateOver(joins, "LEN(SUBSTITUTE([.A1];\"x\";\"\"))")).as("високий і низький сурогати склеюються").isEqualTo(new NumberValue(32767));
        assertThat(evaluateOver(joins, "LEN(SUBSTITUTE([.A1];\"x\";\"y\"))")).isEqualTo(ErrorValue.VALUE);
    }

    /**
     * Збіг на самому початку тексту і єдиний збіг, який замінюють за номером входження, входять у попередній підрахунок:
     * інакше довжина результату завищується (65536 одиниць замість 35536) і коректний результат відкидається. Це не «лише
     * ресурси»: відповідь змінюється (R10, знахідка 3; мутанти TextFunctions:181 і :184).
     */
    @Test
    void substituteCountsAMatchAtTheStartAndTheOnlyNumberedMatch() {
        Workbook wb = new Workbook();
        Sheet s = wb.addSheet("S");
        s.setCell("B1", "a".repeat(30_000));
        s.setCell("A1", "a".repeat(30_000) + "😀".repeat(17_768)); // введений текст понад ліміт
        s.setCell("C1", "=LEN(SUBSTITUTE([.A1];[.B1];\"\"))");
        s.setCell("C2", "=LEN(SUBSTITUTE([.A1];[.B1];\"\";1))");
        s.setCell("C3", "=LEN(SUBSTITUTE([.A1];[.B1];\"\";2))"); // другого входження немає: текст довший за ліміт лишається як є
        assertThat(s.getValue(CellAddress.of("C1"))).isEqualTo(new NumberValue(17_768));
        assertThat(s.getValue(CellAddress.of("C2"))).isEqualTo(new NumberValue(17_768));
        assertThat(s.getValue(CellAddress.of("C3"))).isEqualTo(ErrorValue.VALUE);
    }

    // DEV-59: оператор & не складає довжини частин окремо: розділена сурогатна пара на стику — одна кодова точка (R10, знахідка 1)
    @Test
    void concatenationJoiningASplitSurrogatePairCountsItAsOneCharacter() {
        Workbook wb = new Workbook();
        Sheet s = wb.addSheet("S");
        s.setCell("A1", "\uD83D");
        s.setCell("A2", "\uDE00");
        s.setCell("B1", "=LEN(REPT([.A1];32767)&[.A2])");
        s.setCell("B2", "=LEN(REPT([.A1];32766)&[.A2])");
        s.setCell("B3", "=LEN(REPT([.A1];32768)&[.A2])");
        s.setCell("B4", "=LEN([.A1]&[.A2])");
        assertThat(s.getValue(CellAddress.of("B1"))).isEqualTo(new NumberValue(32_767));
        assertThat(s.getValue(CellAddress.of("B2"))).isEqualTo(new NumberValue(32_766));
        assertThat(s.getValue(CellAddress.of("B3"))).isEqualTo(ErrorValue.VALUE);
        assertThat(s.getValue(CellAddress.of("B4"))).isEqualTo(new NumberValue(1));
    }

    /**
     * DEV-53: результат заміни, що не вміщується, відкидається до побудови. Без попередньої перевірки (мутант TextFunctions:186,
     * названий «лише ресурси») цей виклик почав би будувати текст із 2,5·10⁹ символів і впав би з нестачею пам'яті замість
     * {@code #VALUE!}: ресурс тут і є спостережна різниця.
     */
    @Test
    void aSubstitutionWhoseResultWouldBeGigabytesIsRefusedWithoutBeingBuilt() {
        Workbook wb = new Workbook();
        Sheet s = wb.addSheet("S");
        s.setCell("A1", "a".repeat(50_000));
        s.setCell("A2", "b".repeat(50_000));
        s.setCell("B1", "=SUBSTITUTE([.A1];\"a\";[.A2])");
        assertThat(s.getValue(CellAddress.of("B1"))).isEqualTo(ErrorValue.VALUE);
    }

    // DEV-53: попередній підрахунок не рахує заміну, якої не буде (номер входження більший за кількість збігів)
    @Test
    void substituteDoesNotCountAReplacementThatNeverHappens() {
        String longReplacement = "r".repeat(70_000); // введений текст, довший за ліміт
        assertThat(evaluateOver(longReplacement, "LEN(SUBSTITUTE(\"aaa\";\"a\";[.A1];5))")).isEqualTo(new NumberValue(3));
        assertThat(evaluateOver(longReplacement, "LEN(SUBSTITUTE(\"aaa\";\"a\";[.A1];3))")).isEqualTo(ErrorValue.VALUE);
        assertThat(evaluateOver(longReplacement, "LEN(SUBSTITUTE(\"aaa\";\"b\";[.A1]))")).isEqualTo(new NumberValue(3));
    }

    // DEV-53, DEV-59: введений текст довший за ліміт, а результат заміни коротший: попередній підрахунок не вправі відхилити коректне
    @Test
    void substituteThatShrinksATypedTextBelowTheLimitIsAccepted() {
        String typed = "a".repeat(50_000);
        assertThat(evaluateOver(typed, "LEN(SUBSTITUTE([.A1];\"a\";\"\"))")).isEqualTo(new NumberValue(0));
        assertThat(evaluateOver(typed, "LEN(SUBSTITUTE([.A1];\"aa\";\"\"))")).isEqualTo(new NumberValue(0));
        assertThat(evaluateOver(typed + "b", "LEN(SUBSTITUTE([.A1];\"a\";\"\"))")).isEqualTo(new NumberValue(1));
        assertThat(evaluateOver("ab".repeat(30_000), "LEN(SUBSTITUTE([.A1];\"ab\";\"c\"))")).isEqualTo(new NumberValue(30_000));
    }
}
