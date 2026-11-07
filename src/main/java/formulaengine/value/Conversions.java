package formulaengine.value;

import java.util.OptionalDouble;

/**
 * Неявні перетворення типів (6.3). Помилка на вході повертається як є (поширення помилок).
 * Рішення для implementation-defined місць — у docs/deviations.md.
 */
public final class Conversions {

    private Conversions() {
    }

    /** Результат — {@link NumberValue} або {@link ErrorValue}. */
    public static Value toNumber(Value v) {
        return switch (v) {
            case NumberValue n -> n;
            case LogicalValue l -> new NumberValue(l.value() ? 1 : 0);
            case EmptyValue e -> new NumberValue(0);
            case TextValue t -> {
                OptionalDouble parsed = NumberText.parse(t.value());
                yield parsed.isPresent() ? new NumberValue(parsed.getAsDouble()) : new ErrorValue(ErrorCode.VALUE);
            }
            case ErrorValue err -> err;
        };
    }

    /** Результат — {@link LogicalValue} або {@link ErrorValue}. Текст: лише "TRUE"/"FALSE" без урахування регістру. */
    public static Value toLogical(Value v) {
        return switch (v) {
            case LogicalValue l -> l;
            case NumberValue n -> LogicalValue.of(n.value() != 0);
            case EmptyValue e -> LogicalValue.FALSE;
            case TextValue t -> {
                String s = t.value().strip();
                if (s.equalsIgnoreCase("TRUE")) {
                    yield LogicalValue.TRUE;
                }
                yield s.equalsIgnoreCase("FALSE") ? LogicalValue.FALSE : new ErrorValue(ErrorCode.VALUE);
            }
            case ErrorValue err -> err;
        };
    }

    /** Результат — {@link TextValue} або {@link ErrorValue}. */
    public static Value toText(Value v) {
        return switch (v) {
            case TextValue t -> t;
            case NumberValue n -> new TextValue(NumberText.format(n.value()));
            case LogicalValue l -> new TextValue(l.value() ? "TRUE" : "FALSE");
            case EmptyValue e -> new TextValue("");
            case ErrorValue err -> err;
        };
    }
}
