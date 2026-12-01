package formulaengine.eval;

import static formulaengine.eval.EvalTestSupport.eval;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** RIGHT, MID, UPPER, LOWER: вираз і очікуваний результат в одному рядку, без фікстури. */
class TextCaseAndSliceTest {

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            RIGHT("hello";2)           | "lo"
            RIGHT("hello")             | "o"
            RIGHT("hello";0)           | ""
            RIGHT("hello";10)          | "hello"
            RIGHT("hello";2.9)         | "lo"
            RIGHT(12345;2)             | "45"
            RIGHT("héllo😀";2)         | "o😀"
            RIGHT("hello";-1)          | #VALUE!
            RIGHT("hello";"x")         | #VALUE!
            RIGHT(1/0;1)               | #DIV/0!
            RIGHT()                    | #VALUE!
            RIGHT("a";1;1)             | #VALUE!
            """)
    void right(String formula, String expected) {
        assertThat(eval(formula)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            MID("hello";2;3)           | "ell"
            MID("hello";1;5)           | "hello"
            MID("hello";4;100)         | "lo"
            MID("hello";6;2)           | ""
            MID("hello";2;0)           | ""
            MID("😀ab";1;2)            | "😀a"
            MID(12345;2;2)             | "23"
            MID("hello";0;1)           | #VALUE!
            MID("hello";2;-1)          | #VALUE!
            MID("hello";"x";1)         | #VALUE!
            MID("hello";2)             | #VALUE!
            MID(1/0;1;1)               | #DIV/0!
            """)
    void mid(String formula, String expected) {
        assertThat(eval(formula)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            UPPER("abc")               | "ABC"
            UPPER("héllo")             | "HÉLLO"
            UPPER("")                  | ""
            UPPER(1.5)                 | "1.5"
            LOWER("ABC")               | "abc"
            LOWER("ÀÉ")                | "àé"
            LOWER("")                  | ""
            UPPER(1/0)                 | #DIV/0!
            LOWER(1/0)                 | #DIV/0!
            UPPER()                    | #VALUE!
            LOWER("a";"b")             | #VALUE!
            """)
    void upperAndLower(String formula, String expected) {
        assertThat(eval(formula)).isEqualTo(expected);
    }
}
