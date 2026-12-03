// DEV-19: VLOOKUP
package formulaengine.eval;

import static formulaengine.eval.EvalTestSupport.eval;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** U/G-тести VLOOKUP на власних таблицях: числова A1:B5, текстова D1:E3, з дублікатами G1:H4 та з пропусками J1:K4. */
class VlookupTest {

    private static MapBook book() {
        return new MapBook()
                .put("A1", 10).put("B1", "ten").put("A2", 20).put("B2", "twenty").put("A3", 30).put("B3", "thirty")
                .put("A4", 40).put("B4", "forty").put("A5", 50).put("B5", "fifty")
                .put("D1", "apple").put("E1", 1).put("D2", "Banana").put("E2", 2).put("D3", "cherry").put("E3", 3)
                .put("G1", 1).put("H1", "a").put("G2", 2).put("H2", "b").put("G3", 2).put("H3", "c").put("G4", 3).put("H4", "d")
                .put("J1", 5).put("K1", "five").put("J3", 15).put("K3", "fifteen").put("J4", "x").put("K4", "ex")
                .put("M1", false).put("N1", "no").put("M2", true).put("N2", "yes")
                .put("P1", formulaengine.value.ErrorValue.DIV0).put("Q1", "err");
    }


    // DEV-19: VLOOKUP: текст проти числа, помилки й порожні клітинки в ключовому стовпці
    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', textBlock = """
            VLOOKUP(30;[.A1:.B5];2;FALSE())         | "thirty"
            VLOOKUP(30;[.A1:.B5];2;0)             | "thirty"
            VLOOKUP(35;[.A1:.B5];2;FALSE())         | #N/A
            VLOOKUP(35;[.A1:.B5];2)               | "thirty"
            VLOOKUP(35;[.A1:.B5];2;TRUE())          | "thirty"
            VLOOKUP(5;[.A1:.B5];2)                | #N/A
            VLOOKUP(10;[.A1:.B5];2)               | "ten"
            VLOOKUP(99;[.A1:.B5];2)               | "fifty"
            VLOOKUP(50;[.A1:.B5];2)               | "fifty"
            VLOOKUP(10;[.A1:.B5];1;FALSE())         | 10
            VLOOKUP(50;[.A1:.B5];2;FALSE())         | "fifty"
            VLOOKUP(1/0;[.A1:.B5];2)                | #DIV/0!
            VLOOKUP(1;1/0;1)                        | #DIV/0!
            VLOOKUP(20;[.A1:.B5];1.9;FALSE())       | 20
            VLOOKUP(20;[.A1:.B5];"2";FALSE())       | "twenty"
            VLOOKUP(20;[.A1:.B5];3;FALSE())         | #REF!
            VLOOKUP(20;[.A1:.B5];0;FALSE())         | #VALUE!
            VLOOKUP(20;[.A1:.B5];0.5;FALSE())       | #VALUE!
            VLOOKUP(20;[.A1:.B5];"x";FALSE())       | #VALUE!
            VLOOKUP("30";[.A1:.B5];2;FALSE())       | #N/A
            VLOOKUP("30";[.A1:.B5];2)             | #N/A
            VLOOKUP(TRUE();[.A1:.B5];2;FALSE())       | #N/A
            VLOOKUP([.Z9];[.A1:.B5];2;FALSE())      | #N/A
            VLOOKUP(20;5;1)                       | #VALUE!
            VLOOKUP(20;[.A1:.B5])                 | #VALUE!
            VLOOKUP(20;[.A1:.B5];2;FALSE();1)       | #VALUE!
            VLOOKUP(20;[.A1:.B5];2;"x")           | #VALUE!
            VLOOKUP([.P1];[.A1:.B5];2)            | #DIV/0!
            VLOOKUP("BANANA";[.D1:.E3];2;FALSE())   | 2
            VLOOKUP("b";[.D1:.E3];2)              | 1
            VLOOKUP("zzz";[.D1:.E3];2)            | 3
            VLOOKUP("A";[.D1:.E3];2)              | #N/A
            VLOOKUP(2;[.G1:.H4];2;FALSE())          | "b"
            VLOOKUP(2;[.G1:.H4];2)                | "c"
            VLOOKUP(2;[.G1:.H4];2;1)              | "c"
            VLOOKUP(12;[.J1:.K4];2)               | "five"
            VLOOKUP(15;[.J1:.K4];2)               | "fifteen"
            VLOOKUP(99;[.J1:.K4];2)               | "fifteen"
            VLOOKUP(15;[.J1:.K4];2;FALSE())         | "fifteen"
            VLOOKUP(FALSE();[.M1:.N2];2;FALSE())      | "no"
            VLOOKUP(TRUE();[.M1:.N2];2)             | "yes"
            VLOOKUP(10;[.P1:.Q1];2;FALSE())         | #N/A
            VLOOKUP(10;[.A1:.B5];2;[.P1])         | #DIV/0!
            """)
    void lookup(String formula, String expected) {
        assertThat(eval(formula, book())).isEqualTo(expected);
    }

    @Test
    void searchStopsAtTheEndOfTheUsedArea() {
        MapBook book = book();
        assertThat(eval("VLOOKUP(\"nothing\";[.D:.E];2;FALSE())", book)).isEqualTo("#N/A");
        assertThat(book.rangeReads).noneSatisfy(r -> assertThat(r.bottomRight().row()).isGreaterThan(5));
    }

    // DEV-58: Порожній ключ у точному пошуку
    @Test
    void exactLookupWithAnEmptyKeyCellFindsTheEmptyTextRow() {
        // C1 порожня, A2 містить порожній текст; точний пошук читає порожній ключ як порожній текст (DEV-58); LibreOffice дає 20
        MapBook book = MapBook.cells("A1", 5, "B1", 10, "A2", "", "B2", 20);
        assertThat(eval("VLOOKUP([.C1];[.A1:.B2];2;FALSE())", book)).isEqualTo("20");
    }

    // DEV-56: VLOOKUP з номером стовпця поза таблицею
    @Test
    void aColumnIndexBeyondTheTableIsAReferenceErrorAndZeroIsAValueError() {
        MapBook book = MapBook.cells("A1", 5, "B1", 10);
        assertThat(eval("VLOOKUP(5;[.A1:.B1];3;FALSE())", book)).isEqualTo("#REF!");
        assertThat(eval("VLOOKUP(5;[.A1:.B1];0;FALSE())", book)).isEqualTo("#VALUE!");
    }
}
