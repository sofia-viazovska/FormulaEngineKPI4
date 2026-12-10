package formulaengine.eval;

import static formulaengine.eval.EvalTestSupport.eval;
import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.eval.functions.FunctionRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * U-28: матриця негативних сценаріїв «функція × позиція аргумента × клас помилки». Для кожної функції є короткий опис
 * (скільки аргументів і якого роду); очікування виводяться з нього правилами, а не з поведінки реалізації:
 * <ul>
 * <li>аргумент-помилка (1/0) поширюється, окрім явних винятків (ISERROR, ISBLANK, гілки IF, COUNT);</li>
 * <li>текст «abc» на місці числа чи логічного значення — #VALUE!;</li>
 * <li>число на місці діапазону — #VALUE!;</li>
 * <li>діапазон на місці скаляра, що не перетинає рядок формули (неявний перетин) — #VALUE!;</li>
 * <li>кількість аргументів поза [мін; макс] — #VALUE!;</li>
 * <li>межі області значень кожної функції та помилки всередині діапазону — у таблицях {@link #DOMAIN} і {@link #ERROR_IN_RANGE}.</li>
 * </ul>
 * Кожна функція реєстру мусить мати опис: нова функція без нього валить {@link #everyRegisteredFunctionHasASpec}.
 */
class NegativeScenarioMatrixTest {

    /**
     * Дані, на які спираються формули цього класу (аркуш Sheet1; формули обчислюються з клітинки D2):
     * <pre>
     *      A       B         C     D   E        G
     *  1   1       apple     10        #DIV/0!
     *  2   2       Banana    20
     *  3   3       apple     30
     *  4   "4"    10
     *  5   TRUE    ""
     *  7                                        "z"   (далеко від решти: розтягує використану область)
     * </pre>
     * Аркуш Data: A1 = 100.
     */
    private static MapBook data() {
        return MapBook.cells(
                "A1", 1, "A2", 2, "A3", 3, "A4", "4", "A5", true,
                "B1", "apple", "B2", "Banana", "B3", "apple", "B4", 10, "B5", "",
                "C1", 10, "C2", 20, "C3", 30,
                "E1", formulaengine.value.ErrorValue.DIV0,
                "G7", "z", "H1", true, "H2", false, "H3", 0.6)
                .put("Data", "A1", 100);
    }

    private enum Kind { NUMBER, TEXT, LOGICAL, ANY, RANGE, CRITERION, AGGREGATED }

    /** @param max {@code -1} для змінної кількості аргументів */
    private record Spec(String name, int min, int max, Kind... kinds) {
        Kind kind(int position) {
            return kinds[Math.min(position, kinds.length - 1)];
        }

        boolean variadic() {
            return max < 0;
        }
    }

    private static final List<Spec> SPECS = List.of(
            new Spec("SUM", 1, -1, Kind.AGGREGATED), new Spec("AVERAGE", 1, -1, Kind.AGGREGATED),
            new Spec("MIN", 1, -1, Kind.AGGREGATED), new Spec("MAX", 1, -1, Kind.AGGREGATED),
            new Spec("COUNT", 1, -1, Kind.AGGREGATED),
            new Spec("SUMIF", 2, 3, Kind.RANGE, Kind.CRITERION, Kind.RANGE),
            new Spec("COUNTIF", 2, 2, Kind.RANGE, Kind.CRITERION),
            new Spec("AVERAGEIF", 2, 3, Kind.RANGE, Kind.CRITERION, Kind.RANGE),
            new Spec("ABS", 1, 1, Kind.NUMBER),
            new Spec("ROUND", 1, 2, Kind.NUMBER, Kind.NUMBER),
            new Spec("MOD", 2, 2, Kind.NUMBER, Kind.NUMBER),
            new Spec("IF", 1, 3, Kind.LOGICAL, Kind.ANY, Kind.ANY),
            new Spec("AND", 1, -1, Kind.LOGICAL), new Spec("OR", 1, -1, Kind.LOGICAL),
            new Spec("ISERROR", 1, 1, Kind.ANY), new Spec("ISBLANK", 1, 1, Kind.ANY),
            new Spec("TRUE", 0, 0), new Spec("FALSE", 0, 0),
            new Spec("LEFT", 1, 2, Kind.TEXT, Kind.NUMBER), new Spec("RIGHT", 1, 2, Kind.TEXT, Kind.NUMBER),
            new Spec("MID", 3, 3, Kind.TEXT, Kind.NUMBER, Kind.NUMBER),
            new Spec("LEN", 1, 1, Kind.TEXT), new Spec("UPPER", 1, 1, Kind.TEXT), new Spec("LOWER", 1, 1, Kind.TEXT),
            new Spec("VLOOKUP", 3, 4, Kind.ANY, Kind.RANGE, Kind.NUMBER, Kind.LOGICAL),
            new Spec("INDEX", 2, 3, Kind.RANGE, Kind.NUMBER, Kind.NUMBER),
            new Spec("MATCH", 2, 3, Kind.ANY, Kind.RANGE, Kind.NUMBER),
            new Spec("DATE", 3, 3, Kind.NUMBER, Kind.NUMBER, Kind.NUMBER),
            new Spec("PRODUCT", 1, -1, Kind.AGGREGATED), new Spec("MEDIAN", 1, -1, Kind.AGGREGATED),
            new Spec("LARGE", 2, 2, Kind.RANGE, Kind.NUMBER), new Spec("SMALL", 2, 2, Kind.RANGE, Kind.NUMBER),
            new Spec("ROUNDUP", 1, 2, Kind.NUMBER, Kind.NUMBER), new Spec("ROUNDDOWN", 1, 2, Kind.NUMBER, Kind.NUMBER),
            new Spec("FIND", 2, 3, Kind.TEXT, Kind.TEXT, Kind.NUMBER),
            new Spec("SUBSTITUTE", 3, 4, Kind.TEXT, Kind.TEXT, Kind.TEXT, Kind.NUMBER),
            new Spec("TRIM", 1, 1, Kind.TEXT), new Spec("EXACT", 2, 2, Kind.TEXT, Kind.TEXT),
            new Spec("SUMPRODUCT", 1, -1, Kind.RANGE), new Spec("RANK", 2, 3, Kind.NUMBER, Kind.RANGE, Kind.NUMBER),
            new Spec("COUNTA", 1, -1, Kind.ANY), new Spec("REPT", 2, 2, Kind.TEXT, Kind.NUMBER),
            new Spec("INT", 1, 1, Kind.NUMBER), new Spec("SQRT", 1, 1, Kind.NUMBER));

    /** Правильний аргумент кожного роду: з ним усі інші позиції виклику коректні. */
    private static String valid(Kind kind, Spec spec, int position) {
        return switch (kind) {
            case NUMBER, ANY, AGGREGATED -> "1";
            case TEXT -> "\"abc\"";
            case LOGICAL -> "TRUE()";
            case CRITERION -> "\">1\"";
            case RANGE -> spec.name().equals("VLOOKUP") || spec.name().equals("INDEX") ? "[.A1:.C3]" : "[.A1:.A3]";
        };
    }

    private static String call(Spec spec, int arguments, int replaced, String replacement) {
        List<String> args = new ArrayList<>();
        for (int i = 0; i < arguments; i++) {
            args.add(i == replaced ? replacement : valid(spec.kind(i), spec, i));
        }
        return spec.name() + "(" + String.join(";", args) + ")";
    }

    /**
     * Винятки з правила «помилка в аргументі поширюється»: функція/позиція → результат. Умова TRUE() у зразку IF
     * обирає гілку «так» (позиція 1), тож помилка в ній поширюється за загальним правилом, а гілка «ні» (позиція 2)
     * не обчислюється взагалі.
     */
    private static final Map<String, String> ERROR_ARGUMENT_EXCEPTIONS = Map.of(
            "ISERROR/0", "TRUE",
            "ISBLANK/0", "FALSE",
            "IF/2", "1",
            "COUNTA/0", "1",
            "COUNTA/1", "2");

    private static String expectedForErrorArgument(Spec spec, int position, String errorCode) {
        return ERROR_ARGUMENT_EXCEPTIONS.getOrDefault(spec.name() + "/" + position, errorCode);
    }

    /**
     * Дві помилки: {@code 1/0} зліва й {@code NOSUCH()} справа в перших двох позиціях. Перемагає ліва (DEV-39), крім
     * функцій, що помилок не повертають, а рахують (COUNT, COUNTA), і ISERROR/ISBLANK, які мають один аргумент.
     */
    static Stream<Arguments> twoErrorArguments() {
        List<Arguments> cases = new ArrayList<>();
        for (Spec spec : SPECS) {
            if (spec.max() == 1 || spec.max() == 0) {
                continue;
            }
            int arguments = Math.max(spec.min(), 2);
            String formula = spec.name() + "(" + java.util.stream.IntStream.range(0, arguments)
                    .mapToObj(i -> i == 0 ? "1/0" : i == 1 ? "NOSUCH()" : valid(spec.kind(i), spec, i))
                    .collect(java.util.stream.Collectors.joining(";")) + ")";
            String expected = switch (spec.name()) {
                case "COUNT" -> "0";
                case "COUNTA" -> "2";
                default -> "#DIV/0!";
            };
            cases.add(Arguments.of(formula, expected));
        }
        return cases.stream();
    }

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("twoErrorArguments")
    void whenTwoArgumentsAreErrorsTheLeftOneWins(String formula, String expected) {
        assertThat(eval(formula, data())).as(formula).isEqualTo(expected);
    }

    /** Агрегат над діапазоном з TRUE, FALSE і 0.6 дорівнює агрегату від самого 0.6: логічні клітинки пропускаються. */
    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"SUM,0.6", "AVERAGE,0.6", "MIN,0.6", "MAX,0.6", "PRODUCT,0.6", "MEDIAN,0.6", "COUNT,1"})
    void aggregatesSkipLogicalCellsReadThroughAReference(String function, String expected) {
        assertThat(eval(function + "([.H1:.H3])", data())).as(function).isEqualTo(eval(function + "(0.6)", data())).isEqualTo(expected);
    }

    static Stream<Arguments> errorArguments() {
        List<Arguments> cases = new ArrayList<>();
        for (Spec spec : SPECS) {
            if (spec.variadic() && spec.kinds().length > 0 && spec.kind(0) == Kind.AGGREGATED) {
                continue; // агрегати: окремо нижче, бо COUNT помилок не поширює
            }
            int positions = spec.variadic() ? 2 : spec.max();
            for (int position = 0; position < positions; position++) {
                int arguments = Math.max(spec.min(), position + 1);
                cases.add(Arguments.of(call(spec, arguments, position, "1/0"), expectedForErrorArgument(spec, position, "#DIV/0!")));
                // ту саму перевірку з помилкою, яку жодна функція не породжує сама: #DIV/0! могла б виникнути в самій функції
                cases.add(Arguments.of(call(spec, arguments, position, "NOSUCH()"), expectedForErrorArgument(spec, position, "#NAME?")));
            }
        }
        return cases.stream();
    }

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("errorArguments")
    void anErrorArgumentPropagatesUnlessTheFunctionIsMeantToCatchItOrNeverEvaluatesIt(String formula, String expected) {
        assertThat(eval(formula, data())).as(formula).isEqualTo(expected);
    }

    static Stream<Arguments> aggregatedErrorArguments() {
        return SPECS.stream().filter(s -> s.kinds().length > 0 && s.kind(0) == Kind.AGGREGATED).flatMap(s -> Stream.of(
                Arguments.of(s.name() + "(1/0)", s.name().equals("COUNT") ? "0" : "#DIV/0!"),
                Arguments.of(s.name() + "(1;1/0)", s.name().equals("COUNT") ? "1" : "#DIV/0!"),
                Arguments.of(s.name() + "(1/0;1)", s.name().equals("COUNT") ? "1" : "#DIV/0!"),
                Arguments.of(s.name() + "(NOSUCH())", s.name().equals("COUNT") ? "0" : "#NAME?"),
                Arguments.of(s.name() + "(1;NOSUCH())", s.name().equals("COUNT") ? "1" : "#NAME?")));
    }

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("aggregatedErrorArguments")
    void aggregatesPropagateAnErrorArgumentExceptCountWhichSkipsIt(String formula, String expected) {
        assertThat(eval(formula, data())).as(formula).isEqualTo(expected);
    }

    static Stream<Arguments> wrongTypes() {
        List<Arguments> cases = new ArrayList<>();
        for (Spec spec : SPECS) {
            if (spec.variadic() && spec.kinds().length > 0 && spec.kind(0) == Kind.AGGREGATED) {
                continue;
            }
            int positions = spec.variadic() ? 2 : spec.max();
            for (int position = 0; position < positions; position++) {
                Kind kind = spec.kind(position);
                int arguments = Math.max(spec.min(), position + 1);
                switch (kind) {
                    case NUMBER, LOGICAL -> cases.add(Arguments.of(call(spec, arguments, position, "\"abc\""), "#VALUE!"));
                    case RANGE -> {
                        cases.add(Arguments.of(call(spec, arguments, position, "5"), "#VALUE!"));
                        if (position < spec.min()) {
                            // пропущений обов'язковий аргумент у позиції діапазону, напр. VLOOKUP(1;;2): не скаляр і не діапазон (R12, знахідка 4)
                            cases.add(Arguments.of(call(spec, arguments, position, ""), "#VALUE!"));
                        }
                    }
                    default -> { }
                }
                if (!spec.variadic() && (kind == Kind.NUMBER || kind == Kind.TEXT || kind == Kind.LOGICAL)) {
                    // діапазон, що не перетинає рядок формули (D2), не стає скаляром; AND і OR діапазони приймають як послідовність
                    cases.add(Arguments.of(call(spec, arguments, position, "[.A10:.A12]"), "#VALUE!"));
                }
            }
        }
        return cases.stream();
    }

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("wrongTypes")
    void aValueOfTheWrongKindIsAValueError(String formula, String expected) {
        assertThat(eval(formula, data())).as(formula).isEqualTo(expected);
    }

    static Stream<Arguments> aggregatedWrongTypes() {
        return Stream.of("SUM", "AVERAGE", "MIN", "MAX", "PRODUCT", "MEDIAN").flatMap(name -> Stream.of(
                Arguments.of(name + "(\"abc\")", "#VALUE!"), Arguments.of(name + "(1;\"abc\")", "#VALUE!")));
    }

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("aggregatedWrongTypes")
    void aTextArgumentWrittenDirectlyIntoAnAggregateIsAValueError(String formula, String expected) {
        assertThat(eval(formula, data())).as(formula).isEqualTo(expected);
    }

    @Test
    void countIgnoresATextArgumentInsteadOfFailing() {
        assertThat(eval("COUNT(\"abc\")")).isEqualTo("0");
    }

    static Stream<Arguments> arity() {
        List<Arguments> cases = new ArrayList<>();
        for (Spec spec : SPECS) {
            if (spec.min() > 0) {
                cases.add(Arguments.of(spec.name() + "(" + String.join(";", java.util.Collections.nCopies(spec.min() - 1, "1")) + ")",
                        "#VALUE!"));
            }
            if (!spec.variadic()) {
                cases.add(Arguments.of(spec.name() + "(" + String.join(";", java.util.Collections.nCopies(spec.max() + 1, "1")) + ")",
                        "#VALUE!"));
            }
        }
        return cases.stream();
    }

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("arity")
    void aWrongNumberOfArgumentsIsAValueError(String formula, String expected) {
        assertThat(eval(formula, data())).as(formula).isEqualTo(expected);
    }

    /** Межі області значень: формула → результат. Кожен рядок виведено з правила функції в README. */
    private static final Map<String, String> DOMAIN = Map.ofEntries(
            Map.entry("MOD(5;0)", "#DIV/0!"),
            Map.entry("MOD(0;5)", "0"),
            Map.entry("ROUND(5;1E5)", "5"),
            Map.entry("ROUND(\"x\";1)", "#VALUE!"),
            Map.entry("LEFT(\"abc\";-1)", "#VALUE!"),
            Map.entry("RIGHT(\"abc\";-1)", "#VALUE!"),
            Map.entry("MID(\"abc\";0;1)", "#VALUE!"),
            Map.entry("MID(\"abc\";1;-1)", "#VALUE!"),
            Map.entry("DATE(-1;1;1)", "#NUM!"),
            Map.entry("DATE(10000;1;1)", "#NUM!"),
            Map.entry("VLOOKUP(1;[.A1:.C3];0)", "#VALUE!"),
            Map.entry("VLOOKUP(1;[.A1:.C3];4)", "#REF!"),
            Map.entry("VLOOKUP(99;[.A1:.C3];1;FALSE())", "#N/A"),
            Map.entry("INDEX([.A1:.C3];0;1)", "#VALUE!"),
            Map.entry("INDEX([.A1:.C3];4;1)", "#REF!"),
            Map.entry("INDEX([.A1:.C3];1;4)", "#REF!"),
            Map.entry("MATCH(0;[.A1:.A3])", "#N/A"),
            Map.entry("MATCH(1;[.A1:.C3];0)", "#N/A"),
            Map.entry("AVERAGE([.G1:.G3])", "#DIV/0!"),
            Map.entry("AVERAGEIF([.A1:.A3];\">99\")", "#DIV/0!"),
            Map.entry("SUM([.G1:.G3])", "0"),
            Map.entry("LARGE([.A1:.A3];4)", "#NUM!"),
            Map.entry("SMALL([.A1:.A3];0)", "#NUM!"),
            Map.entry("MEDIAN([.G1:.G3])", "#NUM!"),
            Map.entry("PRODUCT([.G1:.G3])", "0"),
            Map.entry("FIND(\"x\";\"abc\")", "#VALUE!"),
            Map.entry("FIND(\"a\";\"abc\";0)", "#VALUE!"),
            Map.entry("SUBSTITUTE(\"abc\";\"b\";\"x\";0)", "#VALUE!"),
            Map.entry("SQRT(-1)", "#NUM!"),
            Map.entry("RANK(99;[.A1:.A3])", "#N/A"),
            Map.entry("REPT(\"a\";-1)", "#VALUE!"),
            Map.entry("COUNTA([.G1:.G3])", "0"),
            Map.entry("SUMPRODUCT([.G1:.G3];[.A1:.A3])", "0"),
            Map.entry("NOSUCH(1)", "#NAME?"),
            Map.entry("[$Missing.A1]", "#REF!"));

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("domain")
    void valuesOutsideTheDomainGiveTheErrorTheFunctionRuleSays(String formula, String expected) {
        assertThat(eval(formula, data())).as(formula).isEqualTo(expected);
    }

    static Stream<Arguments> domain() {
        return DOMAIN.entrySet().stream().map(e -> Arguments.of(e.getKey(), e.getValue()));
    }

    /** Помилка всередині діапазону (E1 = #DIV/0!): що робить кожна функція з діапазоном. */
    private static final Map<String, String> ERROR_IN_RANGE = Map.ofEntries(
            Map.entry("SUM([.E1:.E3])", "#DIV/0!"),
            Map.entry("AVERAGE([.E1:.E3])", "#DIV/0!"),
            Map.entry("MIN([.E1:.E3])", "#DIV/0!"),
            Map.entry("MAX([.E1:.E3])", "#DIV/0!"),
            Map.entry("COUNT([.E1:.E3])", "0"),
            Map.entry("AND([.E1:.E3])", "#DIV/0!"),
            Map.entry("OR([.E1:.E3])", "#DIV/0!"),
            Map.entry("SUMIF([.A1:.A3];\">0\";[.E1:.E3])", "#DIV/0!"),
            Map.entry("AVERAGEIF([.A1:.A3];\">0\";[.E1:.E3])", "#DIV/0!"),
            Map.entry("SUMIF([.E1:.E3];\">1\")", "0"),
            Map.entry("COUNTIF([.E1:.E3];\">1\")", "0"),
            Map.entry("INDEX([.E1:.E3];1)", "#DIV/0!"),
            Map.entry("INDEX([.E1:.E3];2)", "0"),
            Map.entry("MATCH(1;[.E1:.E3];0)", "#N/A"),
            Map.entry("VLOOKUP(1;[.E1:.E3];1;FALSE())", "#N/A"),
            Map.entry("PRODUCT([.E1:.E3])", "#DIV/0!"),
            Map.entry("MEDIAN([.E1:.E3])", "#DIV/0!"),
            Map.entry("LARGE([.E1:.E3];1)", "#DIV/0!"),
            Map.entry("SMALL([.E1:.E3];1)", "#DIV/0!"),
            Map.entry("SUMPRODUCT([.E1:.E3];[.A1:.A3])", "#DIV/0!"),
            Map.entry("RANK(1;[.E1:.E3])", "#DIV/0!"),
            Map.entry("COUNTA([.E1:.E3])", "1"),
            Map.entry("ISERROR([.E1])", "TRUE"));

    static Stream<Arguments> errorInRange() {
        return ERROR_IN_RANGE.entrySet().stream().map(e -> Arguments.of(e.getKey(), e.getValue()));
    }

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("errorInRange")
    void anErrorInsideARangeIsHandledPerFunction(String formula, String expected) {
        assertThat(eval(formula, data())).as(formula).isEqualTo(expected);
    }

    @Test
    void everyRegisteredFunctionHasASpec() {
        assertThat(new TreeSet<>(FunctionRegistry.names()))
                .as("функції реєстру без опису в матриці негативних сценаріїв (або зайві описи)")
                .isEqualTo(new TreeSet<>(SPECS.stream().map(Spec::name).toList()));
    }
}
