package formulaengine.parser;

import static formulaengine.parser.ParserTestSupport.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import formulaengine.parser.Ast.BinaryOp;
import formulaengine.parser.Ast.Part;
import formulaengine.parser.Ast.Reference;
import formulaengine.parser.Ast.UnaryOp;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Інваріанти вузлів дерева: некоректні вузли неможливо створити навіть вручну. */
class AstTest {

    @Test
    void numberLiteralsAreFiniteAndNonNegative() {
        assertThat(new Ast.NumberLit(0).value()).isZero();
        assertThatThrownBy(() -> new Ast.NumberLit(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Ast.NumberLit(-0.0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Ast.NumberLit(Double.NaN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Ast.NumberLit(Double.POSITIVE_INFINITY)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void operandsMustBeValues() {
        assertThatThrownBy(() -> new Ast.Unary(UnaryOp.MINUS, empty())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Ast.Percent(empty())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Ast.Binary(BinaryOp.ADD, empty(), num(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Ast.Binary(BinaryOp.ADD, num(1), empty())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Ast.Unary(UnaryOp.MINUS, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Ast.Unary(null, num(1))).isInstanceOf(NullPointerException.class);
    }

    @Test
    void aSingleEmptyArgumentIsNotRepresentable() {
        assertThatThrownBy(() -> new Ast.Call("F", List.of(empty()))).isInstanceOf(IllegalArgumentException.class);
        assertThat(new Ast.Call("F", List.of(empty(), empty())).args()).hasSize(2);
        assertThat(new Ast.Call("F", List.of()).args()).isEmpty();
    }

    @Test
    void callArgumentsAreCopied() {
        java.util.ArrayList<Ast> args = new java.util.ArrayList<>(List.of(num(1)));
        Ast.Call call = new Ast.Call("F", args);
        args.add(num(2));
        assertThat(call.args()).hasSize(1);
        assertThatThrownBy(() -> call.args().add(num(3))).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void partKinds() {
        assertThat(new Part(1, false, 1, false).kind()).isEqualTo(Part.Kind.CELL);
        assertThat(new Part(1, false, null, false).kind()).isEqualTo(Part.Kind.COLUMN);
        assertThat(new Part(null, false, 1, false).kind()).isEqualTo(Part.Kind.ROW);
        assertThat(new Part(1, false, 1, false).isCell()).isTrue();
        assertThat(new Part(1, false, null, false).isCell()).isFalse();
        assertThat(new Part(null, false, 1, false).isCell()).isFalse();
    }

    @Test
    void partValidatesItsFields() {
        assertThatThrownBy(() -> new Part(null, false, null, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Part(0, false, 1, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Part(16_385, false, 1, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Part(1, false, 0, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Part(1, false, 1_048_577, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Part(null, true, 1, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Part(1, false, null, true)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new Part(16_384, true, 1_048_576, true).column()).isEqualTo(16_384);
    }

    @Test
    void referenceValidatesItsShape() {
        Part cell = new Part(1, false, 1, false);
        Part column = new Part(1, false, null, false);
        Part row = new Part(null, false, 1, false);
        assertThat(new Reference(null, false, cell, null).isRange()).isFalse();
        assertThat(new Reference(null, false, cell, cell).isRange()).isTrue();
        assertThatThrownBy(() -> new Reference(null, false, column, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Reference(null, false, row, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Reference(null, false, cell, column)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Reference(null, false, column, row)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Reference("", false, cell, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Reference(null, true, cell, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Reference(null, false, null, null)).isInstanceOf(NullPointerException.class);
        assertThat(new Reference(null, false, column, column).isRange()).isTrue();
    }

    @Test
    void operatorsExposeTheirSymbolsAndPrecedence() {
        assertThat(UnaryOp.PLUS.symbol()).isEqualTo("+");
        assertThat(UnaryOp.MINUS.symbol()).isEqualTo("-");
        assertThat(BinaryOp.POW.precedence()).isGreaterThan(BinaryOp.MUL.precedence());
        assertThat(BinaryOp.MUL.precedence()).isGreaterThan(BinaryOp.ADD.precedence());
        assertThat(BinaryOp.ADD.precedence()).isGreaterThan(BinaryOp.CONCAT.precedence());
        assertThat(BinaryOp.CONCAT.precedence()).isGreaterThan(BinaryOp.EQ.precedence());
        assertThat(BinaryOp.MUL.precedence()).isEqualTo(BinaryOp.DIV.precedence());
        assertThat(BinaryOp.ADD.precedence()).isEqualTo(BinaryOp.SUB.precedence());
        assertThat(BinaryOp.NE.symbol()).isEqualTo("<>");
    }

    @Test
    void parseResultsRejectNulls() {
        assertThatThrownBy(() -> new ParseResult.Success(null, false)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ParseResult.Failure(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> PARSER.print((Ast) null)).isInstanceOf(NullPointerException.class);
    }
}
