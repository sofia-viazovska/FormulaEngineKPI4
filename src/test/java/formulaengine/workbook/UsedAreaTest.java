package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.ref.CellAddress;
import org.junit.jupiter.api.Test;

class UsedAreaTest {

    @Test
    void anEmptyAreaIsA1() {
        assertThat(new UsedArea().extent()).isEqualTo(CellAddress.of("A1"));
    }

    @Test
    void extentGrowsAndShrinksWithTheCells() {
        UsedArea area = new UsedArea();
        area.add(CellAddress.of("B2"));
        area.add(CellAddress.of("D1"));
        area.add(CellAddress.of("A5"));
        assertThat(area.extent()).isEqualTo(CellAddress.of("D5"));
        area.remove(CellAddress.of("A5"));
        assertThat(area.extent()).isEqualTo(CellAddress.of("D2"));
        area.remove(CellAddress.of("D1"));
        assertThat(area.extent()).isEqualTo(CellAddress.of("B2"));
        area.remove(CellAddress.of("B2"));
        assertThat(area.extent()).isEqualTo(CellAddress.of("A1"));
    }

    // DEV-14: Цілі колонки й рядки
    // DEV-32: SUMIF і використана область
    @Test
    void aColumnOrRowStaysUsedWhileAnotherCellRemainsInIt() {
        UsedArea area = new UsedArea();
        area.add(CellAddress.of("C1"));
        area.add(CellAddress.of("C4"));
        area.add(CellAddress.of("A4"));
        area.remove(CellAddress.of("C4"));
        assertThat(area.extent()).isEqualTo(CellAddress.of("C4"));
        area.remove(CellAddress.of("C1"));
        assertThat(area.extent()).isEqualTo(CellAddress.of("A4"));
    }
}
