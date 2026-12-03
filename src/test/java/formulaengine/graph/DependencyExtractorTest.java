package formulaengine.graph;

import static formulaengine.graph.GraphTestSupport.dep;
import static formulaengine.graph.GraphTestSupport.deps;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** U-тести збору залежностей з дерева формули. */
class DependencyExtractorTest {

    @Test
    void constantsHaveNoDependencies() {
        assertThat(deps("=1+2*3")).isEmpty();
        assertThat(deps("=\"text\"&TRUE()")).isEmpty();
        assertThat(deps("=[#REF!]+1")).isEmpty();
    }

    @Test
    void singleCellsAndRangesOnTheCurrentSheet() {
        assertThat(deps("=[.A1]+[.B2]")).containsExactly(dep("A1"), dep("B2"));
        assertThat(deps("=SUM([.A1:.B3])")).containsExactly(dep("A1:B3"));
        assertThat(deps("=SUM([.B3:.A1])")).containsExactly(dep("A1:B3"));
    }

    @Test
    void referencesWithASheetKeepIt() {
        assertThat(deps("=[$Data.A1]+[.A1]")).containsExactly(dep("Data", "A1"), dep("A1"));
        assertThat(deps("=SUM([$Data.A1:.A3])")).containsExactly(dep("Data", "A1:A3"));
    }

    @Test
    void wholeColumnsAndRowsAreKeptAsOneRange() {
        assertThat(deps("=SUM([.A:.A])")).containsExactly(dep("A1:A1048576"));
        assertThat(deps("=SUM([.2:.3])")).containsExactly(dep("A2:XFD3"));
        assertThat(deps("=SUM([.B:.C])")).containsExactly(dep("B1:C1048576"));
    }

    // DEV-22: Залежності й цикли
    @Test
    void bothBranchesOfIfAndAllNestedArgumentsCount() {
        assertThat(deps("=IF([.A1]>0;[.B1];[.C1])")).containsExactly(dep("A1"), dep("B1"), dep("C1"));
        assertThat(deps("=-SUM(MAX([.A1];2);[.B1])%")).containsExactly(dep("A1"), dep("B1"));
        assertThat(deps("=IF(TRUE();;[.A1])")).containsExactly(dep("A1"));
    }

    @Test
    void repeatedReferencesAreListedOnce() {
        assertThat(deps("=[.A1]+[.A1]*[.A1]")).containsExactly(dep("A1"));
    }

    // DEV-23: Область сум SUMIF
    @Test
    void sumIfSumsAnAreaShapedLikeTheCriteriaRange() {
        assertThat(deps("=SUMIF([.A1:.A3];\">1\";[.C1:.C1])")).containsExactly(dep("A1:A3"), dep("C1:C3"));
        assertThat(deps("=SUMIF([.A1:.B2];1;[.D5])")).containsExactly(dep("A1:B2"), dep("D5:E6"));
        assertThat(deps("=sumif([.A1:.A2];1;[$Data.C3:.C4])")).containsExactly(dep("A1:A2"), dep("Data", "C3:C4"));
    }

    @Test
    void sumIfShapeIsClippedToTheGrid() {
        assertThat(deps("=SUMIF([.A1:.A3];1;[.XFD1048575])")).containsExactly(dep("A1:A3"), dep("XFD1048575:XFD1048576"));
        assertThat(deps("=SUMIF([.A1:.C1];1;[.XFC9])")).containsExactly(dep("A1:C1"), dep("XFC9:XFD9"));
    }

    @Test
    void sumIfWithoutASumRangeOrWithAScalarCriterionAddsNothingExtra() {
        assertThat(deps("=SUMIF([.A1:.A3];1)")).containsExactly(dep("A1:A3"));
        assertThat(deps("=SUMIF([.A1:.A3];[.B1];[.C1:.C2])")).containsExactly(dep("A1:A3"), dep("B1"), dep("C1:C3"));
        assertThat(deps("=SUMIF([.A1:.A3];[.B1:.B2];[.C1])")).containsExactly(dep("A1:A3"), dep("B1:B2"), dep("C1:C3"));
    }

    @Test
    void onlySumIfReshapesItsThirdArgument() {
        assertThat(deps("=IF([.A1:.A3];[.B1];[.C1])")).containsExactly(dep("A1:A3"), dep("B1"), dep("C1"));
        assertThat(deps("=MAX([.A1:.A3];[.B1];[.C1])")).containsExactly(dep("A1:A3"), dep("B1"), dep("C1"));
        assertThat(deps("=SUMIF([.A1:.A3];1)")).containsExactly(dep("A1:A3"));
    }

    @Test
    void sumIfWithAnExpressionForTheCriteriaRangeTakesEveryShapeItCanHave() {
        assertThat(deps("=SUMIF(IF(TRUE();[.A1:.A3];[.B1:.C1]);1;[.E1])"))
                .contains(dep("E1:E3"), dep("E1:F1"), dep("A1:A3"), dep("B1:C1"));
    }

    @Test
    void sumIfWithAnExpressionForTheSumRangeTakesEveryStartItCanHave() {
        assertThat(deps("=SUMIF([.A1:.A2];1;IF(TRUE();[.C1];[.D5]))"))
                .contains(dep("A1:A2"), dep("C1:C2"), dep("D5:D6"), dep("C1"), dep("D5"));
    }
}
