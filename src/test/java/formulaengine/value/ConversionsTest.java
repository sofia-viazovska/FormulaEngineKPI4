package formulaengine.value;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class ConversionsTest {

    private static final ErrorValue VALUE_ERROR = new ErrorValue(ErrorCode.VALUE);

    // DEV-03: Текст → Number
    @Test
    void toNumber() {
        assertThat(Conversions.toNumber(new NumberValue(2.5))).isEqualTo(new NumberValue(2.5));
        assertThat(Conversions.toNumber(LogicalValue.TRUE)).isEqualTo(new NumberValue(1));
        assertThat(Conversions.toNumber(LogicalValue.FALSE)).isEqualTo(new NumberValue(0));
        assertThat(Conversions.toNumber(EmptyValue.INSTANCE)).isEqualTo(new NumberValue(0));
        assertThat(Conversions.toNumber(new TextValue(" 12.5 "))).isEqualTo(new NumberValue(12.5));
        assertThat(Conversions.toNumber(new TextValue("abc"))).isEqualTo(VALUE_ERROR);
        assertThat(Conversions.toNumber(new TextValue(""))).isEqualTo(VALUE_ERROR);
    }

    // DEV-04: Текст → Logical
    @Test
    void toLogical() {
        assertThat(Conversions.toLogical(LogicalValue.TRUE)).isEqualTo(LogicalValue.TRUE);
        assertThat(Conversions.toLogical(new NumberValue(0))).isEqualTo(LogicalValue.FALSE);
        assertThat(Conversions.toLogical(new NumberValue(-3))).isEqualTo(LogicalValue.TRUE);
        assertThat(Conversions.toLogical(new NumberValue(0.001))).isEqualTo(LogicalValue.TRUE);
        assertThat(Conversions.toLogical(EmptyValue.INSTANCE)).isEqualTo(LogicalValue.FALSE);
        assertThat(Conversions.toLogical(new TextValue("true"))).isEqualTo(LogicalValue.TRUE);
        assertThat(Conversions.toLogical(new TextValue(" False "))).isEqualTo(LogicalValue.FALSE);
        assertThat(Conversions.toLogical(new TextValue("yes"))).isEqualTo(VALUE_ERROR);
        assertThat(Conversions.toLogical(new TextValue("1"))).isEqualTo(VALUE_ERROR);
    }

    @Test
    void toText() {
        assertThat(Conversions.toText(new TextValue("x"))).isEqualTo(new TextValue("x"));
        assertThat(Conversions.toText(new NumberValue(0.5))).isEqualTo(new TextValue("0.5"));
        assertThat(Conversions.toText(new NumberValue(10_000_000))).isEqualTo(new TextValue("10000000"));
        assertThat(Conversions.toText(new NumberValue(-1234.5))).isEqualTo(new TextValue("-1234.5"));
        assertThat(Conversions.toText(new NumberValue(-0.0))).isEqualTo(new TextValue("0"));
        assertThat(Conversions.toText(LogicalValue.TRUE)).isEqualTo(new TextValue("TRUE"));
        assertThat(Conversions.toText(LogicalValue.FALSE)).isEqualTo(new TextValue("FALSE"));
        assertThat(Conversions.toText(EmptyValue.INSTANCE)).isEqualTo(new TextValue(""));
    }

    @Test
    void errorsPropagateUnchangedThroughEveryConversion() {
        for (ErrorCode code : ErrorCode.values()) {
            ErrorValue error = new ErrorValue(code);
            assertThat(List.of(Conversions.toNumber(error), Conversions.toLogical(error), Conversions.toText(error)))
                    .as(code.name()).containsOnly(error);
        }
    }

    @Test
    void valueTypesNormalizeAndValidate() {
        assertThat(new NumberValue(-0.0)).isEqualTo(new NumberValue(0.0));
        assertThat(LogicalValue.of(true)).isSameAs(LogicalValue.TRUE);
        assertThat(LogicalValue.of(false)).isSameAs(LogicalValue.FALSE);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new NumberValue(Double.NaN)).isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new NumberValue(Double.POSITIVE_INFINITY)).isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new TextValue(null)).isInstanceOf(NullPointerException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new ErrorValue(null)).isInstanceOf(NullPointerException.class);
    }

    // DEV-36: Коди помилок
    @Test
    void errorLiteralsMatchTheSpecification() {
        assertThat(ErrorCode.DIV0.literal()).isEqualTo("#DIV/0!");
        assertThat(ErrorCode.VALUE.literal()).isEqualTo("#VALUE!");
        assertThat(ErrorCode.REF.literal()).isEqualTo("#REF!");
        assertThat(ErrorCode.NAME.literal()).isEqualTo("#NAME?");
        assertThat(ErrorCode.NUM.literal()).isEqualTo("#NUM!");
        assertThat(ErrorCode.NA.literal()).isEqualTo("#N/A");
        assertThat(ErrorCode.CIRCULAR.literal()).isEqualTo("#CIRC!");
        assertThat(ErrorCode.fromLiteral("#n/a")).contains(ErrorCode.NA);
        assertThat(ErrorCode.fromLiteral("#BOGUS")).isEmpty();
        for (ErrorCode code : ErrorCode.values()) {
            assertThat(ErrorCode.fromLiteral(code.literal())).contains(code);
        }
    }
}
