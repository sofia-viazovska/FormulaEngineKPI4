package formulaengine.eval;

import static formulaengine.eval.EvalTestSupport.eval;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;
import net.jqwik.api.constraints.UniqueElements;

/**
 * P-19…P-24: властивості функцій, які не вгадуються прикладами: округлення й залишок на «шумних» двійкових числах,
 * пошук (INDEX/MATCH) як взаємно обернені операції, розбиття множини критерієм, порядкові статистики з дублікатами,
 * різання тексту з символами поза базовою площиною.
 */
class FunctionProperties {

    private static double number(String shown) {
        return Double.parseDouble(shown);
    }

    private static MapBook column(List<Integer> values) {
        Object[] cells = new Object[values.size() * 2];
        for (int i = 0; i < values.size(); i++) {
            cells[2 * i] = "A" + (i + 1);
            cells[2 * i + 1] = values.get(i);
        }
        return MapBook.cells(cells);
    }

    private static String range(List<Integer> values) {
        return "[.A1:.A" + values.size() + "]";
    }

    // P-19: сума двох невід'ємних десяткових дробів із шумом у молодших розрядах округлюється однаково в обидва боки.
    // Різниця з близьким за модулем числом (скорочення) лишає шум понад 15 цифр: LibreOffice приховує його до ~1e-12, ми — ні (DEV-18)
    // DEV-18: ROUND, ROUNDUP і ROUNDDOWN працюють над десятковим записом числа з 15 значущих цифр
    @Property
    void roundingUpAndDownAgreeOnADecimalSumThatBinaryArithmeticGetsSlightlyWrong(
            @ForAll @IntRange(min = 0, max = 2000) int a, @ForAll @IntRange(min = 0, max = 2000) int b,
            @ForAll @IntRange(min = 1, max = 3) int digits) {
        BigDecimal exact = BigDecimal.valueOf(a).add(BigDecimal.valueOf(b)).movePointLeft(digits);
        String sum = a + "/" + "1" + "0".repeat(digits) + "+" + b + "/1" + "0".repeat(digits);
        MapBook book = new MapBook();
        assertThat(number(eval("ROUNDUP(" + sum + ";" + digits + ")", book))).isEqualTo(exact.doubleValue());
        assertThat(number(eval("ROUNDDOWN(" + sum + ";" + digits + ")", book))).isEqualTo(exact.doubleValue());
        assertThat(number(eval("ROUND(" + sum + ";" + digits + ")", book))).isEqualTo(exact.doubleValue());
    }

    // P-19b: за кількості знаків 10…20 ROUND, ROUNDUP і ROUNDDOWN лишаються поруч із числом (не далі за запитаний крок плюс
    // шум обчислення), а ROUNDDOWN не перевищує, ROUNDUP не поступається числу з точністю до того самого шуму (DEV-18)
    @Property
    void roundingWithManyDigitsStaysWithinOneStepOfTheNumber(
            @ForAll @IntRange(min = -100_000, max = 100_000) int a, @ForAll @IntRange(min = 1, max = 1000) int b,
            @ForAll @IntRange(min = 10, max = 20) int digits) {
        double x = (double) a / b;
        MapBook book = new MapBook();
        double step = Math.pow(10, -digits);
        double noise = 1e-11 * Math.max(1, Math.abs(x)); // ROUNDUP/ROUNDDOWN спершу округлюють до 12 значущих цифр
        double round = number(eval("ROUND(" + a + "/" + b + ";" + digits + ")", book));
        double up = number(eval("ROUNDUP(" + a + "/" + b + ";" + digits + ")", book));
        double down = number(eval("ROUNDDOWN(" + a + "/" + b + ";" + digits + ")", book));
        assertThat(Math.abs(round - x)).isLessThanOrEqualTo(step + noise);
        // ROUNDUP — від нуля, ROUNDDOWN — до нуля, тож порівнюємо модулі
        assertThat(Math.abs(up)).isGreaterThanOrEqualTo(Math.abs(x) - noise).isLessThanOrEqualTo(Math.abs(x) + step + noise);
        assertThat(Math.abs(down)).isLessThanOrEqualTo(Math.abs(x) + noise).isGreaterThanOrEqualTo(Math.abs(x) - step - noise);
    }

    // P-20: MOD на десяткових числах дорівнює точному залишку з підлогою з точністю до шуму й лежить у [0; b)
    // DEV-38: MOD — як ScMod у LibreOffice (різниця майже рівних чисел дає 0)
    @Property
    void modOfDecimalsIsTheFlooredRemainderWithinZeroAndTheDivisor(
            @ForAll @IntRange(min = -100_000, max = 100_000) int tenthsOfA, @ForAll @IntRange(min = 1, max = 5000) int tenthsOfB) {
        MapBook book = new MapBook();
        BigDecimal a = BigDecimal.valueOf(tenthsOfA, 1);
        BigDecimal b = BigDecimal.valueOf(tenthsOfB, 1);
        BigDecimal expected = a.subtract(b.multiply(a.divide(b, 0, RoundingMode.FLOOR)));
        double mod = number(eval("MOD(" + a.toPlainString() + ";" + b.toPlainString() + ")", book));
        assertThat(mod).isCloseTo(expected.doubleValue(), org.assertj.core.data.Offset.offset(1e-9));
        assertThat(mod).isGreaterThanOrEqualTo(0).isLessThan(b.doubleValue());
    }

    // P-21: MATCH точного збігу й INDEX — взаємно обернені на списку без дублікатів
    @Property
    void matchThenIndexReturnsTheKeyAndIndexThenMatchReturnsThePosition(
            @ForAll @Size(min = 1, max = 12) @UniqueElements List<@IntRange(min = -50, max = 50) Integer> values) {
        MapBook book = column(values);
        for (int i = 0; i < values.size(); i++) {
            int key = values.get(i);
            assertThat(number(eval("MATCH(" + key + ";" + range(values) + ";0)", book))).isEqualTo((double) (i + 1));
            assertThat(number(eval("INDEX(" + range(values) + ";MATCH(" + key + ";" + range(values) + ";0))", book))).isEqualTo((double) key);
            assertThat(number(eval("MATCH(INDEX(" + range(values) + ";" + (i + 1) + ");" + range(values) + ";0)", book))).isEqualTo((double) (i + 1));
        }
    }

    // P-22: критерій розбиває множину: «більше» і «не більше» разом дають усе
    // DEV-17: критерій SUMIF/COUNTIF
    @Property
    void aCriterionAndItsComplementPartitionCountAndSum(
            @ForAll @Size(min = 1, max = 15) List<@IntRange(min = -20, max = 20) Integer> values, @ForAll @IntRange(min = -25, max = 25) int threshold) {
        MapBook book = column(values);
        String r = range(values);
        double above = number(eval("COUNTIF(" + r + ";\">" + threshold + "\")", book));
        double atMost = number(eval("COUNTIF(" + r + ";\"<=" + threshold + "\")", book));
        assertThat(above + atMost).isEqualTo((double) values.size());
        double sumAbove = number(eval("SUMIF(" + r + ";\">" + threshold + "\")", book));
        double sumAtMost = number(eval("SUMIF(" + r + ";\"<=" + threshold + "\")", book));
        assertThat(sumAbove + sumAtMost).isEqualTo((double) values.stream().mapToInt(i -> i).sum());
        assertThat(number(eval("COUNTIF(" + r + ";" + threshold + ")", book))).isEqualTo((double) values.stream().filter(v -> v == threshold).count());
    }

    // P-23: порядкові статистики з дублікатами збігаються з відсортованим списком
    @Property
    void orderStatisticsAgreeWithTheSortedListEvenWithDuplicates(
            @ForAll @Size(min = 1, max = 15) List<@IntRange(min = -5, max = 5) Integer> values) {
        MapBook book = column(values);
        String r = range(values);
        List<Integer> ascending = new ArrayList<>(values);
        Collections.sort(ascending);
        for (int k = 1; k <= values.size(); k++) {
            assertThat(number(eval("SMALL(" + r + ";" + k + ")", book))).isEqualTo((double) ascending.get(k - 1));
            assertThat(number(eval("LARGE(" + r + ";" + k + ")", book))).isEqualTo((double) ascending.get(values.size() - k));
        }
        for (int value : new TreeSet<>(values)) {
            long greater = values.stream().filter(v -> v > value).count();
            assertThat(number(eval("RANK(" + value + ";" + r + ")", book))).isEqualTo((double) (greater + 1));
        }
        int n = values.size();
        double median = n % 2 == 1 ? ascending.get(n / 2) : (ascending.get(n / 2 - 1) + ascending.get(n / 2)) / 2.0;
        assertThat(number(eval("MEDIAN(" + r + ")", book))).isEqualTo(median);
    }

    @Provide
    Arbitrary<String> textWithSupplementaryCharacters() {
        return Arbitraries.of("a", "b", " ", "é", "😀", "𝄞", "я").list().ofMinSize(0).ofMaxSize(10).map(parts -> String.join("", parts));
    }

    // P-24: різання й повтор рахують символи Unicode, а не одиниці UTF-16
    // DEV-59: довжина тексту — у кодових точках
    @Property
    void slicingAndRepeatingCountCodePointsSoEmojiAreNeverSplit(
            @ForAll("textWithSupplementaryCharacters") String text, @ForAll @IntRange(min = 0, max = 12) int n, @ForAll @IntRange(min = 0, max = 4) int times) {
        MapBook book = new MapBook();
        String literal = "\"" + text + "\"";
        int length = text.codePointCount(0, text.length());
        int cut = Math.min(n, length);
        assertThat(eval("LEN(" + literal + ")", book)).isEqualTo(String.valueOf(length));
        assertThat(eval("LEN(REPT(" + literal + ";" + times + "))", book)).isEqualTo(String.valueOf((long) length * times));
        assertThat(eval("EXACT(LEFT(" + literal + ";" + n + ")&MID(" + literal + ";" + (cut + 1) + ";" + (length + 1) + ");" + literal + ")", book))
                .isEqualTo("TRUE");
    }
}
