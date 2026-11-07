package formulaengine.value;

import static org.assertj.core.api.Assertions.assertThat;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

class NumberTextProperties {

    @Provide
    Arbitrary<Double> finiteDoubles() {
        return Arbitraries.oneOf(
                Arbitraries.doubles().filter(d -> !d.isNaN() && !d.isInfinite()),
                Arbitraries.doubles().between(-1000, 1000),
                Arbitraries.integers().map(Integer::doubleValue));
    }

    /** P-03: format → parse повертає те саме число (з точністю до знаку нуля). */
    @Property
    void formatThenParseRoundTrips(@ForAll("finiteDoubles") double value) {
        double expected = value == 0 ? 0.0 : value;
        assertThat(NumberText.parse(NumberText.format(value)).getAsDouble()).isEqualTo(expected);
    }

    @Property
    void formattedNumbersFollowStandardNumberSyntax(@ForAll("finiteDoubles") double value) {
        String text = NumberText.format(Math.abs(value));
        assertThat(text).matches("(\\d+(\\.\\d+)?)(E[+-]?\\d+)?");
    }
}
