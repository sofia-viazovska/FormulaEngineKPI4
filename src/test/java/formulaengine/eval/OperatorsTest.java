// DEV-13: 0^0, 0^-1
// DEV-44: Степені
package formulaengine.eval;

import static formulaengine.eval.EvalTestSupport.eval;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** U-тести операторів і конверсій у виразах (6.3, 6.4) та посилань (неявний перетин, аркуші, цілі колонки). */
class OperatorsTest {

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

    /** Відсоток і унарний мінус зберігають знак (рецензія: без LibreOffice ці рядки нічим не перевірялися). */
    @ParameterizedTest(name = "{0} = {1} при A1 = -5")
    @CsvSource(delimiter = '|', textBlock = """
            [.A1]%        | -0.05
            -[.A1]%       | 0.05
            -5%           | -0.05
            (-5)%         | -0.05
            [.A1]%%       | -0.0005
            """)
    void percentKeepsTheSignOfItsOperand(String formula, String expected) {
        assertThat(eval(formula, MapBook.cells("A1", -5))).isEqualTo(expected);
    }

    // DEV-13: 0^0 = 1, 0^-1 = #DIV/0!
    // DEV-44: степені: від'ємна основа з дробовим степенем — #NUM!
    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            1+2*3        | 7
            -2^2         | 4
            2^3^2        | 64
            10/4         | 2.5
            1-2-3        | -4
            1/0          | #DIV/0!
            0^0          | 1
            0^-1         | #DIV/0!
            (-8)^(1/3)   | #NUM!
            10^400       | #NUM!
            50%          | 0.5
            200%%        | 0.02
            "50"%        | 0.5
            TRUE()%      | 0.01
            "x"%         | #VALUE!
            0*-1         | 0
            +"5"         | 5
            +(-5)        | -5
            +(0-3)       | -3
            -(-5)        | 5
            -"x"         | #VALUE!
            "3"+4        | 7
            "x"+1        | #VALUE!
            TRUE()+1       | 2
            ""+1         | #VALUE!
            """)
    void arithmetic(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            5&6              | "56"
            "a"&"b"          | "ab"
            1/4&""           | "0.25"
            TRUE()&""          | "TRUE"
            10000000&""      | "10000000"
            [.A6]&"x"        | "x"
            [.E1]&"x"        | #DIV/0!
            "x"&[.E1]        | #DIV/0!
            """)
    // DEV-16: Порівняння типів
    // DEV-45: Логічний тип окремий
    // DEV-46: Порівняння тексту
    void concatenation(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            1=1              | TRUE
            1<>1             | FALSE
            1<2              | TRUE
            2<=2             | TRUE
            3>2              | TRUE
            2>=3             | FALSE
            "a"="A"          | TRUE
            "a"<"B"          | TRUE
            1<"a"            | TRUE
            "a"<TRUE()         | TRUE
            "1"=1            | FALSE
            TRUE()>1000        | TRUE
            [.A6]=0          | TRUE
            [.A6]=""         | TRUE
            [.A6]=FALSE()      | TRUE
            [.A6]<1          | TRUE
            [.E1]=1          | #DIV/0!
            1=[.E1]          | #DIV/0!
            """)
    // DEV-47: = і <= на числах; імена аркушів
    void comparison(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            [.E1]+"x"        | #DIV/0!
            "x"+[.E1]        | #VALUE!
            [.E1]+1          | #DIV/0!
            1+[.E1]          | #DIV/0!
            -[.E1]           | #DIV/0!
            [.E1]%           | #DIV/0!
            """)
    void errorsPropagateLeftFirst(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            [.A2]              | 2
            [.B1]              | "apple"
            [.A5]              | TRUE
            [.A6]              | 0
            [.Z99]             | 0
            [$Data.A1]         | 100
            [$Nope.A1]         | #REF!
            [$Nope.A1:.B2]     | #REF!
            [#REF!]            | #REF!
            [#REF!]+1          | #REF!
            [$Data.A1]+[.A1]   | 101
            """)
    void references(String formula, String expected) {
        assertThat(eval(formula, data())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} з {1} = {2}")
    @CsvSource(delimiter = '|', textBlock = """
            [.A1:.A3]   | D2  | 2
            [.A1:.A3]   | D3  | 3
            [.A1:.A3]   | D9  | #VALUE!
            [.A1:.C1]   | B5  | "apple"
            [.A1:.C1]   | D2  | #VALUE!
            [.A1:.C3]   | B2  | "Banana"
            [.A1:.C3]   | D2  | #VALUE!
            [.A:.A]     | D2  | 2
            [.2:.2]     | C9  | 20
            [.A2:.A4]   | D1  | #VALUE!
            [.A2:.A4]   | D2  | 2
            [.A2:.A4]   | D4  | "4"
            [.A2:.A4]   | D5  | #VALUE!
            [.B1:.C1]   | A9  | #VALUE!
            [.B1:.C1]   | B9  | "apple"
            [.B1:.C1]   | C9  | 10
            [.B1:.C1]   | D9  | #VALUE!
            [.A1:.C3]   | A1  | 1
            [.A1:.C3]   | C3  | 30
            [.A1:.C3]   | A4  | #VALUE!
            [.A1:.C3]   | D3  | #VALUE!
            """)
    // DEV-15: Неявний перетин
    void implicitIntersection(String formula, String origin, String expected) {
        assertThat(EvalTestSupport.show(EvalTestSupport.value(formula, data(), origin))).isEqualTo(expected);
    }

    @Test
    void wholeColumnsAndRowsAreClippedToTheUsedArea() {
        MapBook book = data();
        assertThat(EvalTestSupport.show(EvalTestSupport.value("SUM([.A:.A])", book))).isEqualTo("6");
        assertThat(EvalTestSupport.show(EvalTestSupport.value("COUNT([.A:.C])", book))).isEqualTo("7");
        assertThat(EvalTestSupport.show(EvalTestSupport.value("SUM([.3:.3])", book))).isEqualTo("33");
        // Читач ніколи не отримує діапазон, більший за використану область (G7).
        assertThat(book.rangeReads).isNotEmpty().allSatisfy(range -> {
            assertThat(range.bottomRight().row()).isLessThanOrEqualTo(7);
            assertThat(range.bottomRight().column()).isLessThanOrEqualTo(7);
        });
    }

    @Test
    void rangeOutsideTheUsedAreaIsEmpty() {
        MapBook book = data();
        assertThat(EvalTestSupport.show(EvalTestSupport.value("SUM([.K10:.M20])", book))).isEqualTo("0");
        assertThat(book.rangeReads).isEmpty();
    }

    @Test
    void emptyResultOfAFormulaIsZero() {
        assertThat(EvalTestSupport.value("[.A6]", data())).isEqualTo(new formulaengine.value.NumberValue(0));
    }

    @Test
    void referenceToAnotherSheetUsesThatSheetsExtent() {
        MapBook book = data();
        assertThat(EvalTestSupport.show(EvalTestSupport.value("SUM([$Data.A:.A])", book))).isEqualTo("100");
    }
}
