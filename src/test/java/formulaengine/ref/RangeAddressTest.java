package formulaengine.ref;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class RangeAddressTest {

    @Test
    void parsesRangeAndSingleCell() {
        assertThat(RangeAddress.of("A1:B3")).isEqualTo(new RangeAddress(CellAddress.of("A1"), CellAddress.of("B3")));
        assertThat(RangeAddress.of("C4")).isEqualTo(new RangeAddress(CellAddress.of("C4"), CellAddress.of("C4")));
    }

    @Test
    void normalizesReversedCorners() {
        assertThat(RangeAddress.of("B3:A1")).hasToString("A1:B3");
        assertThat(RangeAddress.of("A3:B1")).hasToString("A1:B3");
        assertThat(RangeAddress.between(CellAddress.of("C1"), CellAddress.of("A5"))).hasToString("A1:C5");
    }

    @Test
    void constructorRejectsNonNormalizedRange() {
        assertThatThrownBy(() -> new RangeAddress(CellAddress.of("B1"), CellAddress.of("A1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RangeAddress(CellAddress.of("A2"), CellAddress.of("A1")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void measuresSize() {
        RangeAddress range = RangeAddress.of("B2:D6");
        assertThat(range.width()).isEqualTo(3);
        assertThat(range.height()).isEqualTo(5);
        assertThat(range.cellCount()).isEqualTo(15);
        assertThat(RangeAddress.of("A1:XFD1048576").cellCount()).isEqualTo(16_384L * 1_048_576L);
    }

    @Test
    void containsIncludesBorders() {
        RangeAddress range = RangeAddress.of("B2:D4");
        for (String inside : new String[] {"B2", "D4", "B4", "D2", "C3"}) {
            assertThat(range.contains(CellAddress.of(inside))).as(inside).isTrue();
        }
        for (String outside : new String[] {"A2", "B1", "E4", "D5", "A1"}) {
            assertThat(range.contains(CellAddress.of(outside))).as(outside).isFalse();
        }
    }

    @Test
    void intersectsOnSharedCellsOnly() {
        RangeAddress range = RangeAddress.of("B2:D4");
        assertThat(range.intersects(RangeAddress.of("D4:F6"))).isTrue();
        assertThat(range.intersects(RangeAddress.of("A1:B2"))).isTrue();
        assertThat(range.intersects(RangeAddress.of("C3"))).isTrue();
        assertThat(range.intersects(RangeAddress.of("E2:F4"))).isFalse();
        assertThat(range.intersects(RangeAddress.of("B5:D6"))).isFalse();
        assertThat(range.intersects(RangeAddress.of("A1:A9"))).isFalse();
        assertThat(range.intersects(RangeAddress.of("A1:D1"))).isFalse();
    }
}
