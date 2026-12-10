package formulaengine.eval;

import static formulaengine.eval.EvalTestSupport.eval;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** DEV-80: результат формули ніколи не порожній, тож формула-посилання на порожню клітинку дає 0 (LibreOffice лишає «порожнє»). */
class EmptyFormulaResultTest {

    @Test
    void aFormulaThatReadsAnEmptyCellEvaluatesToZero() {
        assertThat(eval("[.E1]", MapBook.cells("A1", 1))).isEqualTo("0");
    }

    @Test
    void theEmptyCellItselfStillComparesAsEmpty() {
        MapBook book = MapBook.cells("A1", 1);
        assertThat(eval("IF([.E1]=\"\";\"empty\";\"no\")", book)).isEqualTo("\"empty\"");
        assertThat(eval("ISBLANK([.E1])", book)).isEqualTo("TRUE");
    }

    @Test
    void aStoredFormulaResultThatWasEmptyIsNoLongerEmpty() {
        MapBook book = MapBook.cells("B1", 0);
        assertThat(eval("IF([.B1]=\"\";\"empty\";\"no\")", book)).isEqualTo("\"no\"");
        assertThat(eval("ISBLANK([.B1])", book)).isEqualTo("FALSE");
    }
}
