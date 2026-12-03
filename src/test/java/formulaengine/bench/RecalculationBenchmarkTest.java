package formulaengine.bench;

import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.workbook.Workbook;
import org.junit.jupiter.api.Test;

/** Перевірки, на яких тримаються цифри бенчмарку: скільки клітинок справді перераховує одна правка (рахунок, а не час). */
class RecalculationBenchmarkTest {

    private static int evaluationsAfter(Workbook book, String cell, String input) {
        int[] count = {0};
        book.setTrace((key, circular) -> count[0]++);
        book.sheet(Shapes.SHEET).setCell(cell, input);
        book.setTrace(null);
        return count[0];
    }

    @Test
    void editingTheEndOfAChainRecomputesOnlyThatCell() {
        Workbook book = RecalculationBenchmark.build(Shapes.chain(500));
        assertThat(evaluationsAfter(book, "A500", "=[.A499]+2")).isEqualTo(1);
        assertThat(book.sheet(Shapes.SHEET).getValue("A500")).isEqualTo(new formulaengine.value.NumberValue(501));
    }

    @Test
    void editingTheStartOfAChainRecomputesEveryDependent() {
        Workbook book = RecalculationBenchmark.build(Shapes.chain(500));
        assertThat(evaluationsAfter(book, "A1", "10")).isEqualTo(499); // сама клітинка стала числом і не обчислюється
        assertThat(book.sheet(Shapes.SHEET).getValue("A500")).isEqualTo(new formulaengine.value.NumberValue(509));
    }

    @Test
    void editingACellNobodyReadsRecomputesNothingElse() {
        Workbook book = RecalculationBenchmark.build(Shapes.fan(200));
        assertThat(evaluationsAfter(book, "E1", "5")).isZero();
        assertThat(evaluationsAfter(book, "A1", "1000")).isEqualTo(1 + 200); // B1 і всі C
    }

    @Test
    void editingTheFarCornerOfAGridRecomputesOneCellAndAFirstRowCellAllFormulas() {
        Workbook book = RecalculationBenchmark.build(Shapes.grid(20));
        assertThat(evaluationsAfter(book, "T20", "=[.T19]+[.S20]+1")).isEqualTo(1);
        assertThat(evaluationsAfter(book, "B1", "5")).isEqualTo(19 * 19);
        assertThat(evaluationsAfter(book, "A1", "5")).isZero(); // A1 не читає ніхто: B2 бере B1 і A2
    }

    @Test
    void theBenchmarkEditsOfTheTouchesOneRowsReallyRecomputeOneFormula() {
        Workbook chain = RecalculationBenchmark.build(Shapes.chain(500));
        for (int k = 1; k <= 3; k++) { // кожен повтор: формула справді залишається формулою й обчислюється
            assertThat(evaluationsAfter(chain, "A500", "=[.A499]+" + k)).isEqualTo(1);
        }
        Workbook grid = RecalculationBenchmark.build(Shapes.grid(20));
        for (int k = 1; k <= 3; k++) {
            assertThat(evaluationsAfter(grid, "T20", "=[.T19]+[.S20]+" + k)).isEqualTo(1);
        }
    }

    @Test
    void runningTotalsEditOfTheLastNumberRecomputesOneFormulaAndOfTheFirstAllOfThem() {
        Workbook book = RecalculationBenchmark.build(Shapes.runningTotals(300));
        assertThat(evaluationsAfter(book, "A300", "5")).isEqualTo(1);
        assertThat(evaluationsAfter(book, "A1", "5")).isEqualTo(300);
        assertThat(book.sheet(Shapes.SHEET).getValue("B300")).isEqualTo(new formulaengine.value.NumberValue(5 + (300 * 301 / 2 - 1 - 300) + 5));
    }
}
