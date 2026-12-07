package formulaengine.eval;

import static formulaengine.eval.EvalTestSupport.show;
import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.workbook.Sheet;
import formulaengine.workbook.Workbook;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Далекі межі: числа порядку 1E10, 2^53, 2^63 і найбільшого цілого, усі чотири кути сітки (A1, XFD1, A1048576,
 * XFD1048576), останній рядок і останній стовпець у діапазонах. Очікування збігаються з LibreOffice 26.8.3.1
 * (ті самі формули є в підібраному диференційному корпусі, де розбіжностей немає).
 */
class FarEdgeBoundaryTest {

    private static Sheet sheet;

    @BeforeAll
    static void grid() {
        Workbook book = new Workbook();
        sheet = book.addSheet("S");
        for (int row = 1; row <= 6; row++) {
            sheet.setCell("A" + row, String.valueOf(row));
        }
        sheet.setCell("C1", "10");
        sheet.setCell("XFC1", "1");
        sheet.setCell("XFD1", "3");
        sheet.setCell("A1048576", "5");
        sheet.setCell("XFD1048576", "7");
    }

    private static String evalOnGrid(String formula) {
        sheet.setCell("E1", "=" + formula);
        return show(sheet.getValue("E1"));
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            1E10+1                            | 10000000001
            1E10*1E10                         | 100000000000000000000
            9007199254740992+1                | 9007199254740992
            9007199254740991+2                | 9007199254740992
            2^63                              | 9223372036854776000
            9223372036854775807+0             | 9223372036854776000
            INT(9223372036854775807)          | 9223372036854776000
            ROUND(9223372036854775807;0)      | 9223372036854776000
            ROUND(1E10+0.5;0)                 | 10000000001
            SQRT(1E10)                        | 100000
            MAX(9223372036854775807;9223372036854775806) | 9223372036854776000
            SUM(9007199254740992;1;1)         | 9007199254740992
            SUM(1;9007199254740992;1)         | 9007199254740992
            PRODUCT(2^32;2^32;2^31)           | 3.961408125713217E28
            INT(9223372036854775807)=2^63     | TRUE
            9223372036854775807=9223372036854775808 | TRUE
            2^53+1=2^53                       | TRUE
            2^53-1=2^53                       | FALSE
            """)
    // DEV-66: арифметика в double без «очищення» результату
    void bigNumbersKeepDoublePrecision(String formula, String expected) {
        assertThat(evalOnGrid(formula)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            MOD(9223372036854775807;2)     | 0
            MOD(9223372036854775808;2)     | 0
            MOD(-9223372036854775808;3)    | 0
            MOD(2^63;7)                    | 0
            MOD(2^53;3)                    | 0
            MOD(2^53+2;3)                  | 0
            MOD(1E10+1;7)                  | 5
            MOD(-1E10;7)                   | 3
            MOD(7;2^63)                    | 7
            LEN(1E10)                      | 11
            LEFT(1E10;3)                   | "100"
            LEFT("hello";9223372036854775807)  | #VALUE!
            REPT("a";2147483648)           | #VALUE!
            FIND("a";"abc";2147483648)     | #VALUE!
            LEN(REPT("ab";16383))          | 32766
            """)
    // DEV-38: MOD над 15 цифрами; DEV-74: лічильники понад 2^31−1
    void integerArgumentsAroundTheLimits(String formula, String expected) {
        assertThat(evalOnGrid(formula)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            [.A1]+[.XFD1048576]                        | 8
            [.XFD1048576]                              | 7
            [.XFD1]+1                                  | 4
            [.A1048576]+1                              | 6
            SUM([.XFD1:.XFD1048576])                   | 10
            COUNTA([.XFD1:.XFD1048576])                | 2
            COUNTA([.A1048576:.XFD1048576])            | 2
            INDEX([.XFC1:.XFD1048576];1048576;2)       | 7
            INDEX([.XFC1:.XFD1048576];1048577;1)       | #REF!
            INDEX([.XFC1:.XFD1048576];1;3)             | #REF!
            MATCH(7;[.XFD1:.XFD1048576];0)             | 1048576
            VLOOKUP(1;[.XFC1:.XFD2];2;0)               | 3
            SUMIF([.A1:.A6];1;[.A1048570:.A1048576])   | 0
            SUMIF([.A1:.A6];">0";[.A1048571:.A1048576]) | 5
            COUNTIF([.XFC1:.XFD1048576];1)             | 1
            """)
    // DEV-14: діапазон обрізається до використаної області, а результат від цього не залежить
    void allFourCornersOfTheGridAndTheLastRowAndColumn(String formula, String expected) {
        assertThat(evalOnGrid(formula)).isEqualTo(expected);
    }
}
