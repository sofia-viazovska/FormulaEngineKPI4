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
 * Оператор {@code <>} збігається з усім, що не дорівнює значенню, зокрема з порожніми клітинками. Порожній текст
 * у критерії має три значення (DEV-37, перевірено на LibreOffice): {@code ""} без оператора збігається з порожньою
 * клітинкою і з клітинкою, що містить порожній текст; {@code "="} — лише з порожньою клітинкою; {@code "<>"} — з усім,
 * що не є порожньою клітинкою, тож порожній текст рахується значенням, як у COUNTA.
 */
final class Criterion {

    private final Predicate<Value> matcher;

    private Criterion(Predicate<Value> matcher) {
        this.matcher = matcher;
    }

    boolean matches(Value cell) {
        return matcher.test(cell);
    }

    /** Чи збігається умова з порожньою клітинкою; лише тоді неіснуючі клітинки поза використаною областю мають значення. */
    boolean matchesEmpty() {
        return matcher.test(EmptyValue.INSTANCE);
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
        String operator = "";
        String rest = text;
        for (String candidate : new String[] {"<=", ">=", "<>", "<", ">", "="}) {
            if (text.startsWith(candidate)) {
                operator = candidate;
                rest = text.substring(candidate.length());
                break;
            }
        }
        OptionalDouble number = NumberText.parse(rest);
        if (number.isPresent()) {
            return numeric(operator.isEmpty() ? "=" : operator, number.getAsDouble());
        }
        return textual(operator, rest);
    }

    private static Criterion numeric(String operator, double rawTarget) {
        // "-0" і "-1E-400" читаються як від'ємний нуль, а Double.compare вважає його меншим за 0.0: у клітинках від'ємного нуля немає
        double target = rawTarget == 0 ? 0.0 : rawTarget;
        return new Criterion(cell -> {
            double number;
            if (cell instanceof NumberValue n) {
                number = n.value();
            } else if (cell instanceof LogicalValue l) {
                number = l.value() ? 1 : 0; // логічне значення — число з форматом (як у LibreOffice)
            } else {
                return operator.equals("<>");
            }
            return test(operator, Double.compare(number, target));
        });
    }

    private static Criterion textual(String operator, String target) {
        if (target.isEmpty()) {
            return emptyText(operator);
        }
        String comparator = operator.isEmpty() ? "=" : operator;
        return new Criterion(cell -> {
            if (!(cell instanceof TextValue t)) {
                return comparator.equals("<>");
            }
            return test(comparator, Comparison.compare(t, new TextValue(target)));
        });
    }

    /** Критерій з порожнім текстом після оператора; значення кожного запису описані в Javadoc класу. */
    private static Criterion emptyText(String operator) {
        return new Criterion(cell -> {
            boolean emptyCell = cell instanceof EmptyValue;
            return switch (operator) {
                case "" -> emptyCell || cell instanceof TextValue t && t.value().isEmpty();
                case "=" -> emptyCell;
                case "<>" -> !emptyCell;
                default -> false;
            };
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
