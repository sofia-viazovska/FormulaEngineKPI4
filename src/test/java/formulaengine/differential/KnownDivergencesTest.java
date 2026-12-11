package formulaengine.differential;

import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.differential.LibreOffice.Observed;
import formulaengine.value.ErrorValue;
import formulaengine.value.NumberValue;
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

    // DEV-46: оператор у рядку-критерії чи далеко від UPPER/LOWER не робить розбіжність поясненою (R10, знахідка 2)
    @Test
    void theCaseRuleNeedsAnUpperOrLowerCallThatIsAnOperandOfAComparison() {
        assertThat(KnownDivergences.comparesCaseFoldedText("=UPPER([.A1])=\"X\"")).isTrue();
        assertThat(KnownDivergences.comparesCaseFoldedText("=\"x\"<>LOWER([.A1])")).isTrue();
        assertThat(KnownDivergences.comparesCaseFoldedText("=AND(ISBLANK([.A1]);COUNTIF([.A1:.A2];\">1\")>0;LEN(UPPER(\"x\"))>0)")).isFalse();
        assertThat(KnownDivergences.comparesCaseFoldedText("=IF(UPPER(\"a=b\");1;2)")).isFalse();
        var probe = new DifferentialTest.Mismatch(new Scenario("R", Map.of("A1", "5"), List.of("=AND(ISBLANK([.A1]);COUNTIF([.A1:.A2];\">1\")>0;LEN(UPPER(\"x\"))>0)")),
                "E1", "=AND(ISBLANK([.A1]);COUNTIF([.A1:.A2];\">1\")>0;LEN(UPPER(\"x\"))>0)",
                formulaengine.value.LogicalValue.TRUE, new Observed.Bool(0));
        assertThat(KnownDivergences.explain(probe)).isEmpty();
    }

    // DEV-36: пара кодів прощається лише формулі, що має функцію, здатну її породити (R10, знахідка 2)
    @Test
    void theInternalCodeRuleForgivesAPairOnlyWhenTheFormulaHasAFunctionThatCanRaiseIt() {
        assertThat(KnownDivergences.explain(mismatch("=SUM(1;2)", ErrorValue.NUM, "Err:502"))).isEmpty();
        assertThat(KnownDivergences.explain(mismatch("=SUM(1;2)", ErrorValue.DIV0, "Err:502"))).isEmpty();
        assertThat(KnownDivergences.explain(mismatch("=SQRT(-1)", ErrorValue.NUM, "Err:502"))).contains("DEV-36");
        assertThat(KnownDivergences.explain(mismatch("=REPT(\"a\";-1)", ErrorValue.VALUE, "Err:502"))).contains("DEV-36");
        // функція, що не вміє давати #NUM!, не пояснює пару Err:502 → #NUM!
        assertThat(KnownDivergences.explain(mismatch("=LEFT(\"a\";1)", ErrorValue.NUM, "Err:502"))).isEmpty();
        assertThat(KnownDivergences.explain(mismatch("=MID(\"a\";1;1)", ErrorValue.NUM, "Err:502"))).isEmpty();
        // і навпаки: SQRT не пояснює #VALUE!
        assertThat(KnownDivergences.explain(mismatch("=SQRT(4)", ErrorValue.VALUE, "Err:502"))).isEmpty();
        assertThat(KnownDivergences.explain(mismatch("=MATCH(1;[.A1:.A2];0)", ErrorValue.NA, "Err:504"))).contains("DEV-36");
        assertThat(KnownDivergences.explain(mismatch("=MIN(1;\"abc\")", ErrorValue.VALUE, "Err:504"))).contains("DEV-36");
        assertThat(KnownDivergences.explain(mismatch("=MIN(1;2)", ErrorValue.VALUE, "Err:504"))).isEmpty();
        assertThat(KnownDivergences.explain(mismatch("=(-8)^(1/3)", ErrorValue.NUM, "Err:502"))).contains("DEV-36");
    }

    private static DifferentialTest.Mismatch random(String formula, formulaengine.value.Value ours, Observed theirs) {
        Scenario scenario = new Scenario("R", Map.of("A1", "5", "A2", "=1/0", "A3", "text"), List.of(formula));
        return new DifferentialTest.Mismatch(scenario, "E1", formula, ours, theirs);
    }

    // DEV-39: Кілька помилок у аргументах
    @Test
    void anotherErrorOfTheSameFormulaIsExplainedByTheOrderOfErrorsOnlyWhenItIsAnErrorOfSomePart() {
        String formula = "=SUM(1/0;SQRT(-1))";
        assertThat(KnownDivergences.explain(random(formula, ErrorValue.DIV0, new Observed.Error("#NUM!")))).contains("DEV-39");
        assertThat(KnownDivergences.explain(random(formula, ErrorValue.DIV0, new Observed.Error("#REF!")))).isEmpty();
        assertThat(KnownDivergences.explain(random("=SUM(1/0;1)", ErrorValue.DIV0, new Observed.Error("#NUM!")))).isEmpty();
    }

    // DEV-51: MEDIAN без чисел
    @Test
    void medianWithoutNumbersIsExplainedOnlyWhenThereAreNoNumbers() {
        assertThat(KnownDivergences.explain(random("=MEDIAN([.A3:.A3])", ErrorValue.NUM, new Observed.Error("#VALUE!")))).contains("DEV-51");
        assertThat(KnownDivergences.explain(random("=MEDIAN([.A1:.A1])", ErrorValue.NUM, new Observed.Error("#VALUE!")))).isEmpty();
    }

    // DEV-42: довжина числа як тексту
    @Test
    void theLengthOfANumberWrittenAsTextIsExplainedOnlyByTheFifteenDigitRounding() {
        String formula = "=LEN(\"\"&SQRT(2.5))"; // 1.5811388300841898 (18) проти 1.58113883008419 (16)
        assertThat(KnownDivergences.explain(random(formula, new NumberValue(18), new Observed.Num(16)))).contains("DEV-42");
        assertThat(KnownDivergences.explain(random(formula, new NumberValue(18), new Observed.Num(17)))).isEmpty();
    }

    // DEV-80: формула-посилання на порожню клітинку
    @Test
    void anEmptyCellRuleNeedsAPureReferenceFormulaToACellThatReallyIsEmpty() {
        Scenario scenario = new Scenario("R", Map.of("A1", "5"), List.of("=[.B2]", "=[.E1]>=\"\"", "=[.A1]", "=[.E3]>=\"\""));
        var viaEmpty = new DifferentialTest.Mismatch(scenario, "E2", "=[.E1]>=\"\"", formulaengine.value.LogicalValue.FALSE, new Observed.Bool(1));
        assertThat(KnownDivergences.explain(viaEmpty)).contains("DEV-80");
        var viaData = new DifferentialTest.Mismatch(scenario, "E4", "=[.E3]>=\"\"", formulaengine.value.LogicalValue.FALSE, new Observed.Bool(1));
        assertThat(KnownDivergences.explain(viaData)).isEmpty(); // E3 — формула =[.A1] на клітинку з даними
    }

    // DEV-80: значення рушія перевіряється, а не прощається за шаблоном формули (рецензія, знахідка 2)
    @Test
    void theEmptyCellRuleForgivesOnlyTheValueTheEmptyReadingGives() {
        Scenario scenario = new Scenario("R", Map.of("A1", "5"), List.of("=[.B2]", "=[.E1]&\"x\"", "=[.E1]+2"));
        var text = new DifferentialTest.Mismatch(scenario, "E2", "=[.E1]&\"x\"", new formulaengine.value.TextValue("0x"), new Observed.Text("x"));
        assertThat(KnownDivergences.explain(text)).contains("DEV-80");
        // хибні значення тієї самої форми: порожня клітинка дала б "x" або 2, а не те, що в LibreOffice
        var wrongText = new DifferentialTest.Mismatch(scenario, "E2", "=[.E1]&\"x\"", new formulaengine.value.TextValue("0x"), new Observed.Text("abc"));
        assertThat(KnownDivergences.explain(wrongText)).isEmpty();
        var wrongNumber = new DifferentialTest.Mismatch(scenario, "E3", "=[.E1]+2", new NumberValue(99), new Observed.Num(3));
        assertThat(KnownDivergences.explain(wrongNumber)).isEmpty();
        var wrongError = new DifferentialTest.Mismatch(scenario, "E3", "=[.E1]+2", new NumberValue(2), new Observed.Error("#N/A"));
        assertThat(KnownDivergences.explain(wrongError)).isEmpty();
        // сама формула =[.B2]: у нас 0, у LibreOffice порожньо; будь-що інше не пояснюється
        var itself = new DifferentialTest.Mismatch(scenario, "E1", "=[.B2]", new NumberValue(0), new Observed.Empty());
        assertThat(KnownDivergences.explain(itself)).contains("DEV-80");
        var itselfWrong = new DifferentialTest.Mismatch(scenario, "E1", "=[.B2]", new NumberValue(7), new Observed.Empty());
        assertThat(KnownDivergences.explain(itselfWrong)).isEmpty();
    }

    // DEV-46: значення рушія перевіряється порівнянням з урахуванням регістру (рецензія, знахідка 2)
    @Test
    void theCaseRuleForgivesOnlyTheValueACaseSensitiveComparisonGives() {
        Scenario scenario = new Scenario("R", Map.of("A1", "x"), List.of("=IF(UPPER([.A1])=\"x\";7;5)", "=UPPER([.A1])=\"x\"", "=UPPER([.A1])<>\"x\""));
        String branch = "=IF(UPPER([.A1])=\"x\";7;5)";
        // ми вибрали гілку 7, LibreOffice (регістр має значення) — гілку 5
        var viaBranch = new DifferentialTest.Mismatch(scenario, "E1", branch, new NumberValue(7), new Observed.Num(5));
        assertThat(KnownDivergences.explain(viaBranch)).contains("DEV-46");
        // значення, якого немає в жодній гілці, не прощається
        assertThat(KnownDivergences.explain(new DifferentialTest.Mismatch(scenario, "E1", branch, new NumberValue(7), new Observed.Num(6)))).isEmpty();
        assertThat(KnownDivergences.explain(new DifferentialTest.Mismatch(scenario, "E1", branch, new NumberValue(7), new Observed.Text("abc")))).isEmpty();
        var comparison = new DifferentialTest.Mismatch(scenario, "E2", "=UPPER([.A1])=\"x\"", formulaengine.value.LogicalValue.TRUE, new Observed.Bool(0));
        assertThat(KnownDivergences.explain(comparison)).contains("DEV-46");
        // EXACT("X";"x") — FALSE, а не TRUE: протилежне значення не пояснюється
        assertThat(KnownDivergences.explain(new DifferentialTest.Mismatch(scenario, "E2", "=UPPER([.A1])=\"x\"",
                formulaengine.value.LogicalValue.FALSE, new Observed.Bool(1)))).isEmpty();
        var notEqual = new DifferentialTest.Mismatch(scenario, "E3", "=UPPER([.A1])<>\"x\"", formulaengine.value.LogicalValue.FALSE, new Observed.Bool(1));
        assertThat(KnownDivergences.explain(notEqual)).contains("DEV-46");
    }

    // DEV-42: кожне число в склеєному тексті округлюється до 15 цифр окремо (seed 123456789012, R6!E25)
    @Test
    void eachNumberInAConcatenationIsRoundedToFifteenDigitsOnItsOwn() {
        String formula = "=((\"abc\"&2.5)&SQRT(2))&2";
        String ours = "abc2.51.41421356237309512"; // 17 цифр у SQRT(2), потім «2»
        var m = (java.util.function.Function<String, DifferentialTest.Mismatch>) theirs -> random(formula, new formulaengine.value.TextValue(ours), new Observed.Text(theirs));
        assertThat(KnownDivergences.explain(m.apply("abc2.51.41421356237312"))).contains("DEV-42");
        assertThat(KnownDivergences.explain(m.apply("abc2.51.41421356237313"))).isEmpty();
    }

    // DEV-42 у склеєному тексті
    @Test
    void concatenatedNumbersAreComparedByDigitsRoundedToTheirLength() {
        assertThat(KnownDivergences.sameDigitsRoundedTo("hello-2.55.0249999999999995", "hello-2.55.025")).isTrue();
        assertThat(KnownDivergences.sameDigitsRoundedTo("hello-2.55.0249999999999995", "hello-2.55.026")).isFalse();
        assertThat(KnownDivergences.sameDigitsRoundedTo("abc1", "abd1")).isFalse();
    }
}
