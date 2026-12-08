// DEV-09: Кількість аргументів
// DEV-11: Порожній аргумент у числових функціях
// DEV-40: Текстові аргументи агрегатів
package formulaengine.eval;

import static formulaengine.eval.EvalTestSupport.eval;
import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.eval.functions.FunctionRegistry;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** U/G-тести функцій: агрегати, математика, логіка, текст, дата, реєстр. Очікування випливають із правил 6.x специфікації. */
class FunctionsTest {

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
                "G7", "z")
                .put("Data", "A1", 100);
    }

    // DEV-09: кількість аргументів (SUM(), MAX() дають #VALUE!)
    // DEV-11: порожній аргумент SUM(1;;2) рахується як 0
    // DEV-40: текстові аргументи агрегатів (SUM("4";1) = 5, SUM("x") = #VALUE!)
    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            SUM(1;2;3)                  | 6
            SUM([.A1:.A6])              | 6
            SUM([.A1:.A3];10)           | 16
            SUM("4";1)                  | 5
            SUM("x")                    | #VALUE!
            SUM(TRUE();1)                 | 2
            SUM([.E1];1)                | #DIV/0!
            SUM([.A1:.A3];[.E1])        | #DIV/0!
            SUM([.E1];"x")              | #DIV/0!
            SUM("x";[.E1])              | #VALUE!
            SUM(1;;2)                   | 3
            SUM()                       | #VALUE!
            SUM(1E308;1E308)            | #NUM!
            SUM(sum(1;2);3)             | 6
            AVERAGE([.A1:.A3])          | 2
            AVERAGE([.B1:.B3])          | #DIV/0!
            AVERAGE(1;"3")              | 2
            AVERAGE(1;;2)               | 1
            AVERAGE()                   | #VALUE!
            MIN([.A1:.A3])              | 1
            MAX([.A1:.A3])              | 3
            MIN([.B1:.B3])              | 0
            MAX([.B1:.B3])              | 0
            MAX(-5;-2)                  | -2
            MIN(1;"x")                  | #VALUE!
            MAX([.C1:.C3];25)           | 30
            MIN(5;;7)                   | 0
            MAX()                       | #VALUE!
            COUNT([.A1:.A6])            | 3
            COUNT(1;"x";TRUE())           | 2
            COUNT([.E1];1)              | 1
            COUNT("4")                  | 1
            COUNT([.B1:.B3])            | 0
            COUNT()                     | #VALUE!
            """)
    void aggregates(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            SUMIF([.B1:.B3];"apple";[.C1:.C3])        | 40
            SUMIF([.B1:.B3];"APPLE";[.C1:.C3])        | 40
            SUMIF([.B1:.B3];"banana";[.C1:.C3])       | 20
            SUMIF([.B1:.B3];"app";[.C1:.C3])          | 0
            SUMIF([.B1:.B3];"a*";[.C1:.C3])           | 0
            SUMIF([.B1:.B3];"<>apple";[.C1:.C3])      | 20
            SUMIF([.C1:.C3];">15")                    | 50
            SUMIF([.C1:.C3];"<=20")                   | 30
            SUMIF([.C1:.C3];"<>20")                   | 40
            SUMIF([.C1:.C3];"=20")                    | 20
            SUMIF([.C1:.C3];20)                       | 20
            SUMIF([.C1:.C3];"20")                     | 20
            SUMIF([.C1:.C3];">=10")                   | 60
            SUMIF([.C1:.C3];"<10")                    | 0
            SUMIF([.C1:.C3];"<=10")                   | 10
            SUMIF([.C1:.C3];"<30")                    | 30
            SUMIF([.C1:.C3];">=30")                   | 30
            SUMIF([.B1:.B3];"<>5";[.C1:.C3])          | 60
            SUMIF([.A1:.A3];"<>apple";[.C1:.C3])      | 60
            SUMIF([.A1:.A3];"=apple";[.C1:.C3])       | 0
            SUMIF([.B1:.B3];"=5";[.C1:.C3])           | 0
            SUMIF([.A1:.B2];">1";[.C1:.D2])           | 20
            SUMIF(1/0;1)                              | #DIV/0!
            SUMIF([.A1:.A3];1;1/0)                    | #DIV/0!
            SUMIF([.A1:.C1];">0";[.XFC1:.XFD1])       | #REF!
            SUMIF([.A1:.C1];">0";[.XFB1:.XFD1])       | 0
            SUMIF([.A1:.A3];">0";[.XFD1048574:.XFD1048576]) | 0
            SUMIF([.A1:.A3];">1")                     | 5
            SUMIF([.A1:.A3];">1";[.C1:.C3])           | 50
            SUMIF([.A1:.A3];">1";[.C1:.C1])           | 50
            SUMIF([.A1:.A3];">0";[.E1:.E3])           | #DIV/0!
            SUMIF([.E1:.E2];1)                        | 0
            SUMIF([.A1:.A3];;[.C1:.C3])               | 0
            SUMIF([.A1:.A3];[.E1])                    | #DIV/0!
            SUMIF([.A1:.A3])                          | #VALUE!
            SUMIF([.A1:.A3];1;[.C1:.C3];1)            | #VALUE!
            SUMIF(1;1)                                | #VALUE!
            SUMIF([.A1:.A3];1;5)                      | #VALUE!
            SUMIF([.A1:.A3];">0";[.XFD1048575:.XFD1048576]) | #REF!
            """)
    // DEV-17: Критерій SUMIF
    // DEV-18: ROUND, ROUNDUP, ROUNDDOWN
    void sumIf(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            ABS(-3)               | 3
            ABS(3)                | 3
            ABS(TRUE())             | 1
            ABS("x")              | #VALUE!
            ABS([.A6])            | 0
            ABS([.E1])            | #DIV/0!
            ABS()                 | #VALUE!
            ABS(1;2)              | #VALUE!
            ROUND(2.5)            | 3
            ROUND(-2.5)           | -3
            ROUND(0.5)            | 1
            ROUND(-0.4)           | 0
            ROUND(2.675;2)        | 2.68
            ROUND(1234.5678;-2)   | 1200
            ROUND(1.5;0.9)        | 2
            ROUND(1.2345;2.9)     | 1.23
            ROUND(5;-1)           | 10
            ROUND(1;-0.5)         | 1
            ROUND(1234.5;-1.5)    | 1230
            ROUND(2.675;-0.5)     | 3
            ROUND(123456789012344.5;0)   | 123456789012345
            ROUND(123456789012345.5;0)   | 123456789012346
            ROUND(-123456789012344.5;0)  | -123456789012345
            ROUND(123456789012343.5;0)   | 123456789012344
            ROUNDUP(2.675;-0.5)   | 3
            ROUNDDOWN(2675;-0.5)  | 2675
            ROUNDDOWN(2.999;1.9)  | 2.9
            ROUND(1;500)          | 1
            ROUND(1;-500)         | 0
            ROUND(1;"x")          | #VALUE!
            ROUND("x";1)          | #VALUE!
            ROUND()               | #VALUE!
            ROUND(1;2;3)          | #VALUE!
            MOD(7;3)              | 1
            MOD(-7;3)             | 2
            MOD(7;-3)             | -2
            MOD(-7;-3)            | -1
            MOD(6;3)              | 0
            MOD(-6;3)             | 0
            MOD(5.5;2)            | 1.5
            MOD(5;0)              | #DIV/0!
            MOD(1;2;3)            | #VALUE!
            MOD("x";1)            | #VALUE!
            MOD(1;"x")            | #VALUE!
            MOD([.E1];0)          | #DIV/0!
            MOD(1;[.E1])          | #DIV/0!
            """)
    // DEV-10: Невідома функція
    // DEV-12: AND/OR над посиланнями
    void math(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            IF(TRUE();1;2)          | 1
            IF(TRUE();5)            | 5
            IF(FALSE();5)           | FALSE
            IF(FALSE();1;2)         | 2
            IF(FALSE();1)           | FALSE
            IF(TRUE())              | TRUE
            IF(TRUE();;2)           | 0
            IF(FALSE();1;)          | 0
            IF(1;"y";"n")         | "y"
            IF("TRUE";1;2)        | 1
            IF([.A6];1;2)         | 2
            IF("x";1;2)           | #VALUE!
            IF([.E1];1;2)         | #DIV/0!
            IF(TRUE();1;1/0)        | 1
            IF(FALSE();1/0;2)       | 2
            IF(TRUE();1/0;2)        | #DIV/0!
            IF()                  | #VALUE!
            IF(1;2;3;4)           | #VALUE!
            AND(TRUE();TRUE())        | TRUE
            AND(TRUE();FALSE())       | FALSE
            AND(1;0)              | FALSE
            AND("TRUE";TRUE())      | TRUE
            AND("x")              | #VALUE!
            AND([.A1:.A3])        | TRUE
            AND([.A1:.A5])        | TRUE
            AND([.B1:.B3])        | #VALUE!
            AND([.A6:.A7])        | #VALUE!
            AND([.E1];TRUE())       | #DIV/0!
            AND(1;;1)             | FALSE
            AND()                 | #VALUE!
            OR(FALSE();FALSE())       | FALSE
            OR(FALSE();TRUE())        | TRUE
            OR(0;0)               | FALSE
            OR([.A1:.A3])         | TRUE
            OR([.B1:.B3];TRUE())    | TRUE
            OR("x";TRUE())          | #VALUE!
            OR(0;;0)              | FALSE
            OR()                  | #VALUE!
            ISERROR(1/0)          | TRUE
            ISERROR([.E1])        | TRUE
            ISERROR(1)            | FALSE
            ISERROR("x"+1)        | TRUE
            ISERROR(NOSUCH(1))    | TRUE
            ISERROR([#REF!])      | TRUE
            ISERROR([.A6])        | FALSE
            ISERROR(VLOOKUP(99;[.A1:.C3];1;FALSE())) | TRUE
            ISERROR()             | #VALUE!
            ISBLANK([.A6])        | TRUE
            ISBLANK([.Z99])       | TRUE
            ISBLANK([.A1])        | FALSE
            ISBLANK([.B5])        | FALSE
            ISBLANK("")           | FALSE
            ISBLANK([.E1])        | FALSE
            ISBLANK([.A1:.A3])    | FALSE
            ISBLANK()             | #VALUE!
            TRUE()                | TRUE
            FALSE()               | FALSE
            true()                | TRUE
            TRUE()+1              | 2
            TRUE(1)               | #VALUE!
            FALSE(1)              | #VALUE!
            """)
    // DEV-41: Логічне значення як текст і текст як логічне
    void logic(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            LEFT("abc";2)        | "ab"
            LEFT("abc")          | "a"
            LEFT("abc";0)        | ""
            LEFT("abc";10)       | "abc"
            LEFT("abc";-1)       | #VALUE!
            LEFT("abc";1.9)      | "a"
            LEFT("abc";"2")      | "ab"
            LEFT("abc";"x")      | #VALUE!
            LEFT(12345;2)        | "12"
            LEFT(TRUE();2)         | "TR"
            LEFT([.A6];3)        | ""
            LEFT([.E1])          | #DIV/0!
            LEFT()               | #VALUE!
            LEFT("a";1;2)        | #VALUE!
            LEN("abc")           | 3
            LEN("")              | 0
            LEN(12345)           | 5
            LEN(1/4)             | 4
            LEN(10000000)        | 8
            LEN(TRUE())            | 4
            LEN([.A6])           | 0
            LEN([.E1])           | #DIV/0!
            LEN()                | #VALUE!
            LEN(1;2)             | #VALUE!
            """)
    void text(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    // DEV-20: DATE
    @Test
    void dateAddsDaysToTheMonthEvenWhenTheIntermediateYearLiesFarOutsideTheCalendar() {
        // мільярд років з лишком — рівно 2 500 000 повних циклів григоріанського календаря по 146097 діб
        assertThat(eval("DATE(1000000001;1;-365242499999)")).isEqualTo(eval("DATE(1;1;1)")).isEqualTo("-693593");
        assertThat(eval("DATE(-1000000000;1;365242500000+1)")).isEqualTo("#NUM!");
        assertThat(eval("DATE(1000000001;1;-365242500000)")).as("за день до першого року").isEqualTo("#NUM!");
        assertThat(eval("DATE(9999;12;31)")).isEqualTo("2958465");
        assertThat(eval("DATE(10000;1;-1)")).isEqualTo("2958464");
        assertThat(eval("DATE(9223372036854775807;1;1)")).isEqualTo("#NUM!");
    }

    // DEV-20: DATE
    @Test
    void dateTruncatesFractionsAndAcceptsMonthsAndDaysBeyondTheInt16RangeOfCalc() {
        // LibreOffice читає місяць і день як 16-бітне ціле: 32768 дає помилку, а майже 2 округлює до 2; ми відкидаємо дріб і не обмежуємо
        assertThat(eval("DATE(2000;1;1.9999999999999998)")).isEqualTo(eval("DATE(2000;1;1)")).isEqualTo("36526");
        assertThat(eval("DATE(2000;0.9999999999999999;1)")).isEqualTo(eval("DATE(2000;0;1)")).isEqualTo("36495");
        assertThat(eval("DATE(2000;1;32767)")).isEqualTo("69292");
        assertThat(eval("DATE(2000;1;32768)")).isEqualTo("69293");
    }

    // DEV-20: DATE
    // DEV-43: DATE з роком понад 9999
    @Test
    void textFunctionsCountCodePointsNotChars() {
        assertThat(eval("LEN(\"😀😀x\")")).isEqualTo("3");
        assertThat(eval("LEFT(\"😀😀x\";2)")).isEqualTo("\"😀😀\"");
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            DATE(1899;12;30)       | 0
            DATE(1899;12;31)       | 1
            DATE(1900;1;1)         | 2
            DATE(2000;1;1)         | 36526
            DATE(2026;10;16)       | 46311
            DATE(2024;2;29)        | 45351
            DATE(2023;2;29)        | 44986
            DATE(2023;13;1)        | 45292
            DATE(2023;0;1)         | 44896
            DATE(2023;1;0)         | 44926
            DATE(2023;1;-1)        | 44925
            DATE(2023;14;35)       | 45357
            DATE(2000;-11;1)       | 36161
            DATE(2000.9;1.9;1.9)   | 36526
            DATE("2000";"1";"1")   | 36526
            DATE(9999;12;31)       | 2958465
            DATE(1;1;1)            | -693593
            DATE(9999;12;32)       | #NUM!
            DATE(0;1;1)            | #NUM!
            DATE(-1;1;1)           | #NUM!
            DATE(10000;1;1)        | #NUM!
            DATE(1E13;1;1)         | #NUM!
            DATE(2000;1;1E13)      | #NUM!
            DATE(2000;1;1E12)      | #NUM!
            DATE(1E12;1;1)         | #NUM!
            DATE("x";1;1)          | #VALUE!
            DATE(1;2)              | #VALUE!
            DATE([.E1];1;1)        | #DIV/0!
            DATE(2000;1;1)-DATE(1999;12;31) | 1
            """)
    void date(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            FOO(1)                       | #NAME?
            NOSUCH()                     | #NAME?
            sum(1;2)                     | 3
            SUM(MAX(1;2);MIN(3;4))       | 5
            IF(AND(1<2;2<3);"y";"n")     | "y"
            LEN(LEFT("hello";3))+1       | 4
            SUM(FOO(1);1)                | #NAME?
            """)
    void unknownAndNestedCalls(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @Test
    void registryHoldsExactlyTheSupportedFunctions() {
        List<String> names = List.of("SUM", "AVERAGE", "MIN", "MAX", "COUNT", "SUMIF", "ABS", "ROUND", "MOD", "IF", "AND",
                "OR", "ISERROR", "ISBLANK", "LEFT", "LEN", "VLOOKUP", "DATE", "TRUE", "FALSE", "COUNTIF", "AVERAGEIF", "INDEX",
                "MATCH", "RIGHT", "MID", "UPPER", "LOWER", "PRODUCT", "MEDIAN", "LARGE", "SMALL", "ROUNDUP", "ROUNDDOWN", "FIND",
                "SUBSTITUTE", "TRIM", "EXACT", "SUMPRODUCT", "RANK", "COUNTA", "REPT", "INT", "SQRT");
        assertThat(FunctionRegistry.size()).isEqualTo(names.size());
        names.forEach(name -> assertThat(FunctionRegistry.find(name)).as(name).isPresent());
        assertThat(FunctionRegistry.find("sum")).isEmpty();
        assertThat(FunctionRegistry.find("NOSUCH")).isEmpty();
    }

    @Test
    void numericCriteriaReadAFalseCellAsZeroAndATrueCellAsOne() {
        // DEV-37: логічна клітинка у числовому критерії — це 1/0
        MapBook book = new MapBook().put("A1", false).put("A2", true).put("A3", 0).put("A4", 1)
                .put("C1", 1).put("C2", 2).put("C3", 4).put("C4", 8);
        assertThat(eval("COUNTIF([.A1:.A4];0)", book)).as("FALSE і 0").isEqualTo("2");
        assertThat(eval("COUNTIF([.A1:.A4];1)", book)).as("TRUE і 1").isEqualTo("2");
        assertThat(eval("SUMIF([.A1:.A4];\"<1\";[.C1:.C4])", book)).as("FALSE і 0: 1 + 4").isEqualTo("5");
        assertThat(eval("SUMIF([.A1:.A4];\"<>0\";[.C1:.C4])", book)).as("TRUE і 1: 2 + 8").isEqualTo("10");
    }

    @Test
    void logicalCellsInTheSumRangeAreSkippedByBothConditionalAggregates() {
        // DEV-57: діапазон сум пропускає TRUE/FALSE, хоча в критерії логічна клітинка — це 1/0 (DEV-37)
        MapBook book = new MapBook().put("A1", 1).put("A2", 1).put("A3", 1).put("A4", 1)
                .put("C1", 10).put("C2", true).put("C3", false).put("C4", 20);
        assertThat(eval("SUMIF([.A1:.A4];1;[.C1:.C4])", book)).as("10 + 20, TRUE і FALSE пропущено").isEqualTo("30");
        assertThat(eval("AVERAGEIF([.A1:.A4];1;[.C1:.C4])", book)).as("(10 + 20) / 2: логічні не в знаменнику").isEqualTo("15");
        MapBook onlyLogical = new MapBook().put("A1", 1).put("C1", true);
        assertThat(eval("SUMIF([.A1];1;[.C1])", onlyLogical)).as("немає чисел для суми").isEqualTo("0");
        assertThat(eval("AVERAGEIF([.A1];1;[.C1])", onlyLogical)).as("немає чисел для середнього").isEqualTo("#DIV/0!");
    }

    @Test
    void trimRemovesOnlyTheSpaceCharacterAndKeepsTabsNewlinesAndOtherWhitespace() {
        // DEV-52: як у LibreOffice, TRIM знає лише U+0020
        MapBook book = new MapBook().put("A1", "\ta\t").put("A2", "\na\n").put("A3", "\u00A0a\u00A0")
                .put("A4", "\u2003a\u2003").put("A5", " \t a \t ");
        assertThat(eval("LEN(TRIM([.A1]))", book)).as("табуляція").isEqualTo("3");
        assertThat(eval("LEN(TRIM([.A2]))", book)).as("новий рядок").isEqualTo("3");
        assertThat(eval("LEN(TRIM([.A3]))", book)).as("нерозривний пробіл").isEqualTo("3");
        assertThat(eval("LEN(TRIM([.A4]))", book)).as("U+2003").isEqualTo("3");
        assertThat(eval("LEN(TRIM([.A5]))", book)).as("звичайні пробіли навколо зникають, табуляції лишаються").isEqualTo("5");
    }

    @Test
    void sumIfCriterionKindsAgainstNumbersAndZero() {
        MapBook book = new MapBook().put("A1", 0).put("A2", 5).put("A3", 1).put("A4", true)
                .put("C1", 7).put("C2", 8).put("C3", 9).put("C4", 11);
        assertThat(eval("SUMIF([.A1:.A4];;[.C1:.C4])", book)).as("порожній критерій = 0").isEqualTo("7");
        assertThat(eval("SUMIF([.A1:.A4];FALSE();[.C1:.C4])", book)).as("FALSE = 0").isEqualTo("7");
        assertThat(eval("SUMIF([.A1:.A4];TRUE();[.C1:.C4])", book)).as("TRUE = 1, логічна клітинка TRUE рахується як 1 (DEV-37)").isEqualTo("20");
    }

    // DEV-39: кілька помилок у аргументах
    @Test
    void anErrorInAnyArgumentOfTheConditionalAggregatesAndTheLogicalFunctionsIsPassedOnAndTheFirstOneInTheRangeWins() {
        MapBook book = new MapBook().put("A1", 1).put("A2", 2).put("C1", formulaengine.value.ErrorValue.DIV0)
                .put("C2", formulaengine.value.ErrorValue.NA);
        assertThat(eval("SUMIF(1/0;1)", book)).as("діапазон-умова є помилкою").isEqualTo("#DIV/0!");
        assertThat(eval("COUNTIF(1/0;1)", book)).isEqualTo("#DIV/0!");
        assertThat(eval("AVERAGEIF(1/0;1)", book)).isEqualTo("#DIV/0!");
        assertThat(eval("SUMIF([.A1:.A2];\">1\";1/0)", book)).as("область сум є помилкою").isEqualTo("#DIV/0!");
        assertThat(eval("AVERAGEIF([.A1:.A2];\">1\";1/0)", book)).isEqualTo("#DIV/0!");
        assertThat(eval("SUMIF(5;1)", book)).as("скаляр без помилки — не діапазон").isEqualTo("#VALUE!");
        assertThat(eval("AND([.C1:.C2])", book)).as("перша помилка діапазону").isEqualTo("#DIV/0!");
        assertThat(eval("OR([.C1:.C2])", book)).isEqualTo("#DIV/0!");
    }

    // DEV-61: INDEX з нулем замість рядка чи стовпця
    @Test
    void indexWithAZeroRowOrColumnIsAnErrorBecauseThereAreNoArrays() {
        assertThat(eval("INDEX([.A1:.B3];2;0)")).isEqualTo("#VALUE!");
        assertThat(eval("INDEX([.A1:.B3];0;2)")).isEqualTo("#VALUE!");
        assertThat(eval("INDEX([.A1:.B3];0;0)")).isEqualTo("#VALUE!");
    }

    // DEV-62: DATE з роком 0..99 береться буквально
    @Test
    void dateTakesTwoDigitYearsLiterally() {
        assertThat(eval("DATE(0;1;1)")).isEqualTo("#NUM!");
        assertThat(eval("DATE(99;1;1)")).isEqualTo("-657799");
        assertThat(eval("DATE(100;1;1)")).isEqualTo("-657434");
    }

    // DEV-63: ROUNDUP, результат якого не вміщується в double, як у LibreOffice дає 0 (звірено з LO 26.8)
    @Test
    void roundUpToAPowerOfTenBeyondTheDoubleRangeIsZero() {
        assertThat(eval("ROUNDUP(5;-308)")).isEqualTo("1E308");
        assertThat(eval("ROUNDUP(5;-309)")).isEqualTo("0");
        assertThat(eval("ROUNDUP(0;-309)")).as("нуль лишається нулем").isEqualTo("0");
    }

    // DEV-64: порівняння тексту за кодами UTF-16 без урахування регістру
    @Test
    void textComparisonOutsideAsciiFollowsCodeUnitsNotCollation() {
        assertThat(eval("\"é\"<\"f\"")).isEqualTo("FALSE");
        assertThat(eval("\"é\">\"f\"")).isEqualTo("TRUE");
        assertThat(eval("\"a\"<\"B\"")).as("у ASCII регістр не важить").isEqualTo("TRUE");
    }

    // DEV-65: INT над десятковим записом з 15 значущих цифр
    @Test
    void intFloorsTheFifteenDigitDecimalNotTheRawDouble() {
        assertThat(eval("INT(4.35*100)")).as("4.35*100 у double — 434.99999999999994").isEqualTo("435");
        assertThat(eval("INT(0.29*100)")).isEqualTo("29");
        assertThat(eval("INT(8.2-0.2)")).isEqualTo("8");
        assertThat(eval("INT(2.9999999999999996)")).isEqualTo("3");
        assertThat(eval("INT(-2.9999999999999996)")).isEqualTo("-3");
        assertThat(eval("INT(0.99999999999999989)")).isEqualTo("1");
        assertThat(eval("INT(-0.5)")).as("справжня дробова частина лишається").isEqualTo("-1");
        assertThat(eval("INT(2.9)")).isEqualTo("2");
        assertThat(eval("INT(3000000000000.7)")).as("понад 2^41 підлога точна").isEqualTo("3000000000000");
        assertThat(eval("INT(1E15+0.9999)")).as("понад 2^41 п'ятнадцяти цифр не лишають дробу, підлога точна").isEqualTo("1000000000000001");
        assertThat(eval("INT(4.35*100)")).as("узгоджено з ROUNDDOWN").isEqualTo(eval("ROUNDDOWN(4.35*100;0)")).isEqualTo("435");
    }

    // DEV-66: додавання, віднімання й множення без «очищення»
    @Test
    void arithmeticKeepsTheResidueOfNearlyEqualOperands() {
        assertThat(eval("0.3-0.1-0.2")).isEqualTo("-2.7755575615628914E-17");
        assertThat(eval("0.1+0.2-0.3")).isEqualTo("5.551115123125783E-17");
        assertThat(eval("0.3-0.1-0.2=0")).as("порівняння теж точне (DEV-47)").isEqualTo("FALSE");
        assertThat(eval("0.5-0.25-0.25")).as("що точно в двійковому, то нуль").isEqualTo("0");
    }

    // DEV-67: DATE до початку григоріанського календаря
    @Test
    void dateBeforeTheGregorianReformIsAValueNotAnError() {
        assertThat(eval("DATE(1582;10;15)")).isEqualTo("-115858");
        assertThat(eval("DATE(1582;10;14)")).isEqualTo("-115859");
        assertThat(eval("DATE(1581;12;31)")).isEqualTo("-116146");
        assertThat(eval("DATE(1500;1;1)")).isEqualTo("-146095");
        assertThat(eval("DATE(1000;1;1)")).isEqualTo("-328716");
    }

    // DEV-68: субнормальні числа
    @Test
    void subnormalNumbersAreOrdinaryValues() {
        assertThat(eval("2^-1074")).isEqualTo("4.9E-324");
        assertThat(eval("1E-320")).isEqualTo("1E-320");
        assertThat(eval("2^-1075")).as("далі за найменше число — нуль").isEqualTo("0");
        assertThat(eval("1E-300*1E-300")).isEqualTo("0");
    }

    // DEV-69: критерій з оператором без операнда і з текстом TRUE
    @Test
    void aCriterionWithABareOperatorOrTheTextTrueMatchesNothing() {
        assertThat(eval("COUNTIF([.B1:.B5];\">\")", data())).isEqualTo("0");
        assertThat(eval("COUNTIF([.B1:.B5];\">=\")", data())).isEqualTo("0");
        assertThat(eval("COUNTIF([.B1:.B5];\"<\")", data())).isEqualTo("0");
        assertThat(eval("SUMIF([.B1:.B5];\">\";[.C1:.C5])", data())).isEqualTo("0");
        assertThat(eval("COUNTIF([.A1:.A3];\"TRUE\")", data())).as("текст TRUE не є числом 1").isEqualTo("0");
        assertThat(eval("COUNTIF([.A1:.A3];1)", data())).isEqualTo("1");
    }

    // DEV-70: кількість знаків за межами 16-бітного діапазону
    @Test
    void roundingWithAnAbsurdNumberOfDigitsIsClampedNotRefused() {
        assertThat(eval("ROUND(2.5;1E10)")).isEqualTo("2.5");
        assertThat(eval("ROUND(2.5;1E300)")).isEqualTo("2.5");
        assertThat(eval("ROUND(2.5;-1E10)")).isEqualTo("0");
        assertThat(eval("ROUND(2.5;-1E300)")).isEqualTo("0");
        assertThat(eval("ROUNDUP(2.5;1E10)")).isEqualTo("2.5");
        assertThat(eval("ROUNDDOWN(2.5;1E300)")).isEqualTo("2.5");
        assertThat(eval("ROUNDDOWN(2.5;-1E300)")).isEqualTo("0");
        assertThat(eval("ROUND(1234.5678;-1E300)")).isEqualTo("0");
        assertThat(eval("ROUNDUP(2.5;-1E10)")).as("10^1E10 не вміщується в число: нуль, як у LO (DEV-63)").isEqualTo("0");
    }

    // DEV-18: округлення з великою кількістю знаків — алгоритм LibreOffice (rtl_math_round): число без дробових розрядів
    // понад запитані лишається як є, інакше зашумлене значення спершу зводиться до 15 значущих цифр (значення звірені з LO 26.8)
    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            ROUND(0.1+0.2;15)=0.3                          | TRUE
            ROUND(0.1+0.2;14)=0.3                          | TRUE
            ROUND(0.1+0.2;16)=0.3000000000000001           | TRUE
            ROUND(0.1+0.2;20)=0.1+0.2                      | TRUE
            ROUNDDOWN(0.1+0.2;15)=0.3                      | TRUE
            ROUNDUP(0.1+0.2;15)=0.300000000000001          | TRUE
            ROUND(4.35*100;15)=4.35*100                    | TRUE
            ROUND(1/3;15)=0.333333333333333                | TRUE
            ROUND(1/3;16)=0.3333333333333333               | TRUE
            ROUND(2/3;15)=0.666666666666667                | TRUE
            ROUNDDOWN(2/3;15)=0.666666666666666            | TRUE
            ROUND(123456789012345.6;2)=123456789012345.6   | TRUE
            ROUND(1234567890123456;2)=1234567890123456     | TRUE
            ROUND(1234567890123456;-1)=1234567890123460    | TRUE
            ROUND(1234567.891;12)=1234567.891              | TRUE
            ROUNDUP(4/3;11)=1.33333333333                  | TRUE
            ROUNDUP(-0.47+0.53;2)=0.06                     | TRUE
            """)
    void roundingFollowsTheLibreOfficeAlgorithmForManyDigits(String formula, String expected) {
        assertThat(eval(formula)).isEqualTo(expected);
    }

    // критерій, що читається як від'ємний нуль, збігається з нулем (у клітинках від'ємного нуля немає)
    @Test
    void aCriterionThatReadsAsNegativeZeroMatchesZero() {
        MapBook zero = MapBook.cells("A1", 0, "B1", 5);
        assertThat(eval("COUNTIF([.A1:.A1];\"-0\")", zero)).isEqualTo("1");
        assertThat(eval("COUNTIF([.A1:.A1];\"=-0\")", zero)).isEqualTo("1");
        assertThat(eval("COUNTIF([.A1:.A1];\"<=-0\")", zero)).isEqualTo("1");
        assertThat(eval("COUNTIF([.A1:.A1];\">=-0\")", zero)).isEqualTo("1");
        assertThat(eval("COUNTIF([.A1:.A1];\"-1E-400\")", zero)).isEqualTo("1");
        assertThat(eval("COUNTIF([.A1:.A1];\">-0\")", zero)).isEqualTo("0");
        assertThat(eval("COUNTIF([.A1:.A1];\"<-0\")", zero)).isEqualTo("0");
        assertThat(eval("COUNTIF([.A1:.A1];\"<>-0\")", zero)).isEqualTo("0");
        assertThat(eval("SUMIF([.A1:.A1];\"-0\";[.B1:.B1])", zero)).isEqualTo("5");
        assertThat(eval("AVERAGEIF([.A1:.A1];\"-0\";[.B1:.B1])", zero)).isEqualTo("5");
    }

    // дробовий номер входження в SUBSTITUTE відкидається до меншого цілого
    @Test
    void substituteTruncatesAFractionalInstanceNumber() {
        assertThat(eval("SUBSTITUTE(\"aaa\";\"a\";\"b\";1.5)")).isEqualTo("\"baa\"");
        assertThat(eval("SUBSTITUTE(\"aaa\";\"a\";\"b\";2.9)")).isEqualTo("\"aba\"");
        assertThat(eval("SUBSTITUTE(\"aaa\";\"a\";\"b\";0.9)")).isEqualTo("#VALUE!");
    }

    // INT понад 2^41: підлога точна і для від'ємних нецілих
    @Test
    void intOfALargeNegativeFractionRoundsDown() {
        assertThat(eval("INT(-3000000000000.5)")).isEqualTo("-3000000000001");
        assertThat(eval("INT(-4503599627370495.5)")).isEqualTo("-4503599627370496");
        assertThat(eval("INT(3000000000000.5)")).isEqualTo("3000000000000");
    }

    // DEV-66: SUM складає послідовно, без компенсації
    @Test
    void sumAddsInOrderWithoutCompensation() {
        assertThat(eval("SUM(0.1;0.1;0.1;0.1;0.1;0.1;0.1;0.1;0.1;0.1)-1")).isEqualTo("-1.1102230246251565E-16");
    }

    // DEV-65: INT понад 2^41 не зашумлюється, тож 1234567890123.999 лишається нижче наступного цілого (як у LO 26.8)
    @Test
    void intOfALargeNumberCloseToTheNextIntegerIsNotRoundedUp() {
        assertThat(eval("INT(1234567890123.999)")).isEqualTo("1234567890123");
        assertThat(eval("INT(1234567890123.99)")).isEqualTo("1234567890123");
    }

    // DEV-71: унарний плюс перетворює операнд на число
    @Test
    void unaryPlusConvertsItsOperandToANumber() {
        assertThat(eval("+\"5\"")).isEqualTo("5");
        assertThat(eval("+\"abc\"")).isEqualTo("#VALUE!");
    }

    // DEV-72: степінь, що менший за найменше число, дає 0
    @Test
    void aPowerThatUnderflowsIsZero() {
        assertThat(eval("0.5^1E15")).isEqualTo("0");
        assertThat(eval("2^-1E15")).isEqualTo("0");
    }

    // R7-F1..F3: значення звірені з LibreOffice 26.8 (rtl_math_round, ScMod, ScInt)
    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            ROUND(1234567890123456;-1)=1234567890123460        | TRUE
            ROUND(1234567890123456.5;0)=1234567890123457       | TRUE
            ROUNDUP(-0.47+0.53;2)=0.06                         | TRUE
            ROUNDUP(8.06-8;2)=0.06                             | TRUE
            INT(1E15+0.5)=1E15                                 | TRUE
            INT(4.35*100)=435                                  | TRUE
            INT(-0.5)=-1                                       | TRUE
            MOD(9007199254740992;1E15)=7199254740992           | TRUE
            MOD(-9007199254740992;1E15)=992800745259008        | TRUE
            MOD(0.3;0.1)=0                                     | TRUE
            """)
    void roundingIntegerPartAndModuloAgreeWithLibreOffice(String formula, String expected) {
        assertThat(eval(formula)).isEqualTo(expected);
    }

    // R7-F4: SUMPRODUCT додає в порядку позицій, як SUM (раніше порядок залежав від хеш-таблиці)
    @Test
    void sumproductAddsInTheSameOrderAsSum() {
        MapBook book = MapBook.cells("A1", 1e16, "B1", 1, "A2", -1e16, "B2", 1, "A3", 1, "B3", 1, "A4", 1, "B4", 1,
                "C1", 1, "C2", 1, "C3", 1, "C4", 1, "D1", 1, "D2", 1, "D3", 1, "D4", 1);
        assertThat(eval("SUMPRODUCT([.A1:.B4];[.C1:.D4])", book)).isEqualTo(eval("SUM([.A1:.B4])", book)).isEqualTo("5");
    }

    // DEV-76: функції без аргументів, скаляр замість діапазону, текст «TRUE» як число
    @Test
    void argumentlessCountsScalarRangesAndTheWordTrueAreErrorsUnlikeLibreOffice() {
        assertThat(eval("COUNT()")).isEqualTo("#VALUE!");
        assertThat(eval("COUNTA()")).isEqualTo("#VALUE!");
        assertThat(eval("LARGE(5;1)")).isEqualTo("#VALUE!");
        assertThat(eval("SMALL(5;1)")).isEqualTo("#VALUE!");
        assertThat(eval("INT(\"TRUE\")")).isEqualTo("#VALUE!");
        assertThat(eval("ABS(\"TRUE\")")).isEqualTo("#VALUE!");
    }

    // DEV-46, DEV-64 (R8-F3, R8-F4): регістронезалежне порівняння узгоджене з LOWER і впорядковує за кодовими точками
    @Test
    void caseInsensitiveComparisonUsesTheSameFoldingAsLowerAndOrdersByCodePoints() {
        assertThat(eval("\"İ\"=\"i\"")).as("LOWER(\"İ\") — два символи, не i").isEqualTo("FALSE");
        assertThat(eval("LOWER(\"İ\")=\"i\"")).isEqualTo("FALSE");
        assertThat(eval("\"É\"=\"é\"")).isEqualTo("TRUE");
        assertThat(eval("\"abc\"=\"ABC\"")).isEqualTo("TRUE");
        assertThat(eval("\"😀\"<\"\uFFFD\"")).as("U+1F600 > U+FFFD за кодовими точками (DEV-64)").isEqualTo("FALSE");
        assertThat(eval("\"😀\"<\"😁\"")).isEqualTo("TRUE");
        assertThat(eval("\"ab\"<\"abc\"")).isEqualTo("TRUE");
        assertThat(eval("\"abc\"<\"ab\"")).isEqualTo("FALSE");
        assertThat(eval("\"\"<\"a\"")).isEqualTo("TRUE");
    }

    // DEV-77: число як текст: пороги наукового запису відрізняються від LibreOffice
    @Test
    void numbersAsTextSwitchToScientificNotationAtTheDev07Thresholds() {
        assertThat(eval("LEN(1.5E-8)")).isEqualTo("6");
        assertThat(eval("LEN(1E-7)")).isEqualTo("9");
        assertThat(eval("1E20&\"\"")).isEqualTo("\"100000000000000000000\"");
        assertThat(eval("1E21&\"\"")).isEqualTo("\"1E21\"");
        assertThat(eval("123456789012345678&\"\"")).isEqualTo("\"123456789012345680\"");
    }

    // DEV-78: критерій-число не збігається з текстом-числом, а "<>" рахує його
    @Test
    void aNumericCriterionDoesNotMatchANumberLikeTextCellButNotEqualCountsIt() {
        MapBook book = MapBook.cells("A1", 10, "A2", "10");
        assertThat(eval("COUNTIF([.A1:.A2];10)", book)).isEqualTo("1");
        assertThat(eval("COUNTIF([.A1:.A2];\"10\")", book)).isEqualTo("1");
        assertThat(eval("COUNTIF([.A1:.A2];\"=10\")", book)).isEqualTo("1");
        assertThat(eval("COUNTIF([.A1:.A2];\"<>10\")", book)).isEqualTo("1");
    }
    // DEV-51: дробові індекси й лічильники округлюються як у LibreOffice (approxFloor; LARGE — approxCeil)
    @Test
    void fractionalIndexesAndCountsFollowTheLibreOfficeApproximateFloor() {
        MapBook book = MapBook.cells("A1", 10, "A2", 20, "A3", 30);
        assertThat(eval("LEFT(\"abc\";1.9999999999999998)", book)).isEqualTo("\"ab\"");
        assertThat(eval("RIGHT(\"abc\";2.9999999999999996)", book)).isEqualTo("\"abc\"");
        assertThat(eval("LEFT(\"abc\";0.9999999999999999)", book)).isEqualTo("\"a\"");
        assertThat(eval("MID(\"abcd\";2;1.9999999999999998)", book)).isEqualTo("\"bc\"");
        assertThat(eval("REPT(\"a\";2.9999999999999996)", book)).isEqualTo("\"aaa\"");
        assertThat(eval("SUBSTITUTE(\"bbb\";\"b\";\"x\";1.9999999999999998)", book)).isEqualTo("\"bxb\"");
        assertThat(eval("INDEX([.A1:.A3];1.9999999999999998)", book)).isEqualTo("20");
        assertThat(eval("INDEX([.A1:.A3];0.9999999999999999)", book)).isEqualTo("10");
        assertThat(eval("SMALL([.A1:.A3];1.9999999999999998)", book)).isEqualTo("20");
        assertThat(eval("SMALL([.A1:.A3];2.5)", book)).isEqualTo("20");
        assertThat(eval("LARGE([.A1:.A3];1.5)", book)).isEqualTo("20");
        assertThat(eval("LARGE([.A1:.A3];0.5)", book)).isEqualTo("30");
        assertThat(eval("LARGE([.A1:.A3];2.5)", book)).isEqualTo("10");
        assertThat(eval("LARGE([.A1:.A3];3.5)", book)).isEqualTo("#NUM!");
        assertThat(eval("FIND(\"b\";\"abcb\";2.9999999999999996)", book)).isEqualTo("2"); // FIND відкидає дробову частину без поправки на шум
    }

    // DEV-61: нуль як «увесь рядок (стовпець)» з однієї клітинки дає її значення, як у LibreOffice
    @Test
    void indexWithZeroOverASingleCellRowOrColumnReturnsThatCell() {
        MapBook book = MapBook.cells("A1", 10, "A2", 20, "B1", 30);
        assertThat(eval("INDEX([.A1:.A1];0)", book)).isEqualTo("10");
        assertThat(eval("INDEX([.A1:.A1];0;0)", book)).isEqualTo("10");
        assertThat(eval("INDEX([.A1:.A1];1E-308)", book)).isEqualTo("10");
        assertThat(eval("INDEX([.A1:.A2];1;0)", book)).isEqualTo("10");
        assertThat(eval("INDEX([.A1:.B1];0;1)", book)).isEqualTo("10");
        assertThat(eval("INDEX([.A1:.A2];0;1)", book)).isEqualTo("#VALUE!");
        assertThat(eval("INDEX([.A1:.B1];1;0)", book)).isEqualTo("#VALUE!");
        assertThat(eval("INDEX([.A1:.A2];0)", book)).isEqualTo("#VALUE!");
    }

    // DEV-61: нуль як «увесь рядок (стовпець)» діє лише на нуль: інші індекси поза діапазоном однієї клітинки — #REF!
    @Test
    void indexOutsideASingleCellRangeIsARefErrorAndOnlyZeroMeansTheWholeRowOrColumn() {
        MapBook book = MapBook.cells("A1", 7);
        assertThat(eval("INDEX([.A1:.A1];2;1)", book)).isEqualTo("#REF!");
        assertThat(eval("INDEX([.A1:.A1];1;2)", book)).isEqualTo("#REF!");
        assertThat(eval("INDEX([.A1:.A1];2;0)", book)).isEqualTo("#REF!");
        assertThat(eval("INDEX([.A1:.A1];0;2)", book)).isEqualTo("#REF!");
        assertThat(eval("INDEX([.A1:.A1];2)", book)).isEqualTo("#REF!");
        assertThat(eval("INDEX([.A1:.A1];1;1)", book)).isEqualTo("7");
    }

    @Test
    void matchWalksAHorizontalRangeToItsLastColumn() {
        MapBook book = MapBook.cells("A1", 1, "B1", 2);
        assertThat(eval("MATCH(2;[.A1:.B1];0)", book)).isEqualTo("2");
        assertThat(eval("MATCH(1;[.A1:.B1];0)", book)).isEqualTo("1");
        assertThat(eval("MATCH(2;[.A1:.B1];1)", book)).isEqualTo("2");
        assertThat(eval("MATCH(3;[.A1:.B1];0)", book)).isEqualTo("#N/A");
        assertThat(eval("MATCH(2;[.A1:.D1];0)", book)).isEqualTo("2"); // діапазон ширший за використану область
    }

    @Test
    void countifWithAnOmittedRangeIsAValueErrorNotACrash() {
        assertThat(eval("COUNTIF(;1)")).isEqualTo("#VALUE!");
        assertThat(eval("SUMIF(;1)")).isEqualTo("#VALUE!");
    }

    // DEV-47: пошук і критерії теж порівнюють числа точно (LibreOffice — наближено)
    @Test
    void numbersInLookupsAndCriteriaAreComparedExactlyNotApproximately() {
        MapBook book = MapBook.cells("A1", 0.1 + 0.2, "A2", 5, "B1", 1, "B2", 2);
        assertThat(eval("MATCH(0.3;[.A1:.A2];0)", book)).isEqualTo("#N/A");
        assertThat(eval("VLOOKUP(0.3;[.A1:.B2];2;FALSE())", book)).isEqualTo("#N/A");
        assertThat(eval("COUNTIF([.A1:.A2];0.3)", book)).isEqualTo("0");
        assertThat(eval("COUNTIF([.A1:.A2];\"<=0.3\")", book)).isEqualTo("0");
        assertThat(eval("SUMIF([.A1:.A2];0.3;[.B1:.B2])", book)).isEqualTo("0");
        assertThat(eval("COUNTIF([.A1:.A2];0.30000000000000004)", book)).isEqualTo("1");
    }

    // DEV-59: початок FIND рахується в кодових точках, а не в одиницях UTF-16
    @Test
    void findStartBeyondTheCodePointCountIsAnErrorEvenWhenTheUtf16LengthIsLarger() {
        assertThat(eval("FIND(\"x\";\"😀😀\";3)")).isEqualTo("#VALUE!");
        assertThat(eval("FIND(\"x\";\"😀😀\";4)")).isEqualTo("#VALUE!");
        assertThat(eval("FIND(\"😀\";\"😀😀\";2)")).isEqualTo("2");
        assertThat(eval("FIND(\"x\";\"😀😀\";2)")).isEqualTo("#VALUE!");
        assertThat(eval("FIND(\"\";\"😀\";2)")).as("порожній зразок за кінцем тексту").isEqualTo("#VALUE!");
        assertThat(eval("FIND(\"\";\"😀\";1)")).isEqualTo("1");
    }
}
