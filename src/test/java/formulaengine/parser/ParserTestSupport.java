package formulaengine.parser;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import formulaengine.parser.Ast.BinaryOp;
import formulaengine.parser.Ast.Part;
import formulaengine.parser.Ast.UnaryOp;

/** Короткі конструктори дерев і допоміжні виклики для тестів парсера. */
final class ParserTestSupport {

    static final OpenFormulaParser PARSER = new OpenFormulaParser();

    private ParserTestSupport() {
    }

    static Ast ast(String formula) {
        ParseResult result = PARSER.parse(formula);
        assertThat(result).as(formula).isInstanceOf(ParseResult.Success.class);
        return ((ParseResult.Success) result).ast();
    }

    static ParseError error(String formula) {
        ParseResult result = PARSER.parse(formula);
        assertThat(result).as(formula).isInstanceOf(ParseResult.Failure.class);
        return ((ParseResult.Failure) result).error();
    }

    static Ast num(double v) {
        return new Ast.NumberLit(v);
    }

    static Ast text(String v) {
        return new Ast.TextLit(v);
    }

    static Ast bin(BinaryOp op, Ast l, Ast r) {
        return new Ast.Binary(op, l, r);
    }

    static Ast neg(Ast a) {
        return new Ast.Unary(UnaryOp.MINUS, a);
    }

    static Ast pct(Ast a) {
        return new Ast.Percent(a);
    }

    static Ast call(String name, Ast... args) {
        return new Ast.Call(name, List.of(args));
    }

    static Ast empty() {
        return new Ast.EmptyArg();
    }

    static Part cell(int column, int row) {
        return new Part(column, false, row, false);
    }

    static Ast cellRef(String sheet, int column, int row) {
        return new Ast.Reference(sheet, false, cell(column, row), null);
    }
}
