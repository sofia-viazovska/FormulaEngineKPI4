package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;

/** Перевіряє варіант результату й повертає його вже типізованим: замість голого касту, що дає {@code ClassCastException}. */
final class Results {

    private Results() {
    }

    static SetCellResult.Accepted accepted(SetCellResult result) {
        assertThat(result).as("результат запису").isInstanceOf(SetCellResult.Accepted.class);
        return (SetCellResult.Accepted) result;
    }

    static SetCellResult.Rejected rejected(SetCellResult result) {
        assertThat(result).as("результат запису").isInstanceOf(SetCellResult.Rejected.class);
        return (SetCellResult.Rejected) result;
    }
}
