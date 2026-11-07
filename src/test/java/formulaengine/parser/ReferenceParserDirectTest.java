package formulaengine.parser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** Лексер не пропускає до ReferenceParser вміст з непарними лапками, тому ці гілки перевіряємо напряму. */
class ReferenceParserDirectTest {

    @Test
    void unterminatedQuotedSheetNameIsAnError() {
        assertThatThrownBy(() -> ReferenceParser.parse("'abc", 10))
                .isInstanceOf(SyntaxError.class)
                .hasMessage("unterminated sheet name")
                .satisfies(e -> assertThat(((SyntaxError) e).position()).isEqualTo(14));
        assertThatThrownBy(() -> ReferenceParser.parse("'", 0)).hasMessage("unterminated sheet name");
        assertThatThrownBy(() -> ReferenceParser.parse("'a''", 0)).hasMessage("unterminated sheet name");
    }

    @Test
    void positionsAreOffsetByTheBase() {
        assertThatThrownBy(() -> ReferenceParser.parse("A1", 5))
                .satisfies(e -> assertThat(((SyntaxError) e).position()).isEqualTo(7));
    }
}
