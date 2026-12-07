package formulaengine.eval.functions;

/**
 * Округлення й «наближені» операції над double так, як їх робить LibreOffice Calc (еталон, з яким звіряється проєкт).
 * Це переклад на Java алгоритмів {@code rtl_math_round}, {@code rtl_math_approxValue}, {@code approxSub} та
 * {@code ScInterpreter::RoundNumber}/{@code ScMod} з вихідного коду LibreOffice 26.8. Кожне правило тут — те саме,
 * що й там, тож випадки на кшталт {@code ROUNDUP(-0.47+0.53;2)} = 0.06, {@code ROUND(1234567890123456;-1)} або
 * {@code MOD(2^53;1E15)} збігаються з LibreOffice не за збігом, а за побудовою.
 *
 * <p>Ідея: двійкове число — не десяткове, тож результат обчислення на зразок 0.1+0.2 має «шум» у молодших розрядах.
 * LibreOffice перед округленням до цілого або до знаків «зашумлює» значення до 15 значущих цифр
 * ({@link #approxValue}), а {@code ROUNDUP}/{@code ROUNDDOWN} ще й спершу округлюють до 12 значущих цифр.
 */
final class LibreRounding {

    /** Режими округлення, що потрібні функціям ROUND (Corrected), ROUNDDOWN і ROUNDUP. */
    enum Mode { CORRECTED, DOWN, UP }

    private static final double TWO_POW_52 = 0x1p52;
    private static final double TWO_POW_53 = 0x1p53;
    private static final long FRACTION_MASK = 0xFFFFFFFFFFFFFL;
    private static final int SIGNIFICANT_DIGITS_OF_ROUNDUP_ROUNDDOWN = 12;

    private LibreRounding() {
    }

    /** 10^n з правильним округленням (як таблиця LibreOffice), для будь-якого n: поза межами double дає 0 або нескінченність. */
    static double pow10(int n) {
        return Double.parseDouble("1e" + n);
    }

    /** Ціле, яке double представляє точно (за модулем менше за 2^53). */
    private static boolean isRepresentableInteger(double absValue) {
        return absValue < TWO_POW_53 && (long) absValue == absValue;
    }

    /** Скільки двійкових розрядів займає дробова частина числа (додатного, скінченного): 0 для цілих. */
    private static int bitsInFractionalPart(double absValue) {
        long fraction = Double.doubleToLongBits(absValue) & FRACTION_MASK;
        int leastSignificant = Math.min(Long.numberOfTrailingZeros(fraction) + 1, 53); // 53, коли дробових бітів немає
        return Math.max(53 - leastSignificant - Math.getExponent(absValue), 0);
    }

    /** Округлення до 15 значущих цифр (прибирає шум обчислення); для цілих, чисел від 2^41 і чисел з не більш ніж 11 дробовими бітами — без змін. */
    static double approxValue(double value) {
        boolean negative = value < 0;
        double abs = negative ? -value : value;
        if (isRepresentableInteger(abs) || bitsInFractionalPart(abs) <= 11) { // нуль теж ціле; числа від 2^41 мають не більше 11 дробових біт
            return value;
        }
        // abs < 2^41 < 1e15 (від 2^41 дробових біт не більше 11), тож порядок числа не перевищує 12, а множник нижче — не менше 10^2
        double factor = pow10(14 - (int) Math.floor(Math.log10(abs)));
        double scaled = abs * factor;
        if (!Double.isFinite(scaled)) {
            return value; // субнормальне число: множник не вміщується в double
        }
        double back = Math.floor(scaled + 0.5) / factor; // std::round для додатного числа; scaled < 2^50, тож 0.5 додається точно
        return negative ? -back : back;
    }

    static double approxFloor(double value) {
        return Math.floor(approxValue(value));
    }

    static double approxCeil(double value) {
        return Math.ceil(approxValue(value));
    }

    /** Рівність із точністю до останніх чотирьох біт мантиси й половини 15-ї десяткової цифри. */
    static boolean approxEqual(double a, double b) {
        if (a == b) {
            return true;
        }
        // різні знаки (і нуль проти ненуля) не потребують окремої перевірки: різниця не менша за більший модуль, а поріг — за менший
        double difference = Math.abs(a - b);
        a = Math.abs(a);
        b = Math.abs(b);
        double min = Math.min(a, b);
        double threshold = Math.max(min * 0x1p-48, pow10((int) Math.floor(Math.log10(min))) * 5E-15);
        return difference < threshold && !(isRepresentableInteger(a) && isRepresentableInteger(b));
    }

    /** a - b, але майже однакові числа дають рівно 0. */
    static double approxSub(double a, double b) {
        return approxEqual(a, b) ? 0.0 : a - b;
    }

    /** {@code rtl::math::round}: округлення до {@code decimals} знаків (може бути від'ємним). */
    static double round(double value, int decimals, Mode mode) {
        boolean negative = value < 0;
        if (negative) {
            value = -value;
        }
        // цілі числа до знаків не округлюються
        if (decimals >= 0 && value == Math.floor(value)) {
            return negative ? -value : value;
        }
        if (decimals > 0) {
            decimals = Math.min(decimals, 52 - Math.getExponent(value)); // дробових двійкових розрядів немає більше, ніж 52 - порядок
        }
        double factor = pow10(Math.abs(decimals));
        if (Double.isInfinite(factor)) {
            return decimals < 0 ? 0.0 : (negative ? -value : value); // 10^n не вміщується: розряду немає, число лишається або стає 0
        }
        value = decimals < 0 ? value / factor : value * factor;
        if (value < TWO_POW_52) {
            value = switch (mode) {
                case CORRECTED -> approxFloor(value + 0.5);
                case DOWN -> approxFloor(value);
                case UP -> approxCeil(value);
            };
        }
        value = decimals < 0 ? value * factor : value / factor;
        return negative ? -value : value;
    }

    /**
     * ROUND, ROUNDDOWN, ROUNDUP: {@code ScInterpreter::RoundNumber}. {@code ROUNDUP} і {@code ROUNDDOWN} дробового
     * числа спершу округлюють його до 12 значущих цифр (щоб {@code ROUNDUP(8.06-8;2)} дало 0.06, а не 0.07).
     */
    static double roundNumber(double x, double digits, Mode mode) {
        double clamped = Math.min(Math.max(digits, Short.MIN_VALUE), Short.MAX_VALUE);
        int decimals = (int) Math.copySign(approxFloor(Math.abs(clamped)), clamped); // до нуля, з прибраним шумом
        if (mode != Mode.CORRECTED && decimals < SIGNIFICANT_DIGITS_OF_ROUNDUP_ROUNDDOWN && x % 1.0 != 0.0) {
            double shift = Math.floor(Math.log10(Math.abs(x))) + 1.0 - SIGNIFICANT_DIGITS_OF_ROUNDUP_ROUNDDOWN;
            double result = shift < 0.0 ? x * pow10((int) -shift) : x / pow10((int) shift);
            if (Double.isFinite(result)) {
                if (mode == Mode.UP) {
                    result = approxFloor(result);
                }
                double rounded = round(result, (int) (decimals + shift), mode);
                return shift < 0.0 ? rounded / pow10((int) -shift) : rounded * pow10((int) shift);
            }
        }
        return round(x, decimals, mode);
    }

    /** MOD: {@code ScMod}; {@code null}, коли результат виходить за [0; дільник) і LibreOffice дає #VALUE!. */
    static Double mod(double number, double divisor) {
        double result = approxSub(number, approxFloor(number / divisor) * divisor);
        boolean inRange = divisor > 0 ? result >= 0 && result < divisor : result <= 0 && result > divisor;
        return inRange ? result : null;
    }
}
