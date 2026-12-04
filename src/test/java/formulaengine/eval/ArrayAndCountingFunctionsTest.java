package formulaengine.eval;

import static formulaengine.eval.EvalTestSupport.eval;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import formulaengine.value.ErrorValue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * SUMPRODUCT, RANK, COUNTA, REPT, INT, SQRT: вираз і очікуваний результат в одному рядку. Дані: A1:A4 = 2, 3, "x", 4;
 * B1:B4 = 10, 20, 30, 5; D5 = #DIV/0!; E1 = 7, E3 = "" (порожній текст).
 */
class ArrayAndCountingFunctionsTest {

    private static MapBook data() {
        return MapBook.cells("A1", 2, "A2", 3, "A3", "x", "A4", 4, "B1", 10, "B2", 20, "B3", 30, "B4", 5,
                "D5", ErrorValue.DIV0, "E1", 7, "E3", "");
    }

    // DEV-53: SUMPRODUCT, RANK, COUNTA, REPT на межах
    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            SUMPRODUCT([.A1:.A4];[.B1:.B4])          | 100
            SUMPRODUCT([.A1:.A4])                    | 9
            SUMPRODUCT([.A1:.A2];[.B1:.B2];[.B1:.B2]) | 1400
            SUMPRODUCT([.A:.A];[.B:.B])              | 100
            SUMPRODUCT([.A1:.A4];[.D1:.D4])          | 0
            SUMPRODUCT([.A4:.A5];[.B4:.B5])          | 20
            SUMPRODUCT([.A1:.A4];[.H1:.H4])          | 0
            SUMPRODUCT([.H1:.H4];[.A1:.A4])          | 0
            SUMPRODUCT([.A1:.A2];[.B1:.B3])          | #VALUE!
            SUMPRODUCT([.A1:.A2];[.B1:.C2])          | #VALUE!
            SUMPRODUCT(2;[.A1:.A2])                  | #VALUE!
            SUMPRODUCT([.A1:.A2];2)                  | #VALUE!
            SUMPRODUCT(1/0;[.A1:.A2])                | #DIV/0!
            SUMPRODUCT([.A1:.A4];[.D5:.D8])          | #DIV/0!
            SUMPRODUCT([.D5:.D6];[.A1:.A2])          | #DIV/0!
            SUMPRODUCT()                             | #VALUE!
            """)
    void sumproduct(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            RANK(4;[.A1:.A4])           | 1
            RANK(3;[.A1:.A4])           | 2
            RANK(2;[.A1:.A4])           | 3
            RANK(2;[.A1:.A4];1)         | 1
            RANK(3;[.A1:.A4];1)         | 2
            RANK(4;[.A1:.A4];5)         | 3
            RANK(4;[.A1:.A4];0)         | 1
            RANK(2;[.A1:.A4];-1)        | 1
            RANK(3;[.A1:.A4];-1)        | 2
            RANK(4;[.A1:.A4];-1)        | 3
            RANK(4;[.A1:.A4];-0.5)      | 3
            RANK(4;[.A1:.A4];0.5)       | 3
            RANK(4;[.A1:.A4];2)         | 3
            RANK(4;[.A1:.A4];-2)        | 3
            RANK(4;[.A1:.A4];0.0)       | 1
            RANK(30;[.B1:.B4])          | 1
            RANK(5;[.B1:.B4])           | 4
            RANK(1;[.D5:.D6])           | #DIV/0!
            RANK(99;[.A1:.A4])          | #N/A
            RANK("x";[.A1:.A4])         | #VALUE!
            RANK(1;5)                   | #VALUE!
            RANK(1/0;[.A1:.A4])         | #DIV/0!
            RANK(1;1/0)                 | #DIV/0!
            RANK(2;[.A1:.A4];"x")       | #VALUE!
            RANK(2)                     | #VALUE!
            RANK(2;[.A1:.A4];1;1)       | #VALUE!
            """)
    void rank(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            COUNTA([.A1:.A4])           | 4
            COUNTA([.A1:.A4];[.B1:.B4]) | 8
            COUNTA([.G1:.G3])           | 0
            COUNTA([.E1:.E3])           | 2
            COUNTA([.D5:.D6])           | 1
            COUNTA(1;"x";1/0)           | 3
            COUNTA("")                  | 1
            COUNTA(;1)                  | 1
            COUNTA()                    | #VALUE!
            """)
    void counta(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            REPT("ab";3)                | "ababab"
            REPT("ab";0)                | ""
            REPT("ab";2.9)              | "abab"
            REPT("";1E9)                | ""
            REPT(12;2)                  | "1212"
            REPT("ab";-1)               | #VALUE!
            LEN(REPT("a";32767))        | 32767
            REPT("a";32768)             | #VALUE!
            REPT("ab";16384)            | #VALUE!
            REPT("ab";"x")              | #VALUE!
            REPT(1/0;2)                 | #DIV/0!
            REPT("ab")                  | #VALUE!
            """)
    void rept(String formula, String expected) {
        assertThat(eval(formula)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            INT(2.9)                    | 2
            INT(-1.5)                   | -2
            INT(5)                      | 5
            INT(-0.1)                   | -1
            INT("x")                    | #VALUE!
            INT(1/0)                    | #DIV/0!
            INT()                       | #VALUE!
            SQRT(16)                    | 4
            SQRT(0)                     | 0
            SQRT(2)                     | 1.4142135623730951
            SQRT(-1)                    | #NUM!
            SQRT("x")                   | #VALUE!
            SQRT(1/0)                   | #DIV/0!
            SQRT(1;2)                   | #VALUE!
            """)
    void integerAndSquareRoot(String formula, String expected) {
        assertThat(eval(formula)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            SUMPRODUCT([.A1:.B2];[.C1:.D2])          | 70
            SUMPRODUCT([.A1:.B2];[.C1:.D2];[.C1:.D2]) | 500
            SUMPRODUCT([.E1:.H2];[.A1:.D2])          | 13
            """)
    void sumproductPairsCellsByPositionInTwoDimensions(String formula, String expected) {
        MapBook grid = MapBook.cells("A1", 1, "B1", 2, "A2", 3, "B2", 4, "C1", 5, "D1", 6, "C2", 7, "D2", 8, "E1", 7, "E2", 2);
        grid.put("S", "A1", 0);
        assertThat(eval(formula, grid)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            SUMPRODUCT([.A1:.A3];[.B1:.B3])          | #DIV/0!
            SUMPRODUCT([.B1:.B3];[.A1:.A3])          | #VALUE!
            """)
    void sumproductReturnsTheFirstErrorInArgumentOrder(String formula, String expected) {
        MapBook errors = MapBook.cells("A1", ErrorValue.DIV0, "A2", ErrorValue.NA, "B1", 1, "B2", ErrorValue.VALUE, "B3", 2);
        assertThat(eval(formula, errors)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            RANK(5;[.A1:.A4])           | 1
            RANK(3;[.A1:.A4])           | 3
            RANK(2;[.A1:.A4])           | 4
            RANK(5;[.A1:.A4];1)         | 3
            RANK(3;[.A1:.A4];1)         | 2
            RANK(2;[.A1:.A4];1)         | 1
            """)
    void equalNumbersShareARankAndLeaveAGap(String formula, String expected) {
        MapBook ties = MapBook.cells("A1", 5, "A2", 5, "A3", 3, "A4", 2);
        assertThat(eval(formula, ties)).isEqualTo(expected);
    }

    // DEV-59: Довжина тексту
    @Test
    void reptLimitCountsCharactersNotUtf16Units() {
        // 16384 символи поза BMP (по дві кодові одиниці UTF-16): це менше за межу 32767 символів з DEV-53; LibreOffice дає 16384
        assertThat(eval("LEN(REPT(\"\uD83D\uDE00\";16384))")).isEqualTo("16384");
    }

    @Test
    void reptWithACountFarBeyondTheLengthLimitIsAValueErrorNotAnOutOfMemoryError() {
        // catchThrowable тримає OutOfMemoryError усередині тесту: JUnit зупиняє весь прогін, якщо він вилітає назовні
        assertThat(catchThrowable(() -> eval("REPT(\"ab\";1E10)"))).isNull();
        assertThat(eval("REPT(\"ab\";1E10)")).isEqualTo("#VALUE!");
    }
}
