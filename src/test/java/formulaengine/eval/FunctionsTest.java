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
            ROUND(1;-0.5)         | 0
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
    void sumIfCriterionKindsAgainstNumbersAndZero() {
        MapBook book = new MapBook().put("A1", 0).put("A2", 5).put("A3", 1).put("A4", true)
                .put("C1", 7).put("C2", 8).put("C3", 9).put("C4", 11);
        assertThat(eval("SUMIF([.A1:.A4];;[.C1:.C4])", book)).as("порожній критерій = 0").isEqualTo("7");
        assertThat(eval("SUMIF([.A1:.A4];FALSE();[.C1:.C4])", book)).as("FALSE = 0").isEqualTo("7");
        assertThat(eval("SUMIF([.A1:.A4];TRUE();[.C1:.C4])", book)).as("TRUE = 1, логічна клітинка не рахується").isEqualTo("9");
    }
}
