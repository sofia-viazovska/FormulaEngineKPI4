package formulaengine.eval;

import static formulaengine.eval.EvalTestSupport.eval;
import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.value.ErrorValue;
import org.junit.jupiter.api.Test;

/** INDEX і MATCH: дані кожного тесту лежать у самому тесті. */
class IndexAndMatchTest {

    /** Сітка A1:C3 = 1 2 3 / 4 5 6 / 7 8 9. */
    private static MapBook grid() {
        return MapBook.cells("A1", 1, "B1", 2, "C1", 3, "A2", 4, "B2", 5, "C2", 6, "A3", 7, "B3", 8, "C3", 9);
    }

    @Test
    void indexTakesTheCellAtRowAndColumn() {
        assertThat(eval("INDEX([.A1:.C3];2;3)", grid())).isEqualTo("6");
    }

    @Test
    void indexAtTheCornersOfTheRange() {
        assertThat(eval("INDEX([.A1:.C3];1;1)", grid())).isEqualTo("1");
        assertThat(eval("INDEX([.A1:.C3];3;3)", grid())).isEqualTo("9");
    }

    // DEV-48: INDEX без стовпця; UPPER/LOWER від логічного значення
    @Test
    void indexWithoutAColumnOverATwoDimensionalRangeWouldBeAWholeRowSoItIsAValueError() {
        assertThat(eval("INDEX([.A1:.C3];2)", grid())).isEqualTo("#VALUE!");
    }

    @Test
    void indexOfASingleColumnRangeTakesTheRow() {
        assertThat(eval("INDEX([.A1:.A3];3)", grid())).isEqualTo("7");
    }

    @Test
    void indexOfASingleRowRangeWithOneIndexTakesTheColumn() {
        assertThat(eval("INDEX([.A1:.C1];2)", grid())).isEqualTo("2");
    }

    @Test
    void indexRoundsFractionalPositionsDown() {
        assertThat(eval("INDEX([.A1:.C3];2.9;1.9)", grid())).isEqualTo("4");
        // дробова частина відкидається ще до перевірки меж: 3,9 у діапазоні з трьох рядків — це рядок 3, а не вихід за межі
        assertThat(eval("INDEX([.A1:.C3];3.9;3.9)", grid())).isEqualTo(eval("INDEX([.A1:.C3];3;3)", grid())).isNotEqualTo("#REF!");
        assertThat(eval("INDEX([.A1:.C3];3.5;1)", grid())).isEqualTo(eval("INDEX([.A1:.C3];3;1)", grid())).isNotEqualTo("#REF!");
        assertThat(eval("INDEX([.A1:.C3];1;3.5)", grid())).isEqualTo(eval("INDEX([.A1:.C3];1;3)", grid())).isNotEqualTo("#REF!");
    }

    @Test
    void indexBeyondTheRangeIsABrokenReference() {
        assertThat(eval("INDEX([.A1:.C3];4;1)", grid())).isEqualTo("#REF!");
        assertThat(eval("INDEX([.A1:.C3];1;4)", grid())).isEqualTo("#REF!");
    }

    @Test
    void indexWithAZeroOrNegativePositionIsAValueError() {
        assertThat(eval("INDEX([.A1:.C3];0;1)", grid())).isEqualTo("#VALUE!");
        assertThat(eval("INDEX([.A1:.C3];1;-1)", grid())).isEqualTo("#VALUE!");
    }

    @Test
    void indexOfAnEmptyCellIsEmptyShownAsZero() {
        assertThat(eval("INDEX([.A1:.C4];4;1)", grid())).isEqualTo("0");
    }

    // DEV-75: перший аргумент, що не є діапазоном, — #VALUE! (LibreOffice: #REF!)
    @Test
    void indexOnAScalarIsAValueError() {
        assertThat(eval("INDEX(5;1)")).isEqualTo("#VALUE!");
        assertThat(eval("INDEX(5;1;1)")).isEqualTo("#VALUE!");
        assertThat(eval("INDEX(\"a\";1)")).isEqualTo("#VALUE!");
        assertThat(eval("INDEX(TRUE();1)")).isEqualTo("#VALUE!");
    }

    @Test
    void indexPropagatesAnErrorFirstArgument() {
        assertThat(eval("INDEX(1/0;1)")).isEqualTo("#DIV/0!");
    }

    @Test
    void indexWithATextPositionIsAValueError() {
        assertThat(eval("INDEX([.A1:.C3];\"x\")", grid())).isEqualTo("#VALUE!");
    }

    @Test
    void indexNeedsTwoOrThreeArguments() {
        assertThat(eval("INDEX([.A1:.C3])", grid())).isEqualTo("#VALUE!");
        assertThat(eval("INDEX([.A1:.C3];1;1;1)", grid())).isEqualTo("#VALUE!");
        // у двовимірному діапазоні четвертий аргумент не змінює результату, тож перевіряємо ряд: там зайвий аргумент дав би значення
        assertThat(eval("INDEX([.A1:.A5];2;1;1)", ascending())).isEqualTo("#VALUE!");
    }

    /** A1:A5 = 1 3 5 7 9, зростаючий ряд. */
    private static MapBook ascending() {
        return MapBook.cells("A1", 1, "A2", 3, "A3", 5, "A4", 7, "A5", 9);
    }

    /** B1:B4 = 9 7 5 3, спадний ряд. */
    private static MapBook descending() {
        return MapBook.cells("B1", 9, "B2", 7, "B3", 5, "B4", 3);
    }

    @Test
    void matchFindsTheLastValueNotGreaterThanTheKeyByDefault() {
        assertThat(eval("MATCH(6;[.A1:.A5])", ascending())).isEqualTo("3");
    }

    @Test
    void matchOfAnExactKeyInASortedRange() {
        assertThat(eval("MATCH(5;[.A1:.A5];1)", ascending())).isEqualTo("3");
    }

    @Test
    void matchOfAKeyAboveEverythingIsTheLastPosition() {
        assertThat(eval("MATCH(100;[.A1:.A5])", ascending())).isEqualTo("5");
    }

    @Test
    void matchOfAKeyBelowEverythingIsNotAvailable() {
        assertThat(eval("MATCH(0;[.A1:.A5])", ascending())).isEqualTo("#N/A");
    }

    /**
     * DEV-49: тип MATCH читається як ціле з відкиданням дробової частини (як у LibreOffice 26.8.3.1): 0,9 — точний пошук,
     * 1,5 — як 1, −1,5 — як −1, модуль ≥ 2 — помилка (LibreOffice дає Err:504). Очікувані значення зняті з LibreOffice
     * 26.8.3.1 для ключів 2, 2,5, 100 і −100 над даними 1…6 за зростанням і за спаданням.
     */
    @Test
    void matchTypeIsItsIntegerPartAndAMagnitudeOfTwoOrMoreIsAnError() {
        String[] types = {"-3", "-2", "-1.5", "-1", "-0.9", "-0.5", "0", "0.5", "0.9", "1", "1.5", "2", "3", "10"};
        String e = "#VALUE!";
        String n = "#N/A";
        String[][] ascending = {
            {"2", e, e, n, n, "2", "2", "2", "2", "2", "2", "2", e, e, e},
            {"2.5", e, e, n, n, n, n, n, n, n, "2", "2", e, e, e},
            {"100", e, e, n, n, n, n, n, n, n, "6", "6", e, e, e},
            {"-100", e, e, "6", "6", n, n, n, n, n, n, n, e, e, e}};
        String[][] descending = {
            {"2", e, e, "5", "5", "5", "5", "5", "5", "5", n, n, e, e, e},
            {"2.5", e, e, "4", "4", n, n, n, n, n, n, n, e, e, e},
            {"100", e, e, n, n, n, n, n, n, n, "6", "6", e, e, e},
            {"-100", e, e, "6", "6", n, n, n, n, n, n, n, e, e, e}};
        MapBook up = MapBook.cells("A1", 1, "A2", 2, "A3", 3, "A4", 4, "A5", 5, "A6", 6);
        MapBook down = MapBook.cells("A1", 6, "A2", 5, "A3", 4, "A4", 3, "A5", 2, "A6", 1);
        for (String[] row : ascending) {
            for (int i = 0; i < types.length; i++) {
                assertThat(eval("MATCH(" + row[0] + ";[.A1:.A6];" + types[i] + ")", up))
                        .as("за зростанням, ключ " + row[0] + ", тип " + types[i]).isEqualTo(row[i + 1]);
            }
        }
        for (String[] row : descending) {
            for (int i = 0; i < types.length; i++) {
                assertThat(eval("MATCH(" + row[0] + ";[.A1:.A6];" + types[i] + ")", down))
                        .as("за спаданням, ключ " + row[0] + ", тип " + types[i]).isEqualTo(row[i + 1]);
            }
        }
    }

    @Test
    void matchWithTypeZeroNeedsAnExactValue() {
        assertThat(eval("MATCH(7;[.A1:.A5];0)", ascending())).isEqualTo("4");
        assertThat(eval("MATCH(6;[.A1:.A5];0)", ascending())).isEqualTo("#N/A");
    }

    @Test
    void matchWithTypeMinusOneFindsTheLastValueNotLessThanTheKey() {
        assertThat(eval("MATCH(6;[.B1:.B4];-1)", descending())).isEqualTo("2");
    }

    @Test
    void matchWithTypeMinusOneAndAKeyAboveTheFirstValueIsNotAvailable() {
        assertThat(eval("MATCH(10;[.B1:.B4];-1)", descending())).isEqualTo("#N/A");
    }

    @Test
    void matchWithDuplicatesReturnsTheLastOneForTypeOne() {
        MapBook book = MapBook.cells("A1", 1, "A2", 2, "A3", 2, "A4", 3);
        assertThat(eval("MATCH(2;[.A1:.A4])", book)).isEqualTo("3");
    }

    @Test
    void matchWithDuplicatesReturnsTheFirstOneForTypeZero() {
        MapBook book = MapBook.cells("A1", 1, "A2", 2, "A3", 2, "A4", 3);
        assertThat(eval("MATCH(2;[.A1:.A4];0)", book)).isEqualTo("2");
    }

    @Test
    void matchOfATextIgnoresCase() {
        MapBook book = MapBook.cells("A1", "a", "A2", "b", "A3", "c");
        assertThat(eval("MATCH(\"B\";[.A1:.A3];0)", book)).isEqualTo("2");
    }

    @Test
    void matchSkipsCellsOfAnotherTypeInsteadOfStopping() {
        MapBook book = MapBook.cells("A1", 1, "A2", "x", "A3", 3, "A4", 5);
        assertThat(eval("MATCH(4;[.A1:.A4])", book)).isEqualTo("3");
    }

    @Test
    void matchOverARowReturnsThePositionAlongTheRow() {
        MapBook book = MapBook.cells("A1", 10, "B1", 20, "C1", 30);
        assertThat(eval("MATCH(20;[.A1:.C1];0)", book)).isEqualTo("2");
    }

    @Test
    void matchGivesTheSameAnswerWhenTheRangeExtendsPastTheUsedArea() {
        assertThat(eval("MATCH(5;[.A1:.A100])", ascending())).isEqualTo("3");
    }

    @Test
    void matchOverATwoDimensionalRangeIsNotAvailable() {
        assertThat(eval("MATCH(5;[.A1:.C3];0)", grid())).isEqualTo("#N/A");
    }

    @Test
    void matchOverATwoDimensionalRangeIgnoresEvenAKeyThatSitsInItsFirstRow() {
        assertThat(eval("MATCH(2;[.A1:.C3];0)", grid())).isEqualTo("#N/A");
        assertThat(eval("MATCH(1;[.A1:.C3];1)", grid())).isEqualTo("#N/A");
    }

    @Test
    void matchOnAScalarIsAValueError() {
        assertThat(eval("MATCH(1;5)")).isEqualTo("#VALUE!");
    }

    @Test
    void matchPropagatesAnErrorKey() {
        assertThat(eval("MATCH(1/0;[.A1:.A5])", ascending())).isEqualTo("#DIV/0!");
    }

    @Test
    void matchTreatsAnErrorCellAsAnotherTypeAndSkipsIt() {
        MapBook book = MapBook.cells("A1", 1, "A2", ErrorValue.DIV0, "A3", 3);
        assertThat(eval("MATCH(3;[.A1:.A3];0)", book)).isEqualTo("3");
    }

    @Test
    void matchNeedsTwoOrThreeArguments() {
        assertThat(eval("MATCH(1)", ascending())).isEqualTo("#VALUE!");
        assertThat(eval("MATCH(1;[.A1:.A2];0;1)", ascending())).isEqualTo("#VALUE!");
    }

    @Test
    void matchWithAnEmptyKeyCellFindsTheEmptyText() {
        // C1 порожня, A2 містить порожній текст; точний пошук читає порожній ключ як порожній текст (DEV-49); LibreOffice дає 2
        MapBook book = MapBook.cells("A1", 5, "A2", "", "A3", "x");
        assertThat(eval("MATCH([.C1];[.A1:.A3];0)", book)).isEqualTo("2");
    }

    // DEV-58: порожній ключ у пошуку
    @Test
    void anEmptyKeyIsEmptyTextInEveryMatchType() {
        MapBook book = MapBook.cells("A1", "", "A2", "a", "A3", "b", "B1", 1, "B2", 2, "B3", 3);
        assertThat(eval("MATCH([.Z1];[.A1:.A3];0)", book)).as("точний").isEqualTo("1");
        assertThat(eval("MATCH([.Z1];[.A1:.A3];1)", book)).as("за зростанням: порожній текст перший").isEqualTo("1");
        assertThat(eval("MATCH([.Z1];[.B1:.B3];1)", book)).as("числа не порівнюються з текстом").isEqualTo("#N/A");
        assertThat(eval("MATCH([.Z1];[.B1:.B3];0)", book)).isEqualTo("#N/A");
    }

    /** Пошук у цілому стовпці читає лише використану область, а не мільйон оголошених рядків. */
    @Test
    void matchOverAWholeColumnReadsOnlyTheUsedArea() {
        MapBook book = MapBook.cells("A1", 1, "A2", 2, "A3", 3);
        assertThat(eval("MATCH(99;[.A1:.A1048576];0)", book)).isEqualTo("#N/A");
        assertThat(book.cellReads).as("точний пошук").isLessThan(100);
        book.cellReads = 0;
        assertThat(eval("MATCH(99;[.A1:.A1048576];1)", book)).isEqualTo("3");
        assertThat(book.cellReads).as("пошук у відсортованому ряду").isLessThan(100);
        book.cellReads = 0;
        assertThat(eval("MATCH(99;[.A1:.A1048576];-1)", book)).isEqualTo("#N/A");
        assertThat(book.cellReads).as("пошук у спадному ряду").isLessThan(100);
        MapBook row = MapBook.cells("A1", 1, "B1", 2, "C1", 3);
        assertThat(eval("MATCH(99;[.A1:.XFD1];0)", row)).isEqualTo("#N/A");
        assertThat(row.cellReads).as("цілий рядок").isLessThan(100);
    }

    // DEV-49: помилка всередині відсортованого діапазону пропускається, як значення іншого типу
    @Test
    void matchOfTheSortedKindSkipsAnErrorCellInsideTheRange() {
        MapBook withError = MapBook.cells("G1", 1, "G2", ErrorValue.NA, "G3", 3, "G4", 4);
        assertThat(eval("MATCH(3;[.G1:.G4];1)", withError)).isEqualTo("3");
        assertThat(eval("MATCH(3;[.G1:.G4];0)", withError)).isEqualTo("3");
    }
}
