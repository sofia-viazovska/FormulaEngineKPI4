package formulaengine.persist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** U/G/P-тести мінімального JSON: розбір, запис, помилки з позиціями. */
class JsonTest {

    private static SnapshotFormatException failure(String text) {
        return (SnapshotFormatException) catchThrowable(text);
    }

    private static Throwable catchThrowable(String text) {
        try {
            Json.parse(text);
        } catch (SnapshotFormatException e) {
            return e;
        }
        throw new AssertionError("no failure for: " + text);
    }

    @Test
    void parsesEveryKindOfValue() {
        assertThat(Json.parse(" {\"a\": [1, -2, true, false, null, \"x\"], \"b\": {}} ")).isEqualTo(
                Map.of("a", java.util.Arrays.asList(1L, -2L, true, false, null, "x"), "b", Map.of()));
        assertThat(Json.parse("[]")).isEqualTo(List.of());
        assertThat(Json.parse("0")).isEqualTo(0L);
        assertThat(Json.parse("-0")).isEqualTo(0L);
        assertThat(Json.parse("9223372036854775807")).isEqualTo(Long.MAX_VALUE);
        assertThat(Json.parse("-9223372036854775808")).isEqualTo(Long.MIN_VALUE);
    }

    @Test
    void parsesStringEscapes() {
        assertThat(Json.parse("\"\\n\\t\\r\\b\\f\\/\\\"\\\\\"")).isEqualTo("\n\t\r\b\f/\"\\");
        assertThat(Json.parse("\"\\u0041\\u00e9\\u20AC\"")).isEqualTo("A\u00e9\u20ac");
        assertThat(Json.parse("\"\\ud83d\\ude00\"")).isEqualTo("\ud83d\ude00");
        assertThat(Json.parse("\"\\uD800\"")).isEqualTo("\ud800");
    }

    @Test
    void writesKeysInLexicographicOrderWithoutSpaces() {
        assertThat(Json.write(Map.of("b", 1L, "a", List.of("x", true), "c", Map.of("z", 1, "y", 2))))
                .isEqualTo("{\"a\":[\"x\",true],\"b\":1,\"c\":{\"y\":2,\"z\":1}}");
        assertThat(Json.write(java.util.Arrays.asList(null, 1L))).isEqualTo("[null,1]");
    }

    @Test
    void escapesQuotesBackslashesControlCharactersAndLoneSurrogates() {
        assertThat(Json.write("a\"b\\c\n\r\t\u0001\u001f")).isEqualTo("\"a\\\"b\\\\c\\n\\r\\t\\u0001\\u001f\"");
        assertThat(Json.write("\ud800")).isEqualTo("\"\\ud800\"");
        assertThat(Json.write("x\udc00")).isEqualTo("\"x\\udc00\"");
        assertThat(Json.write("\ud83d\ude00\u00e9")).isEqualTo("\"😀é\"");
        assertThat(Json.write("")).isEqualTo("\"\"");
    }

    @Test
    void refusesValuesThatAreNotJson() {
        assertThatThrownBy(() -> Json.write(1.5)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest(name = "{0} -> offset {1}")
    @CsvSource(delimiter = '|', quoteCharacter = '\'', textBlock = """
            ''                          | 0
            '   '                       | 3
            '{'                         | 1
            '{"a"'                      | 4
            '{"a":'                     | 5
            '{"a":1'                    | 6
            '{"a":1,'                   | 7
            '{"a" 1}'                   | 5
            '{a:1}'                     | 1
            '{"a":1 2}'                 | 7
            '{"a":1 ]'                  | 7
            '{"a":1,"a":2}'             | 7
            '{"a":null,"a":2}'          | 10
            '[1,'                       | 3
            '[1 2]'                     | 3
            '[1'                        | 2
            '[,1]'                      | 1
            '"abc'                      | 4
            '"a\\q"'                    | 3
            '"\\u12"'                   | 3
            '"\\u12g4"'                 | 5
            '"\\'                       | 2
            'tru'                       | 0
            'nul'                       | 0
            'fals'                      | 0
            '01'                        | 2
            '-'                         | 1
            '-x'                        | 1
            '1.5'                       | 1
            '1e3'                       | 1
            '99999999999999999999'      | 0
            '1 2'                       | 2
            '@'                         | 0
            """)
    void malformedTextIsReportedAtTheOffendingPosition(String text, int offset) {
        SnapshotFormatException e = failure(text.replace("\\\\", "\\"));
        assertThat(e.kind()).isEqualTo(SnapshotFormatException.Kind.MALFORMED_JSON);
        assertThat(e.offset()).isEqualTo(offset);
    }

    @Test
    void numbersAreToldFromOtherCharactersAtTheEdgesOfTheDigitRange() {
        assertThat(Json.parse("[0,9,-9]")).isEqualTo(List.of(0L, 9L, -9L));
        assertThat(failure("[/]").offset()).isEqualTo(1);
        assertThat(failure("[:]").offset()).isEqualTo(1);
        assertThat(failure("[/]").getMessage()).contains("unexpected character");
        assertThat(failure("[:]").getMessage()).contains("unexpected character");
    }

    @ParameterizedTest
    @CsvSource({"1.5", "1e5", "1E5", "0.5", "-2.0"})
    void fractionsAndExponentsAreRefusedWithTheirOwnMessage(String text) {
        assertThat(failure(text).getMessage()).contains("only integers");
    }

    @Test
    void aUnicodeEscapeWithExactlyFourDigitsLeftIsStillRead() {
        assertThat(failure("\"\\u1234").getMessage()).contains("unterminated string");
        assertThat(failure("\"\\u123").getMessage()).contains("four hex digits");
    }

    @Test
    void whitespaceIsAllowedAroundEveryTokenButNotInsideThem() {
        assertThat(Json.parse(" [ 1 , 2 ] ")).isEqualTo(List.of(1L, 2L));
        assertThat(Json.parse("\t{\r\n\"a\"\n:\t[\r]\n,\n\"b\" : { } }\n")).isEqualTo(Map.of("a", List.of(), "b", Map.of()));
        assertThat(failure("[1 ,\u00a02]").kind()).isEqualTo(SnapshotFormatException.Kind.MALFORMED_JSON);
    }

    @Test
    void parsedContainersAreIndependentMutableCollections() {
        @SuppressWarnings("unchecked")
        List<Object> list = (List<Object>) Json.parse("[]");
        list.add(1L);
        assertThat(list).hasSize(1);
        @SuppressWarnings("unchecked")
        Map<String, Object> map = (Map<String, Object>) Json.parse("{}");
        map.put("a", 1L);
        assertThat(map).hasSize(1);
    }

    @Test
    void aSurrogatePairAtTheEndOfTheTextIsKeptAndALoneHighSurrogateIsEscaped() {
        assertThat(Json.write("a\ud83d\ude00")).isEqualTo("\"a\ud83d\ude00\"");
        assertThat(Json.write("a\ud83d")).isEqualTo("\"a\\ud83d\"");
        assertThat(Json.write("\ud83dx")).isEqualTo("\"\\ud83dx\"");
        assertThat(Json.write("\ude00\ud83d")).isEqualTo("\"\\ude00\\ud83d\"");
    }

    @Test
    void nestedObjectsAreLimitedLikeNestedArrays() {
        String ok = "{\"a\":".repeat(63) + "1" + "}".repeat(63);
        Json.parse(ok);
        String tooDeep = "{\"a\":".repeat(65) + "1" + "}".repeat(65);
        assertThat(failure(tooDeep).getMessage()).contains("too deep");
    }

    @Test
    void aSpaceIsWrittenAsIs() {
        assertThat(Json.write(" a b ")).isEqualTo("\" a b \"");
        assertThat(Json.write("\u001f\u0020")).isEqualTo("\"\\u001f \"");
    }

    @Test
    void anErrorAtTheVeryStartStillReportsItsOffset() {
        assertThat(failure("@").getMessage()).contains("at offset 0");
    }

    @Test
    void aRawControlCharacterInAStringIsRefused() {
        SnapshotFormatException e = failure("\"a\nb\"");
        assertThat(e.offset()).isEqualTo(2);
    }

    @Test
    void nestingDeeperThanTheLimitIsRefusedInsteadOfOverflowingTheStack() {
        String ok = "[".repeat(64) + "]".repeat(64);
        Json.parse(ok);
        String tooDeep = "[".repeat(65) + "]".repeat(65);
        assertThat(failure(tooDeep).getMessage()).contains("too deep");
        String huge = "[".repeat(100_000);
        assertThat(failure(huge).kind()).isEqualTo(SnapshotFormatException.Kind.MALFORMED_JSON);
    }

    @Property(tries = 1000)
    void anyStringSurvivesAWriteAndParse(@ForAll String text) {
        assertThat(Json.parse(Json.write(text))).isEqualTo(text);
    }

    @Property(tries = 500)
    void anyNumberSurvivesAWriteAndParse(@ForAll long number) {
        assertThat(Json.parse(Json.write(number))).isEqualTo(number);
    }

    @Property(tries = 500)
    void nestedStructuresSurviveAWriteAndParse(@ForAll List<List<String>> lists, @ForAll Map<String, Boolean> flags) {
        Object value = Map.of("lists", lists, "flags", flags);
        assertThat(Json.parse(Json.write(value))).isEqualTo(value);
    }

    /** Символ одразу після цифр (зокрема «:» поруч із «9» в ASCII) не є частиною числа: відмова не про розмір числа. */
    @Test
    void aCharacterRightAfterTheDigitsIsNotPartOfTheNumber() {
        for (String text : new String[] {"[1:]", "[19:]", "[1/]", "[1@]"}) {
            assertThat(failure(text).getMessage()).as(text).doesNotContain("64 bits");
        }
        assertThat(Json.parse("[12]")).isEqualTo(List.of(12L));
    }
}
