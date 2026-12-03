package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import formulaengine.parser.OpenFormulaParser;
import formulaengine.value.NumberValue;
import formulaengine.value.TextValue;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** DEV-24: що саме користувач ввів: порожньо, число, текст, формула чи формула з помилкою розбору. */
class ParsedInputTest {

    private static final OpenFormulaParser PARSER = new OpenFormulaParser();

    /** Лише текст, що починається з «=», — формула; будь-який пробіл чи апостроф перед «=» робить його простим текстом. */
    @ParameterizedTest(name = "[{0}] — {1}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            ``          | BLANK
            ` `         | TEXT
            `  `        | TEXT
            ` =1`       | TEXT
            `\t=1`      | TEXT
            `'=1`       | TEXT
            `=1`        | FORMULA
            `=1+`       | INVALID
            `==1`       | FORMULA
            `=`         | INVALID
            `5`         | NUMBER
            ` 5`        | NUMBER
            `5 `        | NUMBER
            `1e3`       | NUMBER
            `abc`       | TEXT
            `TRUE`      | TEXT
            `5 apples`  | TEXT
            """)
    void classifiesTheTypedText(String input, String kind) {
        String actual = switch (ParsedInput.classify(input, PARSER)) {
            case ParsedInput.Blank blank -> "BLANK";
            case ParsedInput.Constant constant -> switch (constant.value()) {
                case NumberValue n -> "NUMBER";
                case TextValue t -> "TEXT";
                default -> "OTHER";
            };
            case ParsedInput.Formula formula -> "FORMULA";
            case ParsedInput.Invalid invalid -> "INVALID";
        };
        assertThat(actual).as("[" + input + "]").isEqualTo(kind);
    }

    @org.junit.jupiter.api.Test
    void textWithAnythingBeforeTheEqualsSignKeepsEveryCharacter() {
        ParsedInput.Constant constant = (ParsedInput.Constant) ParsedInput.classify("  =1+1", PARSER);
        assertThat(constant.value()).isEqualTo(new TextValue("  =1+1"));
    }

    @org.junit.jupiter.api.Test
    void nullInputIsRefused() {
        assertThatThrownBy(() -> ParsedInput.classify(null, PARSER)).isInstanceOf(NullPointerException.class);
    }
}
