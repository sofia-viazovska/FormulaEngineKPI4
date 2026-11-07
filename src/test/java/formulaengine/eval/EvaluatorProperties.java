package formulaengine.eval;

import static formulaengine.eval.EvalTestSupport.PARSER;
import static formulaengine.eval.EvalTestSupport.eval;
import static formulaengine.eval.EvalTestSupport.show;
import static formulaengine.eval.EvalTestSupport.value;
import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.parser.ParseResult;
import formulaengine.ref.CellAddress;
import formulaengine.value.ErrorValue;
import formulaengine.value.NumberValue;
import formulaengine.value.Value;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;

/** P-тести обчислювача: алгебраїчні властивості функцій з незалежним оракулом і фаззинг на випадкових формулах. */
class EvaluatorProperties {

    private static String csv(List<Integer> numbers) {
        return numbers.stream().map(String::valueOf).collect(Collectors.joining(";"));
    }

    @Property
    void sumIsOrderIndependentAndMatchesTheOracle(@ForAll @Size(min = 1, max = 20) List<@IntRange(min = -1000, max = 1000) Integer> numbers) {
        long expected = numbers.stream().mapToLong(i -> i).sum();
        List<Integer> shuffled = new ArrayList<>(numbers);
        Collections.reverse(shuffled);
        assertThat(eval("SUM(" + csv(numbers) + ")", new MapBook())).isEqualTo(String.valueOf(expected));
        assertThat(eval("SUM(" + csv(shuffled) + ")", new MapBook())).isEqualTo(String.valueOf(expected));
    }

    @Property
    void minAverageMaxAreOrdered(@ForAll @Size(min = 1, max = 20) List<@IntRange(min = -1000, max = 1000) Integer> numbers) {
        MapBook book = new MapBook();
        double min = number(eval("MIN(" + csv(numbers) + ")", book));
        double avg = number(eval("AVERAGE(" + csv(numbers) + ")", book));
        double max = number(eval("MAX(" + csv(numbers) + ")", book));
        assertThat(min).isLessThanOrEqualTo(avg);
        assertThat(avg).isLessThanOrEqualTo(max);
        assertThat(number(eval("COUNT(" + csv(numbers) + ")", book))).isEqualTo(numbers.size());
    }

    @Property
    void modSatisfiesTheDivisionIdentityWithTheSignOfTheDivisor(
            @ForAll @IntRange(min = -500, max = 500) int a, @ForAll @IntRange(min = -50, max = 50) int b) {
        MapBook book = new MapBook();
        if (b == 0) {
            assertThat(eval("MOD(" + a + ";0)", book)).isEqualTo("#DIV/0!");
            return;
        }
        double r = number(eval("MOD(" + a + ";" + b + ")", book));
        assertThat(Math.abs(r)).isLessThan(Math.abs(b));
        assertThat(r == 0 || (r < 0) == (b < 0)).isTrue();
        assertThat((a - r) % b).isZero();
    }

    @Property
    void roundIsIdempotentAndStaysWithinHalfAStep(
            @ForAll @IntRange(min = -1_000_000, max = 1_000_000) int thousandths, @ForAll @IntRange(min = 0, max = 4) int digits) {
        MapBook book = new MapBook();
        String x = String.valueOf(thousandths / 1000.0);
        double once = number(eval("ROUND(" + x + ";" + digits + ")", book));
        double twice = number(eval("ROUND(" + once + ";" + digits + ")", book));
        assertThat(twice).isEqualTo(once);
        assertThat(Math.abs(once - thousandths / 1000.0)).isLessThanOrEqualTo(0.5 * Math.pow(10, -digits) + 1e-9);
    }

    @Property
    void leftThenLenIsTheMinimumOfLengthAndTextLength(
            @ForAll @net.jqwik.api.constraints.StringLength(max = 25) String text, @ForAll @IntRange(min = 0, max = 30) int n) {
        String literal = "\"" + text.replace("\"", "\"\"") + "\"";
        long codePoints = text.codePointCount(0, text.length());
        assertThat(eval("LEN(LEFT(" + literal + ";" + n + "))", new MapBook())).isEqualTo(String.valueOf(Math.min(n, codePoints)));
        assertThat(eval("LEN(" + literal + ")", new MapBook())).isEqualTo(String.valueOf(codePoints));
    }

    @Property
    void dateMatchesJavaTimeAndDaysCarryOver(
            @ForAll @IntRange(min = 1, max = 9998) int year, @ForAll @IntRange(min = 1, max = 12) int month,
            @ForAll @IntRange(min = 1, max = 28) int day) {
        long serial = LocalDate.of(year, month, day).toEpochDay() + 25569;
        MapBook book = new MapBook();
        assertThat(eval("DATE(" + year + ";" + month + ";" + day + ")", book)).isEqualTo(String.valueOf(serial));
        assertThat(eval("DATE(" + year + ";" + month + ";" + (day + 1) + ")", book)).isEqualTo(String.valueOf(serial + 1));
        assertThat(eval("DATE(" + year + ";" + (month + 12) + ";" + day + ")", book))
                .isEqualTo(String.valueOf(LocalDate.of(year + 1, month, day).toEpochDay() + 25569));
    }

    @Property
    void comparisonIsATotalOrderOnMixedTypes(@ForAll("literals") String a, @ForAll("literals") String b) {
        MapBook book = new MapBook();
        String lt = eval(a + "<" + b, book);
        String eq = eval(a + "=" + b, book);
        String gt = eval(a + ">" + b, book);
        assertThat(List.of(lt, eq, gt).stream().filter("TRUE"::equals).count()).isEqualTo(1);
        assertThat(eval(a + "<>" + b, book)).isEqualTo(eq.equals("TRUE") ? "FALSE" : "TRUE");
        assertThat(eval(a + "<=" + b, book)).isEqualTo(gt.equals("TRUE") ? "FALSE" : "TRUE");
        assertThat(eval(a + ">=" + b, book)).isEqualTo(lt.equals("TRUE") ? "FALSE" : "TRUE");
        assertThat(eval(b + "=" + a, book)).isEqualTo(eq);
    }

    @net.jqwik.api.Provide
    Arbitrary<String> literals() {
        return Arbitraries.oneOf(
                Arbitraries.integers().between(-5, 5).map(String::valueOf),
                Arbitraries.of("\"a\"", "\"B\"", "\"b\"", "\"\"", "\"10\""),
                Arbitraries.of("TRUE()", "FALSE()"));
    }

    // ---- R-02: фаззинг обчислювача випадковими формулами

    private static final List<String> FUNCTIONS = List.of("SUM", "AVERAGE", "MIN", "MAX", "COUNT", "SUMIF", "ABS", "ROUND",
            "MOD", "IF", "AND", "OR", "ISERROR", "ISBLANK", "LEFT", "LEN", "VLOOKUP", "DATE", "TRUE", "FALSE", "NOSUCH");

    private static Arbitrary<String> formulas() {
        Arbitrary<String> atoms = Arbitraries.of("0", "1", "2.5", "-3", "1E308", "\"\"", "\"abc\"", "\"10\"", "\"TRUE\"",
                "[.A1]", "[.A6]", "[.E1]", "[.A1:.A3]", "[.B1:.C3]", "[.A:.A]", "[.2:.2]", "[$Data.A1]", "[$No.A1]", "[#REF!]",
                "TRUE()", "FALSE()", "");
        return Arbitraries.recursive(() -> atoms, inner -> Arbitraries.oneOf(
                Combinators.combine(Arbitraries.of(FUNCTIONS), inner.list().ofMaxSize(4))
                        .as((name, args) -> name + "(" + String.join(";", args) + ")"),
                Combinators.combine(inner, Arbitraries.of("+", "-", "*", "/", "^", "&", "=", "<>", "<", ">=", ">", "<="), inner)
                        .as((l, op, r) -> (l.isEmpty() ? "1" : "(" + l + ")") + op + (r.isEmpty() ? "2" : "(" + r + ")"))), 1, 3);
    }

    @Property(tries = 3000)
    void randomFormulasNeverThrowAndAreDeterministic(@ForAll("fuzzFormulas") String formula) {
        ParseResult parsed = PARSER.parse(formula);
        if (!(parsed instanceof ParseResult.Success success)) {
            return;
        }
        MapBook book = MapBook.standard();
        Value first = EvalTestSupport.EVALUATOR.evaluate(success.ast(), CellAddress.of("D2"), book);
        Value second = EvalTestSupport.EVALUATOR.evaluate(success.ast(), CellAddress.of("D2"), book);
        assertThat(second).isEqualTo(first);
        assertThat(first).isNotNull();
        assertThat(show(first)).isNotEqualTo("<empty>");
        if (first instanceof NumberValue n) {
            assertThat(Double.isFinite(n.value())).isTrue();
        }
    }

    @net.jqwik.api.Provide
    Arbitrary<String> fuzzFormulas() {
        return formulas();
    }

    @Property
    void errorInAnArgumentNeverHidesBehindAnAggregate(@ForAll @IntRange(min = 0, max = 5) int position) {
        List<String> args = new ArrayList<>(List.of("1", "2", "3", "4", "5", "6"));
        args.add(position, "[.E1]");
        assertThat(eval("SUM(" + String.join(";", args) + ")", MapBook.standard())).isEqualTo(ErrorValue.DIV0.code().literal());
    }

    private static double number(String shown) {
        return Double.parseDouble(shown);
    }
}
