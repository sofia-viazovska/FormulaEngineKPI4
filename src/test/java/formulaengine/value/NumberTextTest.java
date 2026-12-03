package formulaengine.value;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class NumberTextTest {

    @ParameterizedTest
    @CsvSource({"0,0", "1,1", "0.5,0.5", "123.456,123.456", "1E21,1E21", "1.5E-8,1.5E-8", "100,100", "1000000,1000000", "1E-7,0.0000001", "9.9E-8,9.9E-8", "1E20,100000000000000000000", "1.5E20,150000000000000000000", "1.5E21,1.5E21", "12345678901234567890,12345678901234567000", "0.1,0.1", "0.30000000000000004,0.30000000000000004"})
    void formatsCanonically(double value, String expected) {
        assertThat(NumberText.format(value)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(doubles = {-0.0, 0.0})
    void zeroHasNoSign(double zero) {
        assertThat(NumberText.format(zero)).isEqualTo("0");
    }

    // DEV-07: Number → Text
    // DEV-42: Число як текст
    @ParameterizedTest
    @CsvSource({"-1.5,-1.5", "10000000,10000000", "0.001,0.001", "1.0E-4,0.0001", "1.0E10,10000000000", "-2.5E-9,-2.5E-9", "-1.0E21,-1E21", "1.0E-300,1E-300", "-1.0E-7,-0.0000001", "1.7976931348623157E308,1.7976931348623157E308"})
    void formatsNegativeAndScientific(double value, String expected) {
        assertThat(NumberText.format(value)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"42,42", "  7  ,7", "-3,-3", "+3,3", ".5,0.5", "-.5,-0.5", "1E3,1000", "1e-3,0.001", "1.5E+2,150", "007,7"})
    void parsesNumbers(String text, double expected) {
        assertThat(NumberText.parse(text)).isEqualTo(OptionalDouble.of(expected));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "abc", "1.", "1.2.3", "--1", "+-1", "1e", "1e+", "1,5", "0x10", "1d", "1f", "NaN", "Infinity", "1 2", "1E999", "- 1", "٣"})
    void rejectsNonNumbers(String text) {
        assertThat(NumberText.parse(text)).isEqualTo(OptionalDouble.empty());
    }

    @ParameterizedTest
    @CsvSource({"123,3", "12.5,4", ".5,2", "1E3x,3", "1E3,3", "1E+3,4", "5E,1", "5E+,1", "7.,1", "7.x,1", "7.5x,3", "1.E3,1", ".5E2,4", "12E-1,5"})
    void scansUnsignedPrefix(String text, int expectedEnd) {
        assertThat(NumberText.scanUnsigned(text, 0)).isEqualTo(expectedEnd);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "a", ".", ".x", "-1", "+1"})
    void scanFindsNothing(String text) {
        assertThat(NumberText.scanUnsigned(text, 0)).isEqualTo(-1);
    }

    @Test
    void unicodeWhitespaceAroundANumberIsIgnored() {
        assertThat(NumberText.parse("\u20035\u2003")).hasValue(5);
        assertThat(NumberText.parse("\u3000-2.5\u3000")).hasValue(-2.5);
    }
}
