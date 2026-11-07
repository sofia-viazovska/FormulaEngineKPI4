package formulaengine.eval;

import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.parser.OpenFormulaParser;
import formulaengine.parser.ParseResult;
import formulaengine.ref.CellAddress;
import formulaengine.value.EmptyValue;
import formulaengine.value.ErrorValue;
import formulaengine.value.LogicalValue;
import formulaengine.value.NumberText;
import formulaengine.value.NumberValue;
import formulaengine.value.TextValue;
import formulaengine.value.Value;

/** Обчислення формули з тексту й компактний запис результату для таблиць очікувань. */
final class EvalTestSupport {

    static final FormulaEvaluator EVALUATOR = new FormulaEvaluator();
    static final OpenFormulaParser PARSER = new OpenFormulaParser();

    private EvalTestSupport() {
    }

    static Value value(String formula, MapBook book, String origin) {
        ParseResult parsed = PARSER.parse(formula);
        assertThat(parsed).as(formula).isInstanceOf(ParseResult.Success.class);
        return EVALUATOR.evaluate(((ParseResult.Success) parsed).ast(), CellAddress.of(origin), book);
    }

    static Value value(String formula, MapBook book) {
        return value(formula, book, "D2");
    }

    /** Число — як у клітинці, текст — у лапках, логічне — TRUE/FALSE, помилка — її літерал. */
    static String show(Value value) {
        return switch (value) {
            case NumberValue n -> NumberText.format(n.value());
            case TextValue t -> "\"" + t.value() + "\"";
            case LogicalValue l -> l.value() ? "TRUE" : "FALSE";
            case ErrorValue e -> e.code().literal();
            case EmptyValue e -> "<empty>";
        };
    }

    static String eval(String formula, MapBook book) {
        return show(value(formula, book));
    }

    static String eval(String formula) {
        return eval(formula, MapBook.standard());
    }

    static String eval(String formula, String origin) {
        return show(value(formula, MapBook.standard(), origin));
    }
}
