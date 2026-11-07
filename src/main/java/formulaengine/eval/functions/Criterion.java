package formulaengine.eval.functions;

import formulaengine.value.Comparison;
import formulaengine.value.EmptyValue;
import formulaengine.value.LogicalValue;
import formulaengine.value.NumberText;
import formulaengine.value.NumberValue;
import formulaengine.value.TextValue;
import formulaengine.value.Value;
import java.util.OptionalDouble;
import java.util.function.Predicate;

/**
 * Критерій (4.11.8): число, або текст з необов'язковим оператором {@code < <= > >= = <>}. Без оператора — рівність.
 * Якщо решта тексту читається як число, порівнюються числові клітинки, інакше — текстові (без урахування регістру,
 * весь вміст клітинки: HOST-SEARCH-CRITERIA-MUST-APPLY-TO-WHOLE-CELL; регулярних виразів і шаблонів немає).
 * Оператор {@code <>} збігається з усім, що не дорівнює значенню, зокрема з порожніми клітинками.
 */
final class Criterion {

    private final Predicate<Value> matcher;

    private Criterion(Predicate<Value> matcher) {
        this.matcher = matcher;
    }

    boolean matches(Value cell) {
        return matcher.test(cell);
    }

    /** @param value уже обчислений і не помилковий аргумент-критерій */
    static Criterion of(Value value) {
        return switch (value) {
            case NumberValue n -> numeric("=", n.value());
            case LogicalValue l -> numeric("=", l.value() ? 1 : 0);
            case EmptyValue e -> numeric("=", 0);
            case TextValue t -> ofText(t.value());
            default -> throw new IllegalArgumentException("criterion cannot be " + value);
        };
    }

    private static Criterion ofText(String text) {
        String operator = "=";
        String rest = text;
        for (String candidate : new String[] {"<=", ">=", "<>", "<", ">", "="}) {
            if (text.startsWith(candidate)) {
                operator = candidate;
                rest = text.substring(candidate.length());
                break;
            }
        }
        OptionalDouble number = NumberText.parse(rest);
        return number.isPresent() ? numeric(operator, number.getAsDouble()) : textual(operator, rest);
    }

    private static Criterion numeric(String operator, double target) {
        return new Criterion(cell -> {
            if (!(cell instanceof NumberValue n)) {
                return operator.equals("<>");
            }
            return test(operator, Double.compare(n.value(), target));
        });
    }

    private static Criterion textual(String operator, String target) {
        return new Criterion(cell -> {
            if (!(cell instanceof TextValue t)) {
                return operator.equals("<>");
            }
            return test(operator, Comparison.compare(t, new TextValue(target)));
        });
    }

    private static boolean test(String operator, int comparison) {
        return switch (operator) {
            case "=" -> comparison == 0;
            case "<>" -> comparison != 0;
            case "<" -> comparison < 0;
            case "<=" -> comparison <= 0;
            case ">" -> comparison > 0;
            default -> comparison >= 0;
        };
    }
}
