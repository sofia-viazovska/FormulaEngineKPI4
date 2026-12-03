package formulaengine.parser;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Розбір повідомляє не лише, що формула неправильна, а й де: позиція (з нуля, від початку введеного тексту разом із «=»)
 * вказує на символ, на якому розбір зупинився, а повідомлення називає, що знайдено. Таблиця фіксує обидва для кожної
 * гілки помилок розбору.
 */
class ParserErrorPositionTest {

    private static final OpenFormulaParser PARSER = new OpenFormulaParser();

    @ParameterizedTest(name = "{0} → {1}: {2}")
    @CsvSource(delimiter = '|', textBlock = """
            =              | 1 | empty formula
            =·             | 2 | empty formula
            =1+            | 3 | expected a value, found end of formula
            =(1            | 3 | expected ')', found end of formula
            =((1)          | 5 | expected ')', found end of formula
            =SUM(1;2       | 8 | expected ';' or ')', found end of formula
            =SUM(1·2)      | 7 | expected ';' or ')', found number
            =SUM           | 1 | 'SUM' is not a function call: names without parentheses are not supported
            =TRUE          | 1 | 'TRUE' is not a function call: names without parentheses are not supported
            =1·2           | 3 | unexpected number
            =·1·2          | 4 | unexpected number
            =1+2·3         | 5 | unexpected number
            =SUM(1;2)·3    | 10 | unexpected number
            =[.A1]·[.B1]   | 7 | unexpected reference
            =)             | 1 | expected a value, found ')'
            =SUM(          | 5 | expected a value, found end of formula
            =-             | 2 | expected a value, found end of formula
            =--            | 3 | expected a value, found end of formula
            =+             | 2 | expected a value, found end of formula
            =1+*2          | 3 | expected a value, found '*'
            =-)            | 2 | expected a value, found ')'
            =--)           | 3 | expected a value, found ')'
            =(-)           | 3 | expected a value, found ')'
            =SUM(;         | 6 | expected a value, found end of formula
            =IF(1;         | 6 | expected a value, found end of formula
            =SUM(1;2;      | 9 | expected a value, found end of formula
            =%             | 1 | expected a value, found '%'
            =1%%+          | 5 | expected a value, found end of formula
            =SUM((1;2)     | 7 | expected ')', found ';'
            """)
    void aSyntaxErrorPointsAtTheSymbolWhereParsingStopped(String formula, int position, String message) {
        ParseResult result = PARSER.parse(formula.replace('·', ' '));
        assertThat(result).isInstanceOf(ParseResult.Failure.class);
        ParseError error = ((ParseResult.Failure) result).error();
        assertThat(error.kind()).isEqualTo(ParseError.Kind.SYNTAX);
        assertThat(error.position()).isEqualTo(position);
        assertThat(error.message()).isEqualTo(message);
    }

    /** Межі вкладеності й кількості аргументів: остання допустима формула розбирається, наступна дає помилку з позицією. */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            nested parentheses 64       | 64 | 0 | 0
            nested parentheses 65       | 65 | 0 | 65
            chained prefix signs 64     | 0  | 64 | 0
            chained prefix signs 65     | 0  | 65 | 65
            """)
    void nestingIsLimitedAtSixtyFourLevels(String name, int parentheses, int signs, int errorPosition) {
        String formula = "=" + "-".repeat(signs) + "(".repeat(parentheses) + "1" + ")".repeat(parentheses);
        ParseResult result = PARSER.parse(formula);
        if (errorPosition == 0) {
            assertThat(result).as(name).isInstanceOf(ParseResult.Success.class);
        } else {
            ParseError error = ((ParseResult.Failure) result).error();
            assertThat(error.kind()).isEqualTo(ParseError.Kind.EXPRESSION_TOO_DEEP);
            assertThat(error.position()).isEqualTo(errorPosition);
            assertThat(error.message()).isEqualTo("expression is nested deeper than 64 levels");
        }
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            30 arguments          | =SUM(1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1) | 0
            31 arguments          | =SUM(1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1;1) | 65
            31 empty arguments    | =SUM(;;;;;;;;;;;;;;;;;;;;;;;;;;;;;;) | 35
            """)
    void aFunctionTakesAtMostThirtyArguments(String name, String formula, int errorPosition) {
        ParseResult result = PARSER.parse(formula);
        if (errorPosition == 0) {
            assertThat(result).as(name).isInstanceOf(ParseResult.Success.class);
        } else {
            ParseError error = ((ParseResult.Failure) result).error();
            assertThat(error.kind()).isEqualTo(ParseError.Kind.TOO_MANY_ARGUMENTS);
            assertThat(error.position()).isEqualTo(errorPosition);
            assertThat(error.message()).isEqualTo("more than 30 arguments");
        }
    }

    /** Внутрішній сигнал розбору не збирає стек викликів: він ніколи не виходить назовні, а створюється на кожну помилку. */
    @org.junit.jupiter.api.Test
    void theInternalSyntaxErrorCarriesNoStackTrace() {
        assertThat(new SyntaxError(3, "x").getStackTrace()).isEmpty();
        assertThat(new SyntaxError(3, ParseError.Kind.TOO_MANY_ARGUMENTS, "x").getSuppressed()).isEmpty();
    }
}
