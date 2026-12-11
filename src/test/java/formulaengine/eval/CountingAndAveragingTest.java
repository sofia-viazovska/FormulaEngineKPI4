package formulaengine.eval;

import static formulaengine.eval.EvalTestSupport.eval;
import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.value.ErrorValue;
import org.junit.jupiter.api.Test;

/** COUNTIF і AVERAGEIF: дані кожного тесту лежать у самому тесті. */
class CountingAndAveragingTest {

    /** A1:A5 = 1, 2, 3, порожньо, "x". */
    private static MapBook column() {
        return MapBook.cells("A1", 1, "A2", 2, "A3", 3, "A5", "x");
    }

    @Test
    void countifCountsCellsThatSatisfyAComparison() {
        assertThat(eval("COUNTIF([.A1:.A5];\">1\")", column())).isEqualTo("2");
    }

    @Test
    void countifCountsCellsEqualToANumber() {
        assertThat(eval("COUNTIF([.A1:.A5];2)", column())).isEqualTo("1");
    }

    @Test
    void countifCountsCellsEqualToATextIgnoringCase() {
        assertThat(eval("COUNTIF([.A1:.A5];\"X\")", column())).isEqualTo("1");
    }

    @Test
    void countifWithNotEqualAlsoCountsTheEmptyCellInsideTheRange() {
        assertThat(eval("COUNTIF([.A1:.A5];\"<>1\")", column())).isEqualTo("4");
    }

    @Test
    void aNumericCriterionZeroDoesNotCountAnEmptyCell() {
        assertThat(eval("COUNTIF([.A1:.A5];0)", column())).isEqualTo("0");
    }

    @Test
    void countifWithNotEqualCountsEmptyCellsBeyondTheUsedAreaToo() {
        // A6:A10 лежать за використаною областю, але належать діапазону: 4 у межах області + 5 поза нею
        assertThat(eval("COUNTIF([.A1:.A10];\"<>1\")", column())).isEqualTo("9");
    }

    @Test
    void countifWithAnEmptyTextCriterionCountsOnlyEmptyCells() {
        assertThat(eval("COUNTIF([.A1:.A10];\"\")", column())).isEqualTo("6");
    }

    @Test
    void countifIgnoresAnErrorCellForAnEqualityCriterion() {
        assertThat(eval("COUNTIF([.A1:.A2];1)", MapBook.cells("A1", 1, "A2", ErrorValue.DIV0))).isEqualTo("1");
    }

    @Test
    void countifOnAScalarIsAValueError() {
        assertThat(eval("COUNTIF(5;1)")).isEqualTo("#VALUE!");
    }

    @Test
    void countifPropagatesAnErrorCriterion() {
        assertThat(eval("COUNTIF([.A1:.A2];1/0)", column())).isEqualTo("#DIV/0!");
    }

    @Test
    void countifNeedsExactlyTwoArguments() {
        assertThat(eval("COUNTIF([.A1:.A2])", column())).isEqualTo("#VALUE!");
        assertThat(eval("COUNTIF([.A1:.A2];1;2)", column())).isEqualTo("#VALUE!");
    }

    /** A1:A3 = 1, 2, 3 (умови) і C1:C3 = 10, 20, 30 (значення). */
    private static MapBook conditionsAndValues() {
        return MapBook.cells("A1", 1, "A2", 2, "A3", 3, "C1", 10, "C2", 20, "C3", 30);
    }

    @Test
    void averageifAveragesTheCellsOfTheValueRangeThatMatch() {
        assertThat(eval("AVERAGEIF([.A1:.A3];\">1\";[.C1:.C3])", conditionsAndValues())).isEqualTo("25");
    }

    @Test
    void averageifWithoutAValueRangeAveragesTheConditionRangeItself() {
        assertThat(eval("AVERAGEIF([.A1:.A3];\">=2\")", conditionsAndValues())).isEqualTo("2.5");
    }

    @Test
    void averageifWithNoMatchIsADivisionByZero() {
        assertThat(eval("AVERAGEIF([.A1:.A3];\">5\";[.C1:.C3])", conditionsAndValues())).isEqualTo("#DIV/0!");
    }

    @Test
    void averageifSkipsATextCellInTheValueRangeInsteadOfCountingItAsZero() {
        MapBook book = MapBook.cells("A1", 1, "A2", 1, "A3", 1, "C1", 10, "C2", "n/a", "C3", 30);
        assertThat(eval("AVERAGEIF([.A1:.A3];1;[.C1:.C3])", book)).isEqualTo("20");
    }

    @Test
    void averageifSkipsAnEmptyCellInTheValueRangeInsteadOfCountingItAsZero() {
        // умова виконується в трьох рядках, але порожня клітинка C2 не береться до знаменника: (10 + 30) / 2, а не / 3
        MapBook book = MapBook.cells("A1", 1, "A2", 1, "A3", 1, "C1", 10, "C3", 30);
        assertThat(eval("AVERAGEIF([.A1:.A3];1;[.C1:.C3])", book)).isEqualTo("20");
        // усі відповідні клітинки сум порожні: нічого усереднювати
        assertThat(eval("AVERAGEIF([.A1:.A3];1;[.C4:.C6])", book)).isEqualTo("#DIV/0!");
    }

    @Test
    void averageifPropagatesAnErrorInAMatchedValueCell() {
        MapBook book = MapBook.cells("A1", 1, "A2", 1, "C1", 10, "C2", ErrorValue.DIV0);
        assertThat(eval("AVERAGEIF([.A1:.A2];1;[.C1:.C2])", book)).isEqualTo("#DIV/0!");
    }

    @Test
    void averageifTakesTheValueAreaFromItsCornerWithTheShapeOfTheConditionRange() {
        // умови A1:A2, значення з C2: беруться C2 і C3
        assertThat(eval("AVERAGEIF([.A1:.A2];\">0\";[.C2])", conditionsAndValues())).isEqualTo("25");
    }

    @Test
    void averageifOnAScalarIsAValueError() {
        assertThat(eval("AVERAGEIF(5;1)")).isEqualTo("#VALUE!");
    }

    @Test
    void averageifNeedsTwoOrThreeArguments() {
        assertThat(eval("AVERAGEIF([.A1:.A2])", conditionsAndValues())).isEqualTo("#VALUE!");
        assertThat(eval("AVERAGEIF([.A1:.A2];1;[.C1];4)", conditionsAndValues())).isEqualTo("#VALUE!");
    }

    @Test
    void countifNotEmptyCountsACellHoldingEmptyText() {
        // A2 містить порожній текст, а це не порожня клітинка (COUNTA її рахує); A3 порожня; LibreOffice дає 2 (DEV-37)
        MapBook book = MapBook.cells("A1", 1, "A2", "");
        assertThat(eval("COUNTIF([.A1:.A3];\"<>\")", book)).isEqualTo("2");
    }

    @Test
    void averageifWithNotEqualAveragesTheValuesPairedWithEmptyCriteriaCellsBeyondTheUsedArea() {
        // A1:A2 = 4, 6; клітинки умови E1:E2 порожні й лежать за використаною областю (лише стовпець A); DEV-32
        assertThat(eval("AVERAGEIF([.E1:.E2];\"<>x\";[.A1])", MapBook.cells("A1", 4, "A2", 6))).isEqualTo("5");
    }

    @Test
    void anEmptyCriterionMatchesEmptyCellsAndEmptyTextAndTheEqualSignOnlyEmptyCells() {
        // A1 = "" (порожній текст), A2 і A4 порожні, A3 = "x"; C1:C4 = 1, 2, 4, 8; усі числа звірені з LibreOffice (DEV-37)
        MapBook book = MapBook.cells("A1", "", "A3", "x", "C1", 1, "C2", 2, "C3", 4, "C4", 8);
        assertThat(eval("COUNTIF([.A1:.A4];\"\")", book)).as("порожні клітинки і порожній текст").isEqualTo("3");
        assertThat(eval("COUNTIF([.A1:.A4];\"=\")", book)).as("лише порожні клітинки").isEqualTo("2");
        assertThat(eval("COUNTIF([.A1:.A4];\"<>\")", book)).as("усе, що не порожня клітинка").isEqualTo("2");
        assertThat(eval("SUMIF([.A1:.A4];\"\";[.C1:.C4])", book)).isEqualTo("11");
        assertThat(eval("SUMIF([.A1:.A4];\"=\";[.C1:.C4])", book)).isEqualTo("10");
        assertThat(eval("SUMIF([.A1:.A4];\"<>\";[.C1:.C4])", book)).isEqualTo("5");
        assertThat(eval("AVERAGEIF([.A1:.A4];\"\";[.C1:.C4])*3", book)).as("(1 + 2 + 8) / 3 × 3").isEqualTo("11");
    }

    // DEV-37: критерій "" не збігається з числом і з непорожнім текстом (кожна гілка умови окремо: R10, вцілілі Criterion:100)
    @Test
    void anEmptyCriterionRejectsNumbersAndNonEmptyTextOneKindAtATime() {
        MapBook numbers = MapBook.cells("A1", 5);
        assertThat(eval("COUNTIF([.A1:.A1];\"\")", numbers)).as("число").isEqualTo("0");
        MapBook text = MapBook.cells("A1", "x");
        assertThat(eval("COUNTIF([.A1:.A1];\"\")", text)).as("непорожній текст").isEqualTo("0");
        MapBook emptyText = MapBook.cells("A1", "");
        assertThat(eval("COUNTIF([.A1:.A1];\"\")", emptyText)).as("порожній текст").isEqualTo("1");
        assertThat(eval("COUNTIF([.A1:.A1];\"\")", MapBook.cells("A2", 1))).as("порожня клітинка").isEqualTo("1");
    }
}
