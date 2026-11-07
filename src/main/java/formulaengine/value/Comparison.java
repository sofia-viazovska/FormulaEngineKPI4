package formulaengine.value;

import java.util.OptionalInt;

/**
 * Порівняння значень (6.4.7). Числа менші за текст, текст менший за логічні значення; текст порівнюється
 * без урахування регістру (HOST-CASE-SENSITIVE = false). Порожня клітинка підлаштовується під тип іншого операнда.
 */
public final class Comparison {

    private Comparison() {
    }

    /** Повний порядок для не-помилок: від'ємне, 0 або додатне. Помилки сюди не передаються. */
    public static int compare(Value a, Value b) {
        if (a instanceof EmptyValue && b instanceof EmptyValue) {
            return 0;
        }
        if (a instanceof EmptyValue) {
            a = emptyLike(b);
        }
        if (b instanceof EmptyValue) {
            b = emptyLike(a);
        }
        int rankA = rank(a);
        int rankB = rank(b);
        if (rankA != rankB) {
            return Integer.compare(rankA, rankB);
        }
        return switch (a) {
            case NumberValue n -> Double.compare(n.value(), ((NumberValue) b).value());
            case TextValue t -> t.value().compareToIgnoreCase(((TextValue) b).value());
            case LogicalValue l -> Boolean.compare(l.value(), ((LogicalValue) b).value());
            default -> throw new IllegalArgumentException("cannot compare " + a);
        };
    }

    /** Порівняння лише значень одного типу (Number з Number, Text з Text, Logical з Logical); інакше порожньо. */
    public static OptionalInt compareSameType(Value a, Value b) {
        boolean sameType = (a instanceof NumberValue && b instanceof NumberValue)
                || (a instanceof TextValue && b instanceof TextValue)
                || (a instanceof LogicalValue && b instanceof LogicalValue);
        return sameType ? OptionalInt.of(compare(a, b)) : OptionalInt.empty();
    }

    private static Value emptyLike(Value other) {
        return switch (other) {
            case NumberValue n -> new NumberValue(0);
            case TextValue t -> new TextValue("");
            case LogicalValue l -> LogicalValue.FALSE;
            default -> throw new IllegalArgumentException("cannot compare " + other);
        };
    }

    private static int rank(Value v) {
        return switch (v) {
            case NumberValue n -> 0;
            case TextValue t -> 1;
            case LogicalValue l -> 2;
            default -> throw new IllegalArgumentException("cannot compare " + v);
        };
    }
}
