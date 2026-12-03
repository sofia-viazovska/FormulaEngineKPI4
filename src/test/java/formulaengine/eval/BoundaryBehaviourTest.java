package formulaengine.eval;

import static formulaengine.eval.EvalTestSupport.eval;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collections;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** G-тести: окремі правила обчислення, кожне — одним рядком «вираз → результат» (стандартна фікстура MapBook). */
class BoundaryBehaviourTest {

    /**
     * Дані, на які спираються формули цього класу (аркуш Sheet1; формули обчислюються з клітинки D2):
     * <pre>
     *      A       B         C     D   E        G
     *  1   1       apple     10        #DIV/0!
     *  2   2       Banana    20
     *  3   3       apple     30
     *  4   "4"    10
     *  5   TRUE    ""
     *  7                                        "z"   (далеко від решти: розтягує використану область)
     * </pre>
     * Аркуш Data: A1 = 100.
     */
    private static MapBook data() {
        return MapBook.cells(
                "A1", 1, "A2", 2, "A3", 3, "A4", "4", "A5", true,
                "B1", "apple", "B2", "Banana", "B3", "apple", "B4", 10, "B5", "",
                "C1", 10, "C2", 20, "C3", 30,
                "E1", formulaengine.value.ErrorValue.DIV0,
                "G7", "z")
                .put("Data", "A1", 100);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            2^-1        | 0.5
            2^-2        | 0.25
            4^-0.5      | 0.5
            -2^-1       | -0.5
            2^0         | 1
            0^-1        | #DIV/0!
            0^0         | 1
            0^1         | 0
            (-8)^-1     | -0.125
            """)
    void negativeExponents(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            VLOOKUP(1;5;1)             | #VALUE!
            VLOOKUP(1;"x";1)           | #VALUE!
            VLOOKUP(1;TRUE();1;FALSE())| #VALUE!
            VLOOKUP(1;1/0;1)           | #DIV/0!
            """)
    void aLookupTableThatIsNotARangeIsAnError(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            0.1+0.2=0.3          | FALSE
            0.1+0.2>0.3          | TRUE
            0.1+0.2<=0.3         | FALSE
            (0.1+0.2)-0.3=0      | FALSE
            0.5+0.25=0.75        | TRUE
            1/3*3=1              | TRUE
            """)
    void equalityOnNumbersIsExactNotApproximate(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            MOD(1;0.1)                 | 0
            MOD(0;5)                   | 0
            MOD(-7;3)                  | 2
            MOD(7;-3)                  | -2
            MOD(5.5;2)                 | 1.5
            MOD(-5.5;2)                | 0.5
            MOD(1E300;1E-300)          | #VALUE!
            MOD(7;0)                   | #DIV/0!
            """)
    void modFollowsTheDefinitionWithTheQuotientRoundedTo15Digits(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            MIN([.E1];1)               | #DIV/0!
            MAX(1;[.E1])               | #DIV/0!
            AVERAGE([.C1:.C3];[.E1])   | #DIV/0!
            MIN([.C1:.C3];[.E1:.E1])   | #DIV/0!
            MAX(1;1/0)                 | #DIV/0!
            SUM([.E1];1)               | #DIV/0!
            AVERAGE(1;[.E1])           | #DIV/0!
            """)
    void aggregatesPropagateErrorValues(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            AND([.A5:.A5])              | TRUE
            OR([.A5:.A5];FALSE())       | TRUE
            AND([.A5:.A5];[.A1])        | TRUE
            AND([.A4:.A4])              | #VALUE!
            AND([.A1:.A5])              | TRUE
            OR([.A6:.A7])               | #VALUE!
            AND([.E1];FALSE())          | #DIV/0!
            AND(FALSE();[.E1])          | #DIV/0!
            """)
    void logicalFoldsReadLogicalCellsFromRanges(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @Test
    void logicalFoldsDistinguishTrueAndFalseCells() {
        MapBook book = new MapBook().put("A1", false).put("A2", true).put("A3", 0).put("B1", true).put("B2", true);
        assertThat(EvalTestSupport.eval("AND([.A1:.A2])", book)).isEqualTo("FALSE");
        assertThat(EvalTestSupport.eval("OR([.A1:.A2])", book)).isEqualTo("TRUE");
        assertThat(EvalTestSupport.eval("OR([.A1];[.A3])", book)).isEqualTo("FALSE");
        assertThat(EvalTestSupport.eval("AND([.B1:.B2])", book)).isEqualTo("TRUE");
        assertThat(EvalTestSupport.eval("AND([.B1:.B2];[.A3])", book)).isEqualTo("FALSE");
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            IF(TRUE();;1)+1         | 1
            IF(FALSE();1;)+1        | 1
            IF(TRUE();;1)&"x"       | "0x"
            IF(TRUE();;1)           | 0
            IF(FALSE();1;)          | 0
            IF(TRUE())              | TRUE
            IF(FALSE();1)           | FALSE
            """)
    void emptyIfBranchIsZeroEvenInsideExpressions(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            1>[.A6]             | TRUE
            -1<[.A6]            | TRUE
            [.A6]=0             | TRUE
            0=[.A6]             | TRUE
            ""=[.A6]            | TRUE
            "a">[.A6]           | TRUE
            [.A6]<"a"           | TRUE
            TRUE()>[.A6]        | TRUE
            FALSE()=[.A6]       | TRUE
            [.A6]=[.A7]         | TRUE
            1<[.A6]             | FALSE
            """)
    void emptyOperandTakesTheTypeOfTheOtherSide(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @Test
    void sortedVlookupSkipsCellsOfAnotherTypeInTheKeyColumn() {
        MapBook book = new MapBook().put("A1", 1).put("A2", "x").put("A3", 3).put("A4", 5)
                .put("B1", "one").put("B2", "ex").put("B3", "three").put("B4", "five");
        assertThat(EvalTestSupport.eval("VLOOKUP(4;[.A1:.B4];2)", book)).isEqualTo("\"three\"");
        assertThat(EvalTestSupport.eval("VLOOKUP(\"y\";[.A1:.B4];2)", book)).isEqualTo("\"ex\"");
        assertThat(EvalTestSupport.eval("VLOOKUP(0;[.A1:.B4];2)", book)).isEqualTo("#N/A");
        assertThat(EvalTestSupport.eval("VLOOKUP(TRUE();[.A1:.B4];2)", book)).isEqualTo("#N/A");
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            VLOOKUP(1;5;1)               | #VALUE!
            VLOOKUP(1;"x";1)             | #VALUE!
            VLOOKUP(1;[.E1];1)           | #N/A
            VLOOKUP(1;1/0;1)             | #DIV/0!
            SUMIF([.A1:.A3];1;)          | 1
            SUMIF([.A1:.A3];">1";)       | 5
            """)
    void tableAndSumRangeOfTheWrongKind(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            DATE(1;1;1)        | -693593
            DATE(0;12;31)      | #NUM!
            DATE(0;1;1)        | #NUM!
            DATE(1;0;1)        | #NUM!
            DATE(1;1;0)        | #NUM!
            DATE(9999;12;31)   | 2958465
            DATE(9999;12;32)   | #NUM!
            DATE(10000;1;1)    | #NUM!
            """)
    void dateStaysInsideYears1To9999(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            (-8)^0.5      | #NUM!
            10^400        | #NUM!
            1E308*10      | #NUM!
            -0            | 0
            MOD(3;5)      | 3
            MOD(-3;5)     | 2
            MOD(3;-5)     | -2
            MOD(-3;-5)    | -3
            MOD(10;5)     | 0
            MOD(-10;5)    | 0
            """)
    void numericEdgeCases(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @Test
    void minusZeroIsPlainZeroAndNotNegativeZero() {
        assertThat(EvalTestSupport.value("=-0", data())).isEqualTo(new formulaengine.value.NumberValue(0.0));
        assertThat(EvalTestSupport.value("=-[.A6]", data())).isEqualTo(new formulaengine.value.NumberValue(0.0));
    }

    @Test
    void twoDimensionalRangeIntersectsOnlyWhenItContainsTheFormulaCell() {
        MapBook book = new MapBook().put("C1", 1).put("D2", 7).put("E3", 9);
        assertThat(EvalTestSupport.eval("[.C1:.E3]", book)).isEqualTo("7");        // формула в D2
        assertThat(EvalTestSupport.eval("[.A1:.B2]", book)).isEqualTo("#VALUE!");
        assertThat(EvalTestSupport.eval("[.C3:.E4]", book)).isEqualTo("#VALUE!");
    }

    @Test
    void oneDimensionalRangeIntersectsByTheMatchingCoordinateOnly() {
        MapBook book = new MapBook().put("C2", 5).put("D1", 6).put("A2", 8);
        assertThat(EvalTestSupport.eval("[.C1:.C3]", book)).isEqualTo("5");        // стовпець: береться рядок формули (2)
        assertThat(EvalTestSupport.eval("[.C3:.C4]", book)).isEqualTo("#VALUE!");
        assertThat(EvalTestSupport.eval("[.C1:.C1]", book)).isEqualTo("0");
        assertThat(EvalTestSupport.eval("[.C1:.F1]", book)).isEqualTo("6");        // рядок: береться стовпець формули (D)
        assertThat(EvalTestSupport.eval("[.A1:.B1]", book)).isEqualTo("#VALUE!");
    }

    @Test
    void sortedVlookupDoesNotLetACellOfAnotherTypeStopTheSearch() {
        MapBook book = new MapBook().put("A1", "x").put("A2", 1).put("A3", 3).put("B1", "text").put("B2", "one").put("B3", "three");
        assertThat(EvalTestSupport.eval("VLOOKUP(2;[.A1:.B3];2)", book)).isEqualTo("\"one\"");
        MapBook logical = new MapBook().put("A1", true).put("A2", 1).put("A3", 3).put("B2", "one").put("B3", "three");
        assertThat(EvalTestSupport.eval("VLOOKUP(2;[.A1:.B3];2)", logical)).isEqualTo("\"one\"");
        MapBook numbersFirst = new MapBook().put("A1", 1).put("A2", "x").put("B1", "one").put("B2", "ex");
        assertThat(EvalTestSupport.eval("VLOOKUP(\"z\";[.A1:.B2];2)", numbersFirst)).isEqualTo("\"ex\"");
    }

    @Test
    void errorCellsInTheKeyColumnAreSkippedBySortedAndExactLookup() {
        MapBook book = new MapBook().put("A1", 1).put("A2", formulaengine.value.ErrorValue.DIV0).put("A3", 3)
                .put("B1", "one").put("B2", "bad").put("B3", "three");
        assertThat(EvalTestSupport.eval("VLOOKUP(2;[.A1:.B3];2)", book)).isEqualTo("\"one\"");
        assertThat(EvalTestSupport.eval("VLOOKUP(3;[.A1:.B3];2;FALSE())", book)).isEqualTo("\"three\"");
    }

    // ---- SUMIF: умова «<>» бачить порожні клітинки діапазону умови поза використаною областю (DEV-32)

    private static MapBook otherSheetWithOneCell() {
        return new MapBook().put("Other", "A1", 1);
    }

    @Test
    void notEqualCriterionCountsEveryEmptyCellOfTheCriteriaRangeThatHasASum() {
        MapBook row = otherSheetWithOneCell().put("B1", 1).put("C1", 2).put("D1", 3);
        assertThat(EvalTestSupport.eval("SUMIF([$Other.X1:.Z1];\"<>1\";[.B1:.D1])", row)).isEqualTo("6");
        MapBook column = otherSheetWithOneCell().put("B1", 1).put("B2", 2).put("B3", 3);
        assertThat(EvalTestSupport.eval("SUMIF([$Other.X1:.X3];\"<>1\";[.B1:.B3])", column)).isEqualTo("6");
        MapBook shifted = otherSheetWithOneCell().put("C1", 1).put("D1", 2).put("E1", 3);
        assertThat(EvalTestSupport.eval("SUMIF([$Other.X1:.Z1];\"<>1\";[.C1:.E1])", shifted)).isEqualTo("6");
    }

    @Test
    void aNumericCriterionZeroDoesNotMatchAnEmptyCell() {
        MapBook book = new MapBook().put("A1", 0).put("A3", 5).put("C1", 1).put("C2", 2).put("C3", 3);
        assertThat(EvalTestSupport.eval("SUMIF([.A1:.A3];0;[.C1:.C3])", book)).isEqualTo("1");
        assertThat(EvalTestSupport.eval("SUMIF([.A1:.A3];\"=0\";[.C1:.C3])", book)).isEqualTo("1");
    }

    @Test
    void aNumericCriterionNotEqualToZeroMatchesAnEmptyCell() {
        MapBook book = new MapBook().put("A1", 0).put("A3", 5).put("C1", 1).put("C2", 2).put("C3", 3);
        assertThat(EvalTestSupport.eval("SUMIF([.A1:.A3];\"<>0\";[.C1:.C3])", book)).isEqualTo("5");
    }

    @Test
    void anEmptyTextCriterionSelectsEmptyCellsAndOnlyThem() {
        MapBook book = new MapBook().put("A1", "x").put("A3", "y").put("C1", 1).put("C2", 2).put("C3", 3);
        assertThat(EvalTestSupport.eval("SUMIF([.A1:.A3];\"\";[.C1:.C3])", book)).isEqualTo("2");
        assertThat(EvalTestSupport.eval("SUMIF([.A1:.A3];\"=\";[.C1:.C3])", book)).isEqualTo("2");
        assertThat(EvalTestSupport.eval("SUMIF([.A1:.A3];\"<>\";[.C1:.C3])", book)).isEqualTo("4");
        assertThat(EvalTestSupport.eval("SUMIF([.A1:.A3];\">\";[.C1:.C3])", book)).isEqualTo("0");
        assertThat(EvalTestSupport.eval("SUMIF([.A1:.A3];\"<>\")", new MapBook().put("A1", 5).put("A3", 6))).isEqualTo("11");
    }

    @Test
    void notEqualCriterionStopsAtTheEndOfTheCriteriaRangeEvenWhenTheSheetHoldsMoreData() {
        MapBook book = otherSheetWithOneCell().put("B1", 1).put("C1", 2).put("E1", 100).put("B3", 100);
        assertThat(EvalTestSupport.eval("SUMIF([$Other.X1:.Y1];\"<>1\";[.B1:.C1])", book)).isEqualTo("3");
        assertThat(EvalTestSupport.eval("SUMIF([$Other.X1:.X1];\"<>1\";[.B1:.C1])", book)).isEqualTo("1");
    }

    @Test
    void emptyMatchesAreOnlyCountedWhereTheCriterionAcceptsEmptyCells() {
        MapBook book = otherSheetWithOneCell().put("B1", 1).put("C1", 2).put("D1", 3);
        assertThat(EvalTestSupport.eval("SUMIF([$Other.X1:.Z1];\"=1\";[.B1:.D1])", book)).isEqualTo("0");
        assertThat(EvalTestSupport.eval("SUMIF([$Other.X1:.Z1];\">0\";[.B1:.D1])", book)).isEqualTo("0");
        assertThat(EvalTestSupport.eval("SUMIF([$Other.X1:.Z1];\"<>x\";[.B1:.D1])", book)).isEqualTo("6");
    }

    @Test
    void anErrorOrTextInTheSumAreaOfAnEmptyMatchIsHandledLikeAnyOtherMatch() {
        MapBook text = otherSheetWithOneCell().put("B1", "t").put("C1", 2);
        assertThat(EvalTestSupport.eval("SUMIF([$Other.X1:.Y1];\"<>1\";[.B1:.C1])", text)).isEqualTo("2");
        MapBook error = otherSheetWithOneCell().put("B1", 1).put("C1", formulaengine.value.ErrorValue.DIV0);
        assertThat(EvalTestSupport.eval("SUMIF([$Other.X1:.Y1];\"<>1\";[.B1:.C1])", error)).isEqualTo("#DIV/0!");
    }

    @Test
    void anEmptyMatchWhoseSumCellIsOffTheGridIsARefErrorExactlyWhenTheAreaDoesNotFit() {
        MapBook down = otherSheetWithOneCell().put("A1048574", 5);
        assertThat(EvalTestSupport.eval("SUMIF([$Other.X1:.X3];\"<>1\";[.A1048574])", down)).isEqualTo("5");
        MapBook tooLow = otherSheetWithOneCell().put("A1048575", 5);
        assertThat(EvalTestSupport.eval("SUMIF([$Other.X1:.X3];\"<>1\";[.A1048575])", tooLow)).isEqualTo("#REF!");
        MapBook right = otherSheetWithOneCell().put("XFB1", 5);
        assertThat(EvalTestSupport.eval("SUMIF([$Other.X1:.Z1];\"<>1\";[.XFB1])", right)).isEqualTo("5");
        MapBook tooRight = otherSheetWithOneCell().put("XFC1", 5);
        assertThat(EvalTestSupport.eval("SUMIF([$Other.X1:.Z1];\"<>1\";[.XFC1])", tooRight)).isEqualTo("#REF!");
    }

    @Test
    void sumIfWithTwoArgumentsOverARangeAndAnExplicitlyEmptyThirdArgumentSumsTheRangeItself() {
        MapBook book = new MapBook().put("A1", 1).put("A2", 2).put("A3", 3);
        assertThat(EvalTestSupport.eval("SUMIF([.A1:.A3];\">1\")", book)).isEqualTo("5");
        assertThat(EvalTestSupport.eval("SUMIF([.A1:.A3];\">1\";)", book)).isEqualTo("5");
        assertThat(EvalTestSupport.eval("SUMIF([.A1:.A3];\">1\";5)", book)).isEqualTo("#VALUE!");
    }

    @Test
    void sumAreaThatDoesNotFitIsOnlyAnErrorWhenSomethingWouldBeReadFromOutsideTheGrid() {
        MapBook none = otherSheetWithOneCell().put("A1048575", 5);
        assertThat(EvalTestSupport.eval("SUMIF([$Other.X1:.X3];\"=1\";[.A1048575])", none)).isEqualTo("0");
        MapBook visible = new MapBook().put("A1", 1).put("A2", 1).put("A3", 1).put("B1048575", 5);
        assertThat(EvalTestSupport.eval("SUMIF([.A1:.A3];\"<>1\";[.B1048575])", visible)).isEqualTo("0");
        assertThat(EvalTestSupport.eval("SUMIF([.A1:.A3];\"=1\";[.B1048575])", visible)).isEqualTo("#REF!");
    }

    @Test
    void sumIfPropagatesAnErrorGivenInsteadOfTheSumRange() {
        MapBook book = new MapBook().put("A1", 1);
        assertThat(EvalTestSupport.eval("SUMIF([.A1:.A1];1;1/0)", book)).isEqualTo("#DIV/0!");
        assertThat(EvalTestSupport.eval("SUMIF([.A1:.A1];1;\"x\")", book)).isEqualTo("#VALUE!");
        assertThat(EvalTestSupport.eval("SUMIF(1/0;1;[.A1])", book)).isEqualTo("#DIV/0!");
        assertThat(EvalTestSupport.eval("SUMIF(5;1;[.A1])", book)).isEqualTo("#VALUE!");
        assertThat(EvalTestSupport.eval("SUMIF([.A1];1/0;[.A1])", book)).isEqualTo("#DIV/0!");
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            DATE(1E15;1;1)        | #NUM!
            DATE(-1E15;1;1)       | #NUM!
            DATE(2000;1E18;1)     | #NUM!
            DATE(2000;1;1E15)     | #NUM!
            DATE(2000;1;-1E15)    | #NUM!
            DATE(1E30;1;1)        | #NUM!
            DATE(2000;1E30;1)     | #NUM!
            DATE(2000.9;1.9;1.9)  | 36526
            DATE(1999;13;1)       | 36526
            DATE(2000;0;1)        | 36495
            """)
    void hugeDateArgumentsAreNumErrorsAndFractionsAreTruncated(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @Test
    void modOfThreeTenthsByOneTenthIsZero() {
        // 0.3 / 0.1 у двійковій арифметиці дорівнює 2.9999999999999996; остача рахується в десятковому записі (DEV-38), як у LibreOffice
        assertThat(eval("MOD(0.3;0.1)")).isEqualTo("0");
    }

    @Test
    void aCallWithTheMaximumOfThirtyArgumentsUsesEveryArgument() {
        String thirtyOnes = String.join(";", Collections.nCopies(30, "1"));
        assertThat(eval("SUM(" + thirtyOnes + ")")).isEqualTo("30");
    }

    @Test
    void modWithTwoErrorArgumentsReturnsTheLeftOne() {
        // DEV-39: коли помилка в двох аргументах, перемагає ліва
        assertThat(eval("MOD(1/0;NOSUCH())")).isEqualTo("#DIV/0!");
    }

    // DEV-57: Логічні клітинки в діапазонах
    @Test
    void averageSkipsALogicalCellReadThroughAReference() {
        // NumberSequence (6.3.7): TRUE в A1 пропускається, тож середнє A1:A2 — це середнє однієї трійки
        assertThat(eval("AVERAGE([.A1:.A2])", MapBook.cells("A1", true, "A2", 3))).isEqualTo("3");
    }

    @Test
    void substituteChecksTheLengthOfTheReplacedTextAtTheLimitForEachInstanceRule() {
        String text = "\"x\"&REPT(\"a\";10001)&\"x\""; // 10003 символи, два входження "x"
        assertThat(eval("LEN(SUBSTITUTE(" + text + ";\"x\";REPT(\"y\";11383)))")).as("усі: 10003 + 2 × 11382 = 32767").isEqualTo("32767");
        assertThat(eval("SUBSTITUTE(" + text + ";\"x\";REPT(\"y\";11384))")).as("усі: 32769").isEqualTo("#VALUE!");
        assertThat(eval("LEN(SUBSTITUTE(" + text + ";\"x\";REPT(\"y\";22765);2))")).as("друге: 10002 + 22765 = 32767").isEqualTo("32767");
        assertThat(eval("SUBSTITUTE(" + text + ";\"x\";REPT(\"y\";22766);2)")).as("друге: 32768").isEqualTo("#VALUE!");
        assertThat(eval("LEN(SUBSTITUTE(" + text + ";\"x\";REPT(\"y\";32767);3))")).as("третього входження немає: текст без змін")
                .isEqualTo("10003");
    }

    // DEV-38: MOD
    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            MOD(3000000000000008;3)        | 2
            MOD(1000000000000001;2)        | 1
            MOD(9007199254740991;7)        | 3
            MOD(9007199254740991;-7)       | -4
            MOD(9007199254740992;7)        | 0
            MOD(1E20;3)                    | 0
            MOD(-1E20;3)                   | 0
            MOD(1E300;0.00001)             | 0
            MOD(1E308;1E-10)               | #VALUE!
            MOD(-1E308;1E-10)              | #VALUE!
            """)
    void modOfIntegersIsExactBelowTwoToThe53AndZeroForQuotientsWithoutFractionDigits(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    // DEV-59: Довжина тексту
    @Test
    void concatenationIsAnErrorOnlyWhenTheResultOutgrowsTheLimitCountingCharactersNotUtf16Units() {
        assertThat(eval("LEN(REPT(\"a\";32766)&\"b\")")).as("рівно 32767").isEqualTo("32767");
        assertThat(eval("REPT(\"a\";32767)&\"b\"")).as("32768").isEqualTo("#VALUE!");
        assertThat(eval("\"b\"&REPT(\"a\";32767)")).isEqualTo("#VALUE!");
        assertThat(eval("LEN(REPT(\"😀\";16383)&REPT(\"😀\";16384))")).as("32767 символів, 65534 одиниці UTF-16").isEqualTo("32767");
        assertThat(eval("REPT(\"😀\";16384)&REPT(\"😀\";16384)")).as("32768 символів").isEqualTo("#VALUE!");
    }

    /** Дробовий номер чи позиція округлюється вниз ДО перевірки меж: 3,5 у діапазоні з трьох клітинок — це третя. */
    @Test
    void fractionalPositionsAreRoundedDownBeforeTheRangeIsChecked() {
        MapBook book = data();
        assertThat(eval("LARGE([.A1:.A3];3.5)", book)).as("K = 3,5 це 3: найменше з трьох").isEqualTo("1");
        assertThat(eval("SMALL([.A1:.A3];3.5)", book)).isEqualTo("3");
        assertThat(eval("VLOOKUP(2;[.A1:.C3];3.9;FALSE())", book)).as("стовпець 3,9 це третій").isEqualTo("20");
        assertThat(eval("FIND(\"c\";\"abc\";3.5)")).as("початок 3,5 це 3").isEqualTo("3");
    }

    /** Тип порівняння в MATCH задає знак, а не ціла частина: 0,5 — це «найбільше не більше за ключ», а не точний пошук. */
    @Test
    void theMatchTypeIsReadByItsSignNotByItsIntegerPart() {
        MapBook book = data();
        assertThat(eval("MATCH(2.5;[.A1:.A3];0.5)", book)).isEqualTo("2");
        assertThat(eval("MATCH(2.5;[.A1:.A3];-0.5)", MapBook.cells("A1", 3, "A2", 2, "A3", 1))).as("−0,5 це «найменше не менше за ключ»").isEqualTo("1");
        assertThat(eval("MATCH(2.5;[.A1:.A3];0)", book)).isEqualTo("#N/A");
    }
}
