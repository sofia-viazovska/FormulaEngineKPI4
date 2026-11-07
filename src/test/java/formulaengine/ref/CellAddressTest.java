package formulaengine.ref;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

class CellAddressTest {

    @ParameterizedTest
    @CsvSource({"A1,1,1", "Z1,26,1", "AA1,27,1", "AZ9,52,9", "BA2,53,2", "xfd1048576,16384,1048576"})
    void parsesKnownAddresses(String text, int column, int row) {
        assertThat(CellAddress.of(text)).isEqualTo(new CellAddress(column, row));
    }

    @ParameterizedTest
    @CsvSource({"1,1,A1", "26,5,Z5", "27,1,AA1", "702,1,ZZ1", "703,1,AAA1", "16384,1048576,XFD1048576"})
    void printsCanonicalForm(int column, int row, String expected) {
        assertThat(new CellAddress(column, row)).hasToString(expected);
    }

    @ParameterizedTest
    @CsvSource(value = {"''", "A", "1", "A0", "1A", "A-1", "A1B", "XFE1", "A1048577", "$A$1"}, quoteCharacter = '\'')
    void rejectsMalformedOrOutOfRange(String text) {
        assertThatThrownBy(() -> CellAddress.of(text)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void constructorChecksBounds() {
        assertThatThrownBy(() -> new CellAddress(0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CellAddress(1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CellAddress(CellAddress.MAX_COLUMN + 1, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CellAddress(1, CellAddress.MAX_ROW + 1)).isInstanceOf(IllegalArgumentException.class);
    }
}
