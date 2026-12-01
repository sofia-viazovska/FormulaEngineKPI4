package formulaengine.value;

import static org.assertj.core.api.Assertions.assertThat;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;

/**
 * P-06 на рівні значень: порівняння, включно з порожньою клітинкою на будь-якому місці. Порожня клітинка
 * підлаштовується під тип іншого операнда (6.4.7), тому рівність з нею не транзитивна; тест фіксує це як відому межу,
 * а не ховає: повний порядок гарантується на значеннях без порожніх, а з порожніми — антисиметрія і рівно один із трьох
 * результатів.
 */
class ComparisonOrderProperties {

    @net.jqwik.api.Provide
    Arbitrary<Value> values() {
        return Arbitraries.oneOf(
                Arbitraries.of(-1.0, 0.0, 0.5, 3.0).map(NumberValue::new),
                Arbitraries.of("", "a", "A", "b", "10").map(TextValue::new),
                Arbitraries.of(LogicalValue.TRUE, LogicalValue.FALSE),
                Arbitraries.just(EmptyValue.INSTANCE));
    }

    @net.jqwik.api.Provide
    Arbitrary<Value> nonEmptyValues() {
        return Arbitraries.oneOf(
                Arbitraries.of(-1.0, 0.0, 0.5, 3.0).map(NumberValue::new),
                Arbitraries.of("", "a", "A", "b", "10").map(TextValue::new),
                Arbitraries.of(LogicalValue.TRUE, LogicalValue.FALSE));
    }

    @Property
    void everyValueEqualsItselfEvenWhenItIsEmpty(@ForAll("values") Value a) {
        assertThat(Comparison.compare(a, a)).isZero();
    }

    @Property
    void swappingTheOperandsFlipsTheSignWithEmptyInEitherPosition(@ForAll("values") Value a, @ForAll("values") Value b) {
        assertThat(Integer.signum(Comparison.compare(a, b))).isEqualTo(-Integer.signum(Comparison.compare(b, a)));
    }

    @Property
    void withoutEmptyValuesTheOrderIsTransitive(
            @ForAll("nonEmptyValues") Value a, @ForAll("nonEmptyValues") Value b, @ForAll("nonEmptyValues") Value c) {
        if (Comparison.compare(a, b) <= 0 && Comparison.compare(b, c) <= 0) {
            assertThat(Comparison.compare(a, c)).isLessThanOrEqualTo(0);
        }
    }

    @Property
    void anEmptyCellComparesAsTheDefaultOfTheOtherOperandsType(@ForAll("nonEmptyValues") Value other) {
        Value standIn = switch (other) {
            case NumberValue n -> new NumberValue(0);
            case TextValue t -> new TextValue("");
            default -> LogicalValue.FALSE;
        };
        assertThat(Comparison.compare(EmptyValue.INSTANCE, other)).isEqualTo(Comparison.compare(standIn, other));
        assertThat(Comparison.compare(other, EmptyValue.INSTANCE)).isEqualTo(Comparison.compare(other, standIn));
    }

    @Test
    void equalityWithAnEmptyCellIsNotTransitiveBecauseItBorrowsTheOtherSidesType() {
        Value zero = new NumberValue(0);
        Value emptyText = new TextValue("");
        assertThat(Comparison.compare(EmptyValue.INSTANCE, zero)).isZero();
        assertThat(Comparison.compare(EmptyValue.INSTANCE, emptyText)).isZero();
        assertThat(Comparison.compare(zero, emptyText)).isNegative();
    }

    @Test
    void twoEmptyCellsAreEqualAndOnlyEmptyCellsEqualTheLogicalFalseAndZeroAndEmptyTextAtOnce() {
        assertThat(Comparison.compare(EmptyValue.INSTANCE, EmptyValue.INSTANCE)).isZero();
        assertThat(Comparison.compare(EmptyValue.INSTANCE, LogicalValue.FALSE)).isZero();
    }
}
