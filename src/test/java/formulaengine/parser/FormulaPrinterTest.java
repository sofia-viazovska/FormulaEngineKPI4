package formulaengine.parser;

import static formulaengine.parser.ParserTestSupport.*;
import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.parser.Ast.BinaryOp;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FormulaPrinterTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            1+2*3             | 1+2*3
            (1+2)*3           | (1+2)*3
            1+(2*3)           | 1+2*3
            (1+2)+3           | 1+2+3
            1+(2+3)           | 1+(2+3)
            1-(2-3)           | 1-(2-3)
            (1-2)-3           | 1-2-3
            2^3^2             | 2^3^2
            2^(3^2)           | 2^(3^2)
            -2^2              | -2^2
            -(2^2)            | -(2^2)
            (-2)^2            | -2^2
            -5%               | -5%
            -(5%)             | -(5%)
            (1+2)%            | (1+2)%
            2^3%              | 2^3%
            (2^3)%            | (2^3)%
            5%%               | 5%%
            (5%)%             | 5%%
            -5%%              | -5%%
            2*-3              | 2*-3
            1--1              | 1--1
            --1               | --1
            +-1               | +-1
            1&2+3             | 1&2+3
            (1&2)+3           | (1&2)+3
            1<2=3             | 1<2=3
            1<(2=3)           | 1<(2=3)
            ((1))             | 1
            .5                | 0.5
            1E3               | 1000
            0.00000001        | 1E-8
            1E21              | 1E21
            sum( 1 ; 2 )      | SUM(1;2)
            if(1;;3)          | IF(1;;3)
            f(;)              | F(;)
            true()            | TRUE()
            [.a1]             | [.A1]
            [.$a$1:.b2]       | [.$A$1:.B2]
            [Sheet1.A1]       | [Sheet1.A1]
            [$Sheet1.A:.A]    | [$Sheet1.A:.A]
            [.1:.3]           | [.1:.3]
            ['My sheet'.A1]   | ['My sheet'.A1]
            ['It''s'.A1]      | ['It''s'.A1]
            ['Sheet1'.A1]     | [Sheet1.A1]
            ['a.b'.A1]        | ['a.b'.A1]
            ['-a'.A1]         | ['-a'.A1]
            ['+'.A1]          | ['+'.A1]
            [_a1.A1]          | [_a1.A1]
            [#REF!]           | [#REF!]
            """)
    void printsCanonicalForm(String input, String expected) {
        assertThat(PARSER.print(ast(input))).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            "a"       | "a"
            ""        | ""
            "a""b"    | "a""b"
            """)
    void printsStringsWithDoubledQuotes(String input, String expected) {
        assertThat(PARSER.print(ast(input))).isEqualTo(expected);
    }

    @org.junit.jupiter.api.Test
    void printsIntroAccordingToTheForceFlag() {
        assertThat(PARSER.print(((ParseResult.Success) PARSER.parse("1+2")).formula())).isEqualTo("=1+2");
        assertThat(PARSER.print(((ParseResult.Success) PARSER.parse("==1+2")).formula())).isEqualTo("==1+2");
    }

    @org.junit.jupiter.api.Test
    void printsTreesThatWereBuiltByHandWithRequiredParentheses() {
        Ast sum = bin(BinaryOp.ADD, num(1), num(2));
        assertThat(PARSER.print(bin(BinaryOp.MUL, sum, num(3)))).isEqualTo("(1+2)*3");
        assertThat(PARSER.print(neg(pct(num(1))))).isEqualTo("-(1%)");
        assertThat(PARSER.print(pct(sum))).isEqualTo("(1+2)%");
        assertThat(PARSER.print(pct(pct(num(5))))).isEqualTo("5%%");
    }
}
