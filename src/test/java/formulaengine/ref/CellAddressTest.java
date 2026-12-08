package formulaengine.ref;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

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
    @CsvSource(value = {"''", "A", "1", "A0", "1A", "A-1", "A1B", "A1-", "'A1 '", "' A1'", "A1.5", "A+1", "XFE1", "A1048577", "A4294967301", "A99999999999", "$A$1", "_1", "[1", "`1", "@1", "{1", "A_1", "A:", "A1:", "A:1", "A/", "A1/"}, quoteCharacter = '\'')
    void rejectsMalformedOrOutOfRange(String text) {
        assertThatThrownBy(() -> CellAddress.of(text)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aRowBeyondTheGridIsRejectedWhileTheTextIsBeingReadNotBySomeLaterCheck() {
        assertThatThrownBy(() -> CellAddress.of("A1048577")).hasMessage("row out of range: A1048577");
        assertThatThrownBy(() -> CellAddress.of("A4294967301")).hasMessage("row out of range: A4294967301");
        assertThat(CellAddress.of("A1048576").row()).isEqualTo(1_048_576);
    }

    // DEV-02: Межі сітки
    @Test
    void constructorChecksBounds() {
        assertThatThrownBy(() -> new CellAddress(0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CellAddress(1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CellAddress(CellAddress.MAX_COLUMN + 1, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CellAddress(1, CellAddress.MAX_ROW + 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource(value = {"@", "[", "`", "{", "_", "A_", "A1", "''", "É"}, quoteCharacter = '\'')
    void columnLettersRejectEveryCharacterNextToTheAlphabet(String letters) {
        assertThatThrownBy(() -> ColumnLetters.parse(letters)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void columnLettersAcceptBothCasesOfTheWholeAlphabet() {
        assertThat(ColumnLetters.parse("A")).isEqualTo(1);
        assertThat(ColumnLetters.parse("Z")).isEqualTo(26);
        assertThat(ColumnLetters.parse("a")).isEqualTo(1);
        assertThat(ColumnLetters.parse("z")).isEqualTo(26);
        assertThat(ColumnLetters.parse("xfd")).isEqualTo(CellAddress.MAX_COLUMN);
    }

    @Test
    void columnLettersFormatTheWholeRangeAndRefuseOutsideIt() {
        assertThat(ColumnLetters.format(1)).isEqualTo("A");
        assertThat(ColumnLetters.format(26)).isEqualTo("Z");
        assertThat(ColumnLetters.format(27)).isEqualTo("AA");
        assertThat(ColumnLetters.format(CellAddress.MAX_COLUMN)).isEqualTo("XFD");
        assertThatThrownBy(() -> ColumnLetters.format(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ColumnLetters.format(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ColumnLetters.format(CellAddress.MAX_COLUMN + 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theMessageOfAMalformedAddressNamesTheWholeText() {
        assertThatThrownBy(() -> CellAddress.of("A")).hasMessage("not an A1 address: A");
        assertThatThrownBy(() -> CellAddress.of("1")).hasMessage("not an A1 address: 1");
        assertThatThrownBy(() -> CellAddress.of("A1x")).hasMessage("not an A1 address: A1x");
    }
}
