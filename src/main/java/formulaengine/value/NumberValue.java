package formulaengine.value;

/** Скінченне число. Переповнення — це помилка {@code #NUM!}, а не Infinity; -0 нормалізується до 0. */
public record NumberValue(double value) implements Value {

    public NumberValue {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new IllegalArgumentException("number must be finite: " + value);
        }
        if (value == 0) {
            value = 0.0;
        }
    }
}
