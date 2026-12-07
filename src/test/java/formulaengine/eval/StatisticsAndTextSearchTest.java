package formulaengine.eval;

import static formulaengine.eval.EvalTestSupport.eval;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * PRODUCT, MEDIAN, LARGE, SMALL, ROUNDUP, ROUNDDOWN, FIND, SUBSTITUTE, TRIM, EXACT: вираз і очікуваний результат в одному
 * рядку. Діапазони (A1:A5 = 5, 1, 4, "x", 2) задано в першому аргументі {@code eval}, а не в спільній фікстурі.
 */
class StatisticsAndTextSearchTest {

    private static MapBook numbers() {
        return MapBook.cells("A1", 5, "A2", 1, "A3", 4, "A4", "x", "A5", 2);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            PRODUCT([.A1:.A5])         | 40
            PRODUCT(2;3;4)             | 24
            PRODUCT([.A1:.A2];10)      | 50
            PRODUCT([.G1:.G2])         | 0
            PRODUCT("3";2)             | 6
            PRODUCT(1E200;1E200)       | #NUM!
            PRODUCT("abc")             | #VALUE!
            MEDIAN([.A1:.A5])          | 3
            MEDIAN(1;2;3;4)            | 2.5
            MEDIAN(7)                  | 7
            MEDIAN(3;1;2)              | 2
            MEDIAN([.G1:.G2])          | #NUM!
            MEDIAN(1/0;1)              | #DIV/0!
            """)
    // DEV-51: PRODUCT, MEDIAN, LARGE, SMALL без чисел чи з нецілим K
    void productAndMedian(String formula, String expected) {
        assertThat(eval(formula, numbers())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            LARGE([.A1:.A5];1)         | 5
            LARGE([.A1:.A5];2)         | 4
            LARGE([.A1:.A5];4)         | 1
            LARGE([.A1:.A5];5)         | #NUM!
            LARGE([.A1:.A5];0)         | #NUM!
            LARGE([.A1:.A5];-1)        | #NUM!
            LARGE([.A1:.A5];1.9)       | 4
            SMALL([.A1:.A5];1)         | 1
            SMALL([.A1:.A5];2)         | 2
            SMALL([.A1:.A5];4)         | 5
            SMALL([.A1:.A5];5)         | #NUM!
            SMALL([.A1:.A5];2.9)       | 2
            SMALL([.A1:.A5];"x")       | #VALUE!
            SMALL(5;1)                 | #VALUE!
            LARGE(;1)                  | #VALUE!
            SMALL(;1)                  | #VALUE!
            LARGE("x";1)               | #VALUE!
            LARGE(TRUE();1)            | #VALUE!
            LARGE(1/0;1)               | #DIV/0!
            LARGE([.A1:.A5])           | #VALUE!
            LARGE([.A1:.A5];1;1)       | #VALUE!
            SMALL([.A1:.A5])           | #VALUE!
            SMALL([.A1:.A5];1;1)       | #VALUE!
            LARGE([.G1:.G2];1)         | #NUM!
            """)
    // DEV-54: LARGE, SMALL з K поза діапазоном
    void largestAndSmallest(String formula, String expected) {
        assertThat(eval(formula, numbers())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            ROUNDUP(2.1;0)             | 3
            ROUNDUP(-2.1;0)            | -3
            ROUNDUP(2)                 | 2
            ROUNDUP(1.234;2)           | 1.24
            ROUNDUP(1201;-2)           | 1300
            ROUNDDOWN(2.9;0)           | 2
            ROUNDDOWN(-2.9;0)          | -2
            ROUNDDOWN(1.239;2)         | 1.23
            ROUNDDOWN(1299;-2)         | 1200
            ROUNDDOWN("x";1)           | #VALUE!
            ROUNDUP(1;"x")             | #VALUE!
            """)
    void roundingAwayFromAndTowardsZero(String formula, String expected) {
        assertThat(eval(formula)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            FIND("l";"hello")          | 3
            FIND("l";"hello";4)        | 4
            FIND("L";"hello")          | #VALUE!
            FIND("lo";"hello")         | 4
            FIND("z";"hello")          | #VALUE!
            FIND("";"abc")             | 1
            FIND("";"abc";2)           | 2
            FIND("a";"😀a")            | 2
            FIND("a";"😀a";2)          | 2
            FIND("a";"😀a";3)          | #VALUE!
            FIND("b";"😀ab";3)         | 3
            FIND("a";"😀aa";3)         | 3
            FIND("c";"abc";3)          | 3
            FIND("";"abc";3)           | 3
            FIND("";"abc";4)           | #VALUE!
            FIND("a";"abc";99)         | #VALUE!
            FIND("a";"abc";4)          | #VALUE!
            FIND("a";"abc";0)          | #VALUE!
            FIND(2;12345)              | 2
            FIND(7;"ab7")              | 3
            FIND("a")                  | #VALUE!
            FIND(1/0;"a")              | #DIV/0!
            """)
    // DEV-52: FIND, SUBSTITUTE, TRIM, EXACT на межах
    void find(String formula, String expected) {
        assertThat(eval(formula)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            SUBSTITUTE("a-b-c";"-";"+")     | "a+b+c"
            SUBSTITUTE("a-b-c";"-";"+";1)   | "a+b-c"
            SUBSTITUTE("a-b-c";"-";"+";2)   | "a-b+c"
            SUBSTITUTE("a-b-c";"-";"+";3)   | "a-b-c"
            SUBSTITUTE("aaa";"aa";"b")      | "ba"
            SUBSTITUTE("aaaa";"aa";"b";2)   | "aab"
            SUBSTITUTE("a-b-c-d";"-";"+";2) | "a-b+c-d"
            SUBSTITUTE("a-b-c-d";"-";"+";9) | "a-b-c-d"
            SUBSTITUTE("abc";"";"x")        | "abc"
            SUBSTITUTE("abc";"B";"x")       | "abc"
            SUBSTITUTE("a-b";"-";"")        | "ab"
            SUBSTITUTE("😀a😀";"😀";"x")    | "xax"
            SUBSTITUTE(1212;1;"x")          | "x2x2"
            SUBSTITUTE("abc";"b";"x";0)     | #VALUE!
            SUBSTITUTE("abc";"b";"x";"z")   | #VALUE!
            SUBSTITUTE("abc";"b")           | #VALUE!
            SUBSTITUTE("abc";1/0;"x")       | #DIV/0!
            """)
    void substitute(String formula, String expected) {
        assertThat(eval(formula)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            TRIM("  a   b  ")            | "a b"
            TRIM("a b")                  | "a b"
            TRIM("   ")                  | ""
            TRIM("")                     | ""
            TRIM(12)                     | "12"
            TRIM(1/0)                    | #DIV/0!
            EXACT("a";"a")               | TRUE
            EXACT("a";"A")               | FALSE
            EXACT(1;"1")                 | TRUE
            EXACT("1";1)                 | TRUE
            EXACT("1.5";1.5)             | TRUE
            EXACT("a";2)                 | FALSE
            EXACT("";"")                 | TRUE
            EXACT("a ";"a")              | FALSE
            EXACT(1/0;"a")               | #DIV/0!
            EXACT("a";1/0)               | #DIV/0!
            EXACT("a")                   | #VALUE!
            """)
    void trimAndExact(String formula, String expected) {
        assertThat(eval(formula)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            LARGE([.A1:.A3];1)         | #DIV/0!
            SMALL([.A1:.A3];1)         | #DIV/0!
            LARGE([.A2:.A3];1)         | 7
            MEDIAN([.A1:.A3])          | #DIV/0!
            PRODUCT([.A1:.A3])         | #DIV/0!
            """)
    void anErrorInsideTheRangeIsReturnedBeforeTheRankIsChecked(String formula, String expected) {
        assertThat(eval(formula, MapBook.cells("A1", formulaengine.value.ErrorValue.DIV0, "A2", 7, "A3", 3))).isEqualTo(expected);
    }

    @Test
    void roundupOfASumWithBinaryNoiseGivesTheDecimalResult() {
        // 0.1+0.2 зберігається як 0.30000000000000004; округлення йде за десятковим записом з 15 цифр (DEV-18), як у LibreOffice
        assertThat(eval("ROUNDUP(0.1+0.2;2)")).isEqualTo("0.3");
    }

    @Test
    void rounddownOfAProductWithBinaryNoiseGivesTheDecimalResult() {
        // 2.3*3 зберігається як 6.8999999999999995; LibreOffice дає 6.9
        assertThat(eval("ROUNDDOWN(2.3*3;1)")).isEqualTo("6.9");
    }
}
