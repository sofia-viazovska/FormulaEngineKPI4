package formulaengine.eval;

import static formulaengine.eval.EvalTestSupport.eval;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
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
            RIGHT("😀ab";2)            | "ab"
            RIGHT("😀ab";3)            | "😀ab"
            RIGHT("a😀";1)             | "😀"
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
            MID("hello";5.5;1)         | "o"
            MID("hello";5.9;9)         | "o"
            MID("hello";1;5.5)         | "hello"
            MID("hello";1;0.9)         | ""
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

    // DEV-60: UPPER, LOWER для ß і İ
    @Test
    void upperAndLowerFollowUnicodeFullCaseMappingForSharpSAndDottedCapitalI() {
        assertThat(eval("UPPER(\"ß\")")).isEqualTo("\"SS\"");
        assertThat(eval("LEN(LOWER(\"İ\"))")).isEqualTo("2");
    }

    @Test
    void upperOfATextThatGrowsPastTheLimitIsAnErrorAndOneThatEndsExactlyAtTheLimitIsAText() {
        assertThat(eval("LEN(UPPER(REPT(\"ß\";16383)))")).as("2 × 16383 = 32766").isEqualTo("32766");
        assertThat(eval("UPPER(REPT(\"ß\";16384))")).as("32768 символів").isEqualTo("#VALUE!");
        assertThat(eval("LEN(UPPER(REPT(\"ß\";16383)&\"a\"))")).as("рівно 32767").isEqualTo("32767");
        assertThat(eval("UPPER(REPT(\"ß\";16383)&\"ab\")")).as("32768").isEqualTo("#VALUE!");
        assertThat(eval("LEN(UPPER(REPT(\"a\";32767)))")).as("без зростання: межа не перевищена").isEqualTo("32767");
    }

    @Test
    void theLimitOnTheResultOfUpperCountsCharactersNotUtf16Units() {
        assertThat(eval("LEN(UPPER(REPT(\"😀\";20000)))")).as("40000 одиниць UTF-16, але 20000 символів").isEqualTo("20000");
        assertThat(eval("LEN(UPPER(REPT(\"ß😀\";10922)&\"a\"))")).as("3 × 10922 + 1 = 32767 символів").isEqualTo("32767");
        assertThat(eval("UPPER(REPT(\"ß😀\";10922)&\"ab\")")).as("32768 символів").isEqualTo("#VALUE!");
    }
}
