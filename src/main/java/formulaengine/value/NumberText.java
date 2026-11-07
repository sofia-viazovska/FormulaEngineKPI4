package formulaengine.value;

import java.math.BigDecimal;
import java.util.OptionalDouble;

/**
 * Число ↔ текст за форматом StandardNumber (5.3): крапка як роздільник, експонента E, без локалі.
 * Одне правило на синтаксис формул, на розбір вводу клітинки і на конверсію Text → Number.
 */
public final class NumberText {

    private NumberText() {
    }

    /** Кінець беззнакового числа, що починається в {@code start}, або -1, якщо там числа немає. */
    public static int scanUnsigned(CharSequence s, int start) {
        int i = start;
        int n = s.length();
        if (i < n && isDigit(s.charAt(i))) {
            while (i < n && isDigit(s.charAt(i))) {
                i++;
            }
            if (i + 1 < n && s.charAt(i) == '.' && isDigit(s.charAt(i + 1))) {
                i = skipDigits(s, i + 1);
            }
        } else if (i + 1 < n && s.charAt(i) == '.' && isDigit(s.charAt(i + 1))) {
            i = skipDigits(s, i + 1);
        } else {
            return -1;
        }
        if (i < n && (s.charAt(i) == 'e' || s.charAt(i) == 'E')) {
            int j = i + 1;
            if (j < n && (s.charAt(j) == '+' || s.charAt(j) == '-')) {
                j++;
            }
            if (j < n && isDigit(s.charAt(j))) {
                i = skipDigits(s, j);
            }
        }
        return i;
    }

    /**
     * Розбирає текст як число: обрізані пробіли, необов'язковий знак, далі StandardNumber.
     * Порожньо, якщо текст не є числом або число виходить за межі double.
     */
    public static OptionalDouble parse(String text) {
        String t = text.strip();
        int start = 0;
        if (!t.isEmpty() && (t.charAt(0) == '-' || t.charAt(0) == '+')) {
            start = 1;
        }
        int end = scanUnsigned(t, start);
        if (end != t.length()) {
            return OptionalDouble.empty();
        }
        double value = Double.parseDouble(t);
        return Double.isInfinite(value) ? OptionalDouble.empty() : OptionalDouble.of(value);
    }

    private static final BigDecimal PLAIN_MIN = new BigDecimal("1E-7");
    private static final BigDecimal PLAIN_MAX = new BigDecimal("1E21");

    /**
     * Канонічний запис найкоротшим представленням, що читається назад без втрат. Звичайний десятковий запис
     * для 1E-7 &lt;= |x| &lt; 1E21 (так само, як у JavaScript), інакше наукова форма: 1E21, 1.5E-8.
     */
    public static String format(double value) {
        if (value == 0) {
            return "0";
        }
        BigDecimal exact = new BigDecimal(Double.toString(value)).stripTrailingZeros();
        BigDecimal magnitude = exact.abs();
        if (magnitude.compareTo(PLAIN_MIN) >= 0 && magnitude.compareTo(PLAIN_MAX) < 0) {
            return exact.toPlainString();
        }
        String digits = exact.unscaledValue().abs().toString();
        int exponent = digits.length() - 1 - exact.scale();
        String mantissa = digits.length() == 1 ? digits : digits.charAt(0) + "." + digits.substring(1);
        return (exact.signum() < 0 ? "-" : "") + mantissa + "E" + exponent;
    }

    private static int skipDigits(CharSequence s, int from) {
        int i = from;
        while (i < s.length() && isDigit(s.charAt(i))) {
            i++;
        }
        return i;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }
}
