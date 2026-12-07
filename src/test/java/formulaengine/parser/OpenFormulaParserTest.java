package formulaengine.parser;

import static formulaengine.parser.ParserTestSupport.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import formulaengine.parser.Ast.BinaryOp;
import formulaengine.parser.Ast.UnaryOp;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** U-тести синтаксису: приклади зі специфікації (5.3–5.8, таблиця 1 у 5.5) і межі лімітів (3.7). */
class OpenFormulaParserTest {

    // ---- пріоритет і асоціативність

    @Test
    void prefixMinusBindsTighterThanPower() {
        assertThat(ast("-2^2")).isEqualTo(bin(BinaryOp.POW, neg(num(2)), num(2)));
    }

    @Test
    void powerIsLeftAssociative() {
        assertThat(ast("2^3^2")).isEqualTo(bin(BinaryOp.POW, bin(BinaryOp.POW, num(2), num(3)), num(2)));
    }

    @Test
    void multiplicationBindsTighterThanAddition() {
        assertThat(ast("2+3*4")).isEqualTo(bin(BinaryOp.ADD, num(2), bin(BinaryOp.MUL, num(3), num(4))));
        assertThat(ast("2*3+4")).isEqualTo(bin(BinaryOp.ADD, bin(BinaryOp.MUL, num(2), num(3)), num(4)));
    }

    @Test
    void sameLevelOperatorsAreLeftAssociative() {
        assertThat(ast("1-2-3")).isEqualTo(bin(BinaryOp.SUB, bin(BinaryOp.SUB, num(1), num(2)), num(3)));
        assertThat(ast("8/4/2")).isEqualTo(bin(BinaryOp.DIV, bin(BinaryOp.DIV, num(8), num(4)), num(2)));
        assertThat(ast("1-2+3")).isEqualTo(bin(BinaryOp.ADD, bin(BinaryOp.SUB, num(1), num(2)), num(3)));
        assertThat(ast("2*3/4")).isEqualTo(bin(BinaryOp.DIV, bin(BinaryOp.MUL, num(2), num(3)), num(4)));
        assertThat(ast("1<2=3")).isEqualTo(bin(BinaryOp.EQ, bin(BinaryOp.LT, num(1), num(2)), num(3)));
    }

    @Test
    void concatenationIsBelowAdditionAndAboveComparison() {
        assertThat(ast("1+2&3")).isEqualTo(bin(BinaryOp.CONCAT, bin(BinaryOp.ADD, num(1), num(2)), num(3)));
        assertThat(ast("1&2+3")).isEqualTo(bin(BinaryOp.CONCAT, num(1), bin(BinaryOp.ADD, num(2), num(3))));
        assertThat(ast("1&2=3")).isEqualTo(bin(BinaryOp.EQ, bin(BinaryOp.CONCAT, num(1), num(2)), num(3)));
        assertThat(ast("1=2&3")).isEqualTo(bin(BinaryOp.EQ, num(1), bin(BinaryOp.CONCAT, num(2), num(3))));
    }

    @Test
    void powerIsBelowPrefixAboveMultiplication() {
        assertThat(ast("2*3^2")).isEqualTo(bin(BinaryOp.MUL, num(2), bin(BinaryOp.POW, num(3), num(2))));
        assertThat(ast("2^3*2")).isEqualTo(bin(BinaryOp.MUL, bin(BinaryOp.POW, num(2), num(3)), num(2)));
    }

    @Test
    void percentBindsTighterThanPowerAndLooserThanPrefix() {
        assertThat(ast("2^3%")).isEqualTo(bin(BinaryOp.POW, num(2), pct(num(3))));
        assertThat(ast("-5%")).isEqualTo(pct(neg(num(5))));
        assertThat(ast("5%%")).isEqualTo(pct(pct(num(5))));
        assertThat(ast("2*3%")).isEqualTo(bin(BinaryOp.MUL, num(2), pct(num(3))));
        assertThat(ast("(1+2)%")).isEqualTo(pct(bin(BinaryOp.ADD, num(1), num(2))));
    }

    @Test
    void prefixOperatorsStackAndAreRightAssociative() {
        assertThat(ast("--1")).isEqualTo(neg(neg(num(1))));
        assertThat(ast("+-1")).isEqualTo(new Ast.Unary(UnaryOp.PLUS, neg(num(1))));
        assertThat(ast("1--1")).isEqualTo(bin(BinaryOp.SUB, num(1), neg(num(1))));
        assertThat(ast("2^-1")).isEqualTo(bin(BinaryOp.POW, num(2), neg(num(1))));
    }

    @Test
    void parenthesesOverridePrecedence() {
        assertThat(ast("(2+3)*4")).isEqualTo(bin(BinaryOp.MUL, bin(BinaryOp.ADD, num(2), num(3)), num(4)));
        assertThat(ast("2^(3^2)")).isEqualTo(bin(BinaryOp.POW, num(2), bin(BinaryOp.POW, num(3), num(2))));
        assertThat(ast("((1))")).isEqualTo(num(1));
    }

    @ParameterizedTest
    @CsvSource({"<>,NE", "<=,LE", ">=,GE", "<,LT", ">,GT", "=,EQ", "&,CONCAT"})
    void comparisonAndConcatOperators(String symbol, BinaryOp op) {
        assertThat(ast("1" + symbol + "2")).isEqualTo(bin(op, num(1), num(2)));
    }

    // ---- літерали

    @ParameterizedTest
    @CsvSource({"0,0", "42,42", ".5,0.5", "0.5,0.5", "1E3,1000", "1e3,1000", "1e-3,0.001", "1.5E+2,150", "007,7"})
    void numberLiterals(String text, double expected) {
        assertThat(ast(text)).isEqualTo(num(expected));
    }

    @Test
    void numberLiteralsOutOfRangeOrMalformedAreRejected() {
        assertThat(error("1E999").position()).isZero();
        assertThat(error("1.").position()).isEqualTo(1);
        assertThat(error("1.2.3").position()).isEqualTo(3);
        assertThat(error("1.e3").position()).isEqualTo(1); // точка без цифр після неї не належить числу (5.3)
        assertThat(error("2E").position()).isEqualTo(1); // E без цифр — це ім'я без дужок
    }

    @Test
    void stringLiteralsDoubleTheQuoteToEscapeIt() {
        assertThat(ast("\"abc\"")).isEqualTo(text("abc"));
        assertThat(ast("\"\"")).isEqualTo(text(""));
        assertThat(ast("\"a\"\"b\"")).isEqualTo(text("a\"b"));
        assertThat(ast("\"\"\"\"")).isEqualTo(text("\""));
        assertThat(ast("\"x;y(z)[.A1]\"")).isEqualTo(text("x;y(z)[.A1]"));
        assertThat(ast("\"літери й пробіли  \"")).isEqualTo(text("літери й пробіли  "));
    }

    @Test
    void unterminatedStringPointsAtItsStart() {
        assertThat(error("1&\"abc").position()).isEqualTo(2);
        assertThat(error("\"a\"\"").position()).isZero();
    }

    // ---- початок формули й пробіли

    @Test
    void formulaMayStartWithOneOrTwoEqualsSigns() {
        assertThat(PARSER.parse("=1+2")).isEqualTo(new ParseResult.Success(ast("1+2"), false));
        assertThat(PARSER.parse("==1+2")).isEqualTo(new ParseResult.Success(ast("1+2"), true));
        assertThat(PARSER.parse("1+2")).isEqualTo(new ParseResult.Success(ast("1+2"), false));
        assertThat(PARSER.parse("  =  1 + 2  ")).isEqualTo(new ParseResult.Success(ast("1+2"), false));
    }

    @Test
    void thirdEqualsOrSeparatedEqualsIsASyntaxError() {
        assertThat(error("===1").position()).isEqualTo(2);
        assertThat(error("= =1").position()).isEqualTo(2);
    }

    @Test
    void whitespaceIsAllowedBetweenTokens() {
        assertThat(ast(" \t 1 \n+\r 2 ")).isEqualTo(ast("1+2"));
        assertThat(ast("SUM ( 1 ; 2 )")).isEqualTo(call("SUM", num(1), num(2)));
        assertThat(ast("- 1")).isEqualTo(neg(num(1)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "=", "==", "=  ", "\t"})
    void emptyFormulaIsRejected(String text) {
        assertThat(error(text).message()).isEqualTo("empty formula");
    }

    // ---- функції

    @Test
    void functionNamesAreCaseInsensitive() {
        assertThat(ast("sum(1)")).isEqualTo(call("SUM", num(1)));
        assertThat(ast("SuM(1)")).isEqualTo(call("SUM", num(1)));
        assertThat(ast("my_fn.v2(1)")).isEqualTo(call("MY_FN.V2", num(1)));
    }

    @Test
    void parenthesesAreMandatoryEvenWithoutArguments() {
        assertThat(ast("TRUE()")).isEqualTo(call("TRUE"));
        assertThat(ast("false( )")).isEqualTo(call("FALSE"));
        assertThat(error("TRUE").position()).isZero();
        assertThat(error("1+TRUE").position()).isEqualTo(2);
        assertThat(error("TRUE+1").message()).contains("names without parentheses");
    }

    @Test
    void emptyArgumentsAreKeptInPlace() {
        assertThat(ast("IF(1;;3)")).isEqualTo(call("IF", num(1), empty(), num(3)));
        assertThat(ast("F(;)")).isEqualTo(call("F", empty(), empty()));
        assertThat(ast("F(1;)")).isEqualTo(call("F", num(1), empty()));
        assertThat(ast("F(;1)")).isEqualTo(call("F", empty(), num(1)));
        assertThat(ast("F(;;)")).isEqualTo(call("F", empty(), empty(), empty()));
    }

    @Test
    void commaIsNotAnArgumentSeparator() {
        ParseError e = error("SUM(1,2)");
        assertThat(e.position()).isEqualTo(5);
        assertThat(e.message()).contains("';'");
    }

    @Test
    void functionsNest() {
        assertThat(ast("IF(AND(1;2);SUM(1;ABS(-1));0)")).isEqualTo(
                call("IF", call("AND", num(1), num(2)),
                        call("SUM", num(1), call("ABS", neg(num(1)))), num(0)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SUM(", "SUM(1", "SUM(1;", "SUM(1;2", "SUM)", "(1", "1)", "((1)", "SUM(1)(2)", "1 2", "SUM(1 2)"})
    void unbalancedOrMisplacedTokensAreRejected(String text) {
        assertThat(error(text).kind()).isEqualTo(ParseError.Kind.SYNTAX);
        assertThat(error(text).position()).isBetween(0, text.length() + 1);
    }

    @Test
    void errorPositionsPointAtTheOffendingToken() {
        assertThat(error("1+").position()).isEqualTo(2);
        assertThat(error("=1+").position()).isEqualTo(3);
        assertThat(error("1+*2").position()).isEqualTo(2);
        assertThat(error("(1+2").position()).isEqualTo(4);
        assertThat(error("1 2").position()).isEqualTo(2);
        assertThat(error("SUM(1;2))").position()).isEqualTo(8);
        assertThat(error("1 # 2").position()).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1!2", "1~2", "{1}", "1,2", "@", "#N/A", "\\", "A1", "'text'"})
    void unsupportedSyntaxIsRejectedWithATypedError(String text) {
        assertThat(error(text).kind()).isEqualTo(ParseError.Kind.SYNTAX);
        assertThat(error(text).message()).isNotBlank();
    }

    // ---- ліміти (3.7)

    @Test
    void formulaOfExactlyTheMaximumLengthIsAccepted() {
        String formula = "=" + "1+".repeat(511) + "1"; // 1 + 1022 + 1 = 1024
        assertThat(formula).hasSize(FormulaLimits.MAX_FORMULA_LENGTH);
        assertThat(PARSER.parse(formula)).isInstanceOf(ParseResult.Success.class);
    }

    @Test
    void formulaOneCharacterOverTheLimitIsRejected() {
        String formula = "=" + "1+".repeat(511) + "11";
        assertThat(formula).hasSize(FormulaLimits.MAX_FORMULA_LENGTH + 1);
        ParseError e = error(formula);
        assertThat(e.position()).isEqualTo(FormulaLimits.MAX_FORMULA_LENGTH);
        assertThat(e.message()).contains("1024");
        assertThat(e.kind()).isEqualTo(ParseError.Kind.FORMULA_TOO_LONG);
    }

    // DEV-06: Ліміти формули
    @Test
    void thirtyArgumentsAreAcceptedAndThirtyOneAreNot() {
        assertThat(ast(callWithArguments(30))).isInstanceOf(Ast.Call.class);
        ParseError e = error(callWithArguments(31));
        assertThat(e.message()).contains("30 arguments");
        assertThat(e.kind()).isEqualTo(ParseError.Kind.TOO_MANY_ARGUMENTS);
    }

    @Test
    void sevenNestedFunctionsAreAcceptedAndEightAreNot() {
        assertThat(ast(nestedCalls(7))).isInstanceOf(Ast.Call.class);
        ParseError e = error(nestedCalls(8));
        assertThat(e.message()).contains("nested deeper than 7");
        assertThat(e.kind()).isEqualTo(ParseError.Kind.FUNCTIONS_TOO_DEEP);
        assertThat(e.position()).isEqualTo(7 * "F(".length());
    }

    @Test
    void siblingFunctionsDoNotAccumulateNesting() {
        String many = IntStream.range(0, 20).mapToObj(i -> "F(1)").collect(Collectors.joining("+"));
        assertThat(ast(many)).isInstanceOf(Ast.Binary.class);
        assertThat(ast(nestedCalls(7) + "+" + nestedCalls(7))).isInstanceOf(Ast.Binary.class);
    }

    @Test
    void deepParenthesesAndPrefixChainsAreRejectedNotCrashed() {
        int limit = FormulaLimits.MAX_NESTING;
        assertThat(ast("(".repeat(limit) + "1" + ")".repeat(limit))).isEqualTo(num(1));
        assertThat(error("(".repeat(limit + 1) + "1" + ")".repeat(limit + 1)).kind()).isEqualTo(ParseError.Kind.EXPRESSION_TOO_DEEP);
        assertThat(PARSER.parse("-".repeat(limit) + "1")).isInstanceOf(ParseResult.Success.class);
        assertThat(error("-".repeat(limit + 1) + "1").message()).contains("nested deeper");
        assertThat(PARSER.parse("+-".repeat(10) + "1")).isInstanceOf(ParseResult.Success.class);
    }

    @Test
    void anOrdinaryMistakeIsASyntaxErrorKind() {
        assertThat(error("1+").kind()).isEqualTo(ParseError.Kind.SYNTAX);
        assertThat(error("*").kind()).isEqualTo(ParseError.Kind.SYNTAX);
    }

    @Test
    void nestingCountersResetBetweenSiblings() {
        int limit = FormulaLimits.MAX_NESTING;
        String group = "(".repeat(limit) + "1" + ")".repeat(limit);
        assertThat(ast(group + "+" + group)).isInstanceOf(Ast.Binary.class);
        String prefix = "-".repeat(limit) + "1";
        assertThat(ast(prefix + "+" + prefix)).isInstanceOf(Ast.Binary.class);
    }

    @Test
    void nullInputIsAProgrammerError() {
        assertThatThrownBy(() -> PARSER.parse(null)).isInstanceOf(NullPointerException.class);
    }

    // ---- повідомлення про помилки: кожен вид лексеми має зрозуміле ім'я

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            *  | expected a value, found '*'
            /  | expected a value, found '/'
            ^  | expected a value, found '^'
            &  | expected a value, found '&'
            %  | expected a value, found '%'
            =  | empty formula
            <> | expected a value, found '<>'
            <  | expected a value, found '<'
            <= | expected a value, found '<='
            >  | expected a value, found '>'
            >= | expected a value, found '>='
            )  | expected a value, found ')'
            ;  | expected a value, found ';'
            """)
    void describesUnexpectedTokensByTheirSymbol(String formula, String message) {
        assertThat(error(formula).message()).isEqualTo(message);
    }

    @Test
    void describesUnexpectedTokensOfEveryKind() {
        assertThat(error("1)").message()).isEqualTo("unexpected ')'");
        assertThat(error("1 2").message()).isEqualTo("unexpected number");
        assertThat(error("1 \"a\"").message()).isEqualTo("unexpected string");
        assertThat(error("1 [.A1]").message()).isEqualTo("unexpected reference");
        assertThat(error("1 SUM").message()).isEqualTo("unexpected name 'SUM'");
        assertThat(error("1+").message()).isEqualTo("expected a value, found end of formula");
        assertThat(error("(1").message()).isEqualTo("expected ')', found end of formula");
        assertThat(error("F(1 2)").message()).isEqualTo("expected ';' or ')', found number");
    }

    // DEV-05: Імена функцій
    @Test
    void functionNamesMayStartWithAnyAsciiLetterOrUnderscore() {
        for (String name : new String[] {"A", "Z", "a", "z", "_", "M", "m", "A9", "z.z"}) {
            assertThat(ast(name + "()")).isEqualTo(call(name.toUpperCase(), new Ast[0]));
        }
        assertThat(error("9A()").position()).isEqualTo(1);
        assertThat(error("@()").position()).isZero();
        assertThat(error("[()").position()).isZero();
        assertThat(error("`()").position()).isZero();
        assertThat(error("{()").position()).isZero();
    }

    private static String callWithArguments(int count) {
        return "F(" + IntStream.rangeClosed(1, count).mapToObj(Integer::toString).collect(Collectors.joining(";")) + ")";
    }

    private static String nestedCalls(int depth) {
        return "F(".repeat(depth) + "1" + ")".repeat(depth);
    }

    // DEV-06: ліміт рахується в символах (кодових точках), а не в одиницях UTF-16
    @Test
    void theLengthLimitCountsCodePointsNotUtf16Units() {
        String atTheLimit = "=\"" + "😀".repeat(1021) + "\""; // 1024 символи, 2045 одиниць UTF-16
        assertThat(atTheLimit.codePointCount(0, atTheLimit.length())).isEqualTo(FormulaLimits.MAX_FORMULA_LENGTH);
        assertThat(PARSER.parse(atTheLimit)).isInstanceOf(ParseResult.Success.class);
        assertThat(PARSER.parse("=\"" + "😀".repeat(600) + "\"")).isInstanceOf(ParseResult.Success.class);
        String over = "=\"" + "😀".repeat(1022) + "\""; // 1025 символів
        ParseError e = error(over);
        assertThat(e.kind()).isEqualTo(ParseError.Kind.FORMULA_TOO_LONG);
        assertThat(e.message()).isEqualTo("formula is longer than 1024 characters");
        assertThat(e.position()).as("індекс у рядку, де починається перевищення").isEqualTo(over.offsetByCodePoints(0, 1024));
    }
}
