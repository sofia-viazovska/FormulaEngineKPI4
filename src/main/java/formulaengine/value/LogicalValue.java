package formulaengine.value;

/** Логічне значення TRUE або FALSE. */
public record LogicalValue(boolean value) implements Value {

    public static final LogicalValue TRUE = new LogicalValue(true);
    public static final LogicalValue FALSE = new LogicalValue(false);

    public static LogicalValue of(boolean value) {
        return value ? TRUE : FALSE;
    }
}
