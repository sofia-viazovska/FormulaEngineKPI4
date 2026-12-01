package formulaengine.parser;

import static formulaengine.parser.ParserTestSupport.PARSER;
import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.parser.Ast.BinaryOp;
import formulaengine.parser.Ast.Part;
import formulaengine.parser.Ast.Reference;
import formulaengine.parser.Ast.UnaryOp;
import formulaengine.ref.CellAddress;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Assume;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;

/** P-01, P-02, R-фаззинг: раундтріп парсера й відсутність нетипізованих винятків. Дерева генеруються напряму. */
class ParserProperties {

    private static final String SYNTAX_ALPHABET = "0123456789.eE+-*/^&%=<>()[];\"' $:#ABCSUMIFXYZ_!~,{}\t\n";

    // ---- генератори

    @Provide
    Arbitrary<Ast> expressions() {
        return expression(3);
    }

    @Provide
    Arbitrary<String> syntaxSoup() {
        return Arbitraries.strings().withChars(SYNTAX_ALPHABET).ofMaxLength(40);
    }

    @Provide
    Arbitrary<String> anyText() {
        return Arbitraries.strings().all().ofMaxLength(30);
    }

    private Arbitrary<Ast> expression(int depth) {
        Arbitrary<Ast> leaf = Arbitraries.oneOf(numbers(), texts(), references(), Arbitraries.just(new Ast.BrokenRef()));
        if (depth == 0) {
            return leaf;
        }
        Arbitrary<Ast> sub = Arbitraries.lazy(() -> expression(depth - 1));
        Arbitrary<Ast> unary = Combinators.combine(Arbitraries.of(UnaryOp.values()), sub).as(Ast.Unary::new);
        Arbitrary<Ast> percent = sub.map(Ast.Percent::new);
        Arbitrary<Ast> binary = Combinators.combine(Arbitraries.of(BinaryOp.values()), sub, sub).as(Ast.Binary::new);
        Arbitrary<Ast> argument = Arbitraries.oneOf(sub, Arbitraries.just(new Ast.EmptyArg()));
        Arbitrary<Ast> call = Combinators.combine(
                        Arbitraries.strings().withCharRange('A', 'Z').ofMinLength(1).ofMaxLength(5),
                        argument.list().ofMaxSize(4).filter(args -> !(args.size() == 1 && args.get(0) instanceof Ast.EmptyArg)))
                .as(Ast.Call::new);
        return Arbitraries.frequencyOf(
                Tuple.of(3, leaf), Tuple.of(1, unary), Tuple.of(1, percent), Tuple.of(3, binary), Tuple.of(2, call));
    }

    private Arbitrary<Ast> numbers() {
        return Arbitraries.oneOf(
                        Arbitraries.doubles().filter(d -> !d.isNaN() && !d.isInfinite()).map(Math::abs),
                        Arbitraries.integers().between(0, 1000).map(Integer::doubleValue),
                        Arbitraries.doubles().between(0, 1))
                .map(Ast.NumberLit::new);
    }

    private Arbitrary<Ast> texts() {
        return Arbitraries.strings().withChars("\"'[]();=ab 1é").ofMaxLength(6).map(Ast.TextLit::new);
    }

    private Arbitrary<Ast> references() {
        Arbitrary<String> sheets = Arbitraries.of("Sheet1", "My sheet", "it's", "a.b", "Лист1", "_x", "1").injectNull(0.4);
        Arbitrary<Boolean> flags = Arbitraries.of(true, false);
        Arbitrary<Integer> columns = Arbitraries.integers().between(1, CellAddress.MAX_COLUMN);
        Arbitrary<Integer> rows = Arbitraries.integers().between(1, CellAddress.MAX_ROW);
        Arbitrary<Part> cells = Combinators.combine(columns, flags, rows, flags).as(Part::new);
        Arbitrary<Part> wholeColumns = Combinators.combine(columns, flags).as((c, a) -> new Part(c, a, null, false));
        Arbitrary<Part> wholeRows = Combinators.combine(rows, flags).as((r, a) -> new Part(null, false, r, a));

        Arbitrary<Ast> single = Combinators.combine(sheets, flags, cells)
                .as((sheet, abs, part) -> (Ast) new Reference(sheet, sheet != null && abs, part, null));
        Arbitrary<Ast> cellRange = range(sheets, flags, cells);
        Arbitrary<Ast> columnRange = range(sheets, flags, wholeColumns);
        Arbitrary<Ast> rowRange = range(sheets, flags, wholeRows);
        return Arbitraries.oneOf(single, cellRange, columnRange, rowRange);
    }

    private Arbitrary<Ast> range(Arbitrary<String> sheets, Arbitrary<Boolean> flags, Arbitrary<Part> parts) {
        return Combinators.combine(sheets, flags, parts, parts)
                .as((sheet, abs, from, to) -> (Ast) new Reference(sheet, sheet != null && abs, from, to));
    }

    private static ParseResult.Success success(Ast ast, boolean forced) {
        return new ParseResult.Success(ast, forced);
    }

    // ---- властивості

    /** P-01: для будь-якого дерева {@code parse(print(x)) == x}, разом із прапорцем {@code ==}. */
    @Property(tries = 2000)
    void printThenParseRoundTrips(@ForAll("expressions") Ast ast, @ForAll boolean forced) {
        String printed = PARSER.print(success(ast, forced).formula());
        Assume.that(printed.length() <= FormulaLimits.MAX_FORMULA_LENGTH);
        assertThat(PARSER.parse(printed)).isEqualTo(success(ast, forced));
    }

    /** P-01б: канонічний запис стабільний — друк не залежить від того, як формулу було написано. */
    @Property(tries = 2000)
    void printingIsIdempotent(@ForAll("expressions") Ast ast) {
        String once = PARSER.print(ast);
        Assume.that(once.length() <= FormulaLimits.MAX_FORMULA_LENGTH);
        Ast reparsed = ((ParseResult.Success) PARSER.parse(once)).ast();
        assertThat(PARSER.print(reparsed)).isEqualTo(once);
    }

    /** P-02: на «синтаксичному смітті» парсер повертає типізований результат, а якщо формула прийнята — вона стабільна. */
    @Property(tries = 5000)
    void syntaxSoupNeverThrowsAndAcceptedFormulasAreStable(@ForAll("syntaxSoup") String input) {
        assertTypedAndStable(input);
    }

    @Property(tries = 2000)
    void arbitraryUnicodeNeverThrows(@ForAll("anyText") String input) {
        assertTypedAndStable(input);
        assertTypedAndStable("=" + input);
    }

    /** Мутації коректної формули (видалення, вставка, підміна символу) — найкорисніший вхід для парсера. */
    @Property(tries = 3000)
    void mutatedValidFormulasNeverThrow(@ForAll("expressions") Ast ast,
                                        @ForAll("syntaxSoup") String noise,
                                        @ForAll @net.jqwik.api.constraints.IntRange(min = 0, max = 2) int kind,
                                        @ForAll @net.jqwik.api.constraints.IntRange(min = 0, max = 1000) int at) {
        String valid = "=" + PARSER.print(ast);
        int i = valid.isEmpty() ? 0 : at % (valid.length() + 1);
        String piece = noise.isEmpty() ? "(" : noise.substring(0, 1);
        String mutated = switch (kind) {
            case 0 -> i < valid.length() ? valid.substring(0, i) + valid.substring(i + 1) : valid;
            case 1 -> valid.substring(0, i) + piece + valid.substring(i);
            default -> i < valid.length() ? valid.substring(0, i) + piece + valid.substring(i + 1) : valid;
        };
        assertTypedAndStable(mutated);
    }

    private static void assertTypedAndStable(String input) {
        ParseResult result = PARSER.parse(input);
        switch (result) {
            case ParseResult.Failure f -> {
                assertThat(f.error().position()).isBetween(0, input.length());
                assertThat(f.error().message()).isNotBlank();
            }
            case ParseResult.Success s -> {
                String canonical = PARSER.print(s.formula());
                assertThat(PARSER.parse(canonical)).isEqualTo(s);
                assertThat(PARSER.print(((ParseResult.Success) PARSER.parse(canonical)).formula())).isEqualTo(canonical);
            }
        }
    }
}
