package formulaengine.differential;

import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.differential.LibreOffice.Observed;
import formulaengine.value.ErrorValue;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Класифікатор розбіжностей сам має бути перевіреним: правило, що прощає все підряд, нічого не доводить. */
class KnownDivergencesTest {

    private static DifferentialTest.Mismatch mismatch(String formula, ErrorValue ours, String theirs) {
        Scenario random = new Scenario("R", Map.of("A1", "5"), List.of(formula));
        return new DifferentialTest.Mismatch(random, "E1", formula, ours, new Observed.Error(theirs));
    }

    // DEV-39: Кілька помилок у аргументах
    @Test
    void theOrderOfErrorsRuleAcceptsAnErrorThatComesFromTheDivisor() {
        // MOD(1/0; SQRT(-1)): ми віддаємо помилку першого аргументу, LibreOffice — дільника
        var m = mismatch("=MOD(1/0;SQRT(-1))", ErrorValue.DIV0, "#VALUE!"); // помилка LibreOffice не збігається з помилкою дільника
        assertThat(KnownDivergences.divisorErrorEqualsTheirs(m, m.formula())).isFalse();
        var divisorFirst = mismatch("=MOD(1/0;SQRT(-1))", ErrorValue.DIV0, "#NUM!");
        assertThat(KnownDivergences.divisorErrorEqualsTheirs(divisorFirst, divisorFirst.formula())).isTrue();
        assertThat(KnownDivergences.explain(divisorFirst)).contains("DEV-39");
    }

    // DEV-39: Кілька помилок у аргументах
    @Test
    void anErrorThatDoesNotComeFromTheDivisorIsNotExplainedByTheOrderOfErrors() {
        // у формули одне джерело помилки (дільник нуль): навіть якщо рушій помилився, правило не має це прощати
        var wrong = mismatch("=MOD(1;0)", ErrorValue.REF, "#DIV/0!");
        // дільник 0 справді дає #DIV/0!, але перший аргумент 1 не помилка, тож наш #REF! не пояснюється порядком перевірок
        assertThat(KnownDivergences.divisorErrorEqualsTheirs(wrong, wrong.formula())).isFalse();
        assertThat(KnownDivergences.explain(wrong)).isEmpty();
        var unrelated = mismatch("=MOD(1;2)", ErrorValue.REF, "#DIV/0!");
        assertThat(KnownDivergences.divisorErrorEqualsTheirs(unrelated, unrelated.formula())).isFalse();
        assertThat(KnownDivergences.explain(unrelated)).isEmpty();
    }

    @Test
    void theSecondArgumentIsFoundAcrossNestingAndQuotes() {
        assertThat(KnownDivergences.secondArgument("1;2)", 0)).isEqualTo("2");
        assertThat(KnownDivergences.secondArgument("F(1;2);G(\";\";3))", 0)).isEqualTo("G(\";\";3)");
        assertThat(KnownDivergences.secondArgument("1)", 0)).isNull();
    }
}
