package formulaengine.parser;

import static formulaengine.parser.ParserTestSupport.*;
import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.parser.Ast.Part;
import formulaengine.parser.Ast.Reference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** U-тести посилань (5.8): клітинки, діапазони, абсолютні частини, аркуші, цілі колонки й рядки. */
class ReferenceParsingTest {

    @Test
    void singleCellOnTheCurrentSheet() {
        assertThat(ast("[.A1]")).isEqualTo(cellRef(null, 1, 1));
        assertThat(ast("[.a1]")).isEqualTo(cellRef(null, 1, 1));
        assertThat(ast("[.AB12]")).isEqualTo(cellRef(null, 28, 12));
        assertThat(ast("[.XFD1048576]")).isEqualTo(cellRef(null, 16_384, 1_048_576));
    }

    @Test
    void cellRange() {
        assertThat(ast("[.A1:.B3]")).isEqualTo(new Reference(null, false, cell(1, 1), cell(2, 3)));
        assertThat(ast("[.B3:.A1]")).isEqualTo(new Reference(null, false, cell(2, 3), cell(1, 1)));
    }

    @Test
    void absoluteMarkersAreRememberedPerPart() {
        assertThat(ast("[.$A$1]")).isEqualTo(new Reference(null, false, new Part(1, true, 1, true), null));
        assertThat(ast("[.$A1]")).isEqualTo(new Reference(null, false, new Part(1, true, 1, false), null));
        assertThat(ast("[.A$1]")).isEqualTo(new Reference(null, false, new Part(1, false, 1, true), null));
        assertThat(ast("[.$A$1:.B2]")).isEqualTo(new Reference(null, false, new Part(1, true, 1, true), cell(2, 2)));
    }

    @Test
    void sheetNames() {
        assertThat(ast("[Sheet2.A1]")).isEqualTo(cellRef("Sheet2", 1, 1));
        assertThat(ast("[$Sheet2.A1]")).isEqualTo(new Reference("Sheet2", true, cell(1, 1), null));
        assertThat(ast("['My sheet'.A1]")).isEqualTo(cellRef("My sheet", 1, 1));
        assertThat(ast("['It''s'.A1]")).isEqualTo(cellRef("It's", 1, 1));
        assertThat(ast("[$'My sheet'.A1:.B2]")).isEqualTo(new Reference("My sheet", true, cell(1, 1), cell(2, 2)));
        assertThat(ast("[Лист1.A1]")).isEqualTo(cellRef("Лист1", 1, 1));
        assertThat(ast("[_a1.A1]")).isEqualTo(cellRef("_a1", 1, 1));
        assertThat(ast("['a.b'.A1]")).isEqualTo(cellRef("a.b", 1, 1));
        assertThat(ast("[' '.A1]")).as("назва аркуша з самих пробілів у лапках — назва як усяка інша").isEqualTo(cellRef(" ", 1, 1));
        assertThat(ast("['a]b'.A1]")).isEqualTo(cellRef("a]b", 1, 1));
    }

    @Test
    void wholeColumnsAndRows() {
        assertThat(ast("[.A:.C]")).isEqualTo(new Reference(null, false, new Part(1, false, null, false), new Part(3, false, null, false)));
        assertThat(ast("[.$A:.$C]")).isEqualTo(new Reference(null, false, new Part(1, true, null, false), new Part(3, true, null, false)));
        assertThat(ast("[.1:.3]")).isEqualTo(new Reference(null, false, new Part(null, false, 1, false), new Part(null, false, 3, false)));
        assertThat(ast("[.$1:.$3]")).isEqualTo(new Reference(null, false, new Part(null, false, 1, true), new Part(null, false, 3, true)));
        assertThat(ast("[Sheet2.A:.A]")).isEqualTo(new Reference("Sheet2", false, new Part(1, false, null, false), new Part(1, false, null, false)));
    }

    @Test
    void brokenReference() {
        assertThat(ast("[#REF!]")).isEqualTo(new Ast.BrokenRef());
        assertThat(ast("[#ref!]")).isEqualTo(new Ast.BrokenRef());
    }

    // DEV-08: Кінець діапазону
    @Test
    void referencesAreOperands() {
        assertThat(ast("[.A1]+[.B1]")).isEqualTo(bin(Ast.BinaryOp.ADD, cellRef(null, 1, 1), cellRef(null, 2, 1)));
        assertThat(ast("SUM([.A1:.A9];[.C1])")).isEqualTo(call("SUM",
                new Reference(null, false, cell(1, 1), cell(1, 9)), cellRef(null, 3, 1)));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            [A1]            | 3  | expected '.' after the sheet name
            [.A1            | 0  | unterminated reference
            [.A]            | 3  | single reference must be a cell
            [.1]            | 3  | single reference must be a cell
            [.A1:B2]        | 5  | expected '.' before the range end
            [.A1:Sheet2.B2] | 5  | expected '.' before the range end
            [.A1:.B]        | 7  | range ends must both be
            [.A:.2]         | 6  | range ends must both be
            [.A1:.2]        | 7  | range ends must both be
            [.XFE1]         | 5  | column out of range
            [.A1048577]     | 3  | row out of range
            [.A0]           | 3  | row out of range
            [.A1.]          | 4  | unexpected character
            [.$]            | 3  | expected a column letter or a row number
            [.A$]           | 4  | expected a row number after
            [.]             | 2  | expected a column letter or a row number
            []              | 1  | expected a sheet name or '.'
            [''.A1]         | 3  | empty sheet name
            ['abc.A1]       | 0  | unterminated reference
            [#N/A]          | 1  | expected a sheet name or '.'
            [$.A1]          | 2  | expected a sheet name
            """)
    void malformedReferences(String formula, int position, String messagePart) {
        ParseError e = error(formula);
        assertThat(e.message()).contains(messagePart);
        assertThat(e.position()).as(formula).isEqualTo(position);
    }

    @ParameterizedTest
    @ValueSource(strings = {"[.A1] [.B1]", "[.A1][.B1]", "SUM([.A1)", "[.A1]]"})
    void referencesCannotBeJuxtaposedOrUnbalanced(String formula) {
        assertThat(error(formula).kind()).isEqualTo(ParseError.Kind.SYNTAX);
        assertThat(error(formula).position()).isBetween(0, formula.length() + 1);
    }
}
