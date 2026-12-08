package formulaengine.eval.functions;

import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.eval.functions.LibreRounding.Mode;
import org.junit.jupiter.api.Test;

/**
 * Прямі перевірки допоміжних функцій порту алгоритмів LibreOffice: їхні межі й гілки. Значення виведені з визначень у
 * LibreOffice 26.8 ({@code rtl_math_approxValue}, {@code approxEqual}, {@code approxSub}, {@code ScMod}); а що ці функції
 * разом дають ті самі числа, що й LibreOffice, перевіряє {@code LibreRoundingCorpusTest}.
 */
class LibreRoundingTest {

    @Test
    void powersOfTenAreExactAndSaturateOutsideTheDoubleRange() {
        assertThat(LibreRounding.pow10(0)).isEqualTo(1.0);
        assertThat(LibreRounding.pow10(1)).isEqualTo(10.0);
        assertThat(LibreRounding.pow10(-1)).isEqualTo(0.1);
        assertThat(LibreRounding.pow10(308)).isEqualTo(1e308);
        assertThat(LibreRounding.pow10(309)).isInfinite();
        assertThat(LibreRounding.pow10(-323)).isEqualTo(1e-323).isPositive();
        assertThat(LibreRounding.pow10(-324)).isZero();
    }

    @Test
    void approxValueRemovesNoiseBeyondFifteenSignificantDigitsOnly() {
        assertThat(LibreRounding.approxValue(0.1 + 0.2)).isEqualTo(0.3);
        assertThat(LibreRounding.approxValue(-(0.1 + 0.2))).isEqualTo(-0.3);
        assertThat(LibreRounding.approxValue(4.35 * 100)).isEqualTo(435.0);
        assertThat(LibreRounding.approxValue(0.0)).isZero();
        assertThat(LibreRounding.approxValue(5.0)).isEqualTo(5.0);
        assertThat(LibreRounding.approxValue(0.5)).isEqualTo(0.5);
        assertThat(LibreRounding.approxValue(1.0 / 3)).isEqualTo(0.333333333333333);
        assertThat(LibreRounding.approxValue(1234.5678901234567)).isEqualTo(1234.56789012346);
        assertThat(LibreRounding.approxValue(1e-5 * (1.0 / 3))).isEqualTo(3.33333333333333e-6);
        double big = 0x1p41 + 0.5;
        assertThat(LibreRounding.approxValue(big)).as("за 2^41 значення не чіпається").isEqualTo(big);
        double nearBig = 2e11 + 1.0 / 3;
        assertThat(LibreRounding.approxValue(nearBig)).isEqualTo(200000000000.333);
    }

    @Test
    void floorAndCeilingIgnoreNoise() {
        assertThat(LibreRounding.approxFloor(4.35 * 100)).isEqualTo(435.0);
        assertThat(LibreRounding.approxFloor(-0.5)).isEqualTo(-1.0);
        assertThat(LibreRounding.approxCeil(3.0000000000000004)).isEqualTo(3.0);
        assertThat(LibreRounding.approxCeil(2.0000000000000004)).isEqualTo(2.0);
        assertThat(LibreRounding.approxCeil(-0.5)).isEqualTo(-0.0);
    }

    @Test
    void approxEqualMeasuresTheThresholdFromTheSmallerNumberInEitherOrder() {
        // порог рахується від меншого: від більшого він був би майже втричі ширший, і ці числа вважалися б рівними
        assertThat(LibreRounding.approxEqual(10.000000000000034, 9.999999999999993)).isFalse();
        assertThat(LibreRounding.approxEqual(9.999999999999993, 10.000000000000034)).isFalse();
        assertThat(LibreRounding.approxEqual(100.00000000000027, 99.99999999999979)).isFalse();
        assertThat(LibreRounding.approxEqual(99.99999999999979, 100.00000000000027)).isFalse();
    }

    @Test
    void approxEqualUsesTheDecimalOrderOfMagnitudeRoundedDownAlsoBelowOne() {
        // порядок 0,5 — це 10^-1, а не 10^0: поріг півцифри 15-го розряду тут 5E-16, і дві частини порога не збігаються
        assertThat(LibreRounding.approxEqual(0.500000000000005, 0.5)).isFalse();
        assertThat(LibreRounding.approxEqual(0.5, 0.500000000000005)).isFalse();
        assertThat(LibreRounding.mod(0.500000000000005, 0.5)).isEqualTo(4.9960036108132044E-15);
    }

    @Test
    void approxValueOfAPowerOfTwoIsItselfAtTheBoundaryOfTheFractionalBitsRule() {
        // 2^-11 має 11 дробових бітів і лишається як є, 2^-12 має 12 і проходить округлення, але це 12 значущих цифр: теж без змін
        assertThat(LibreRounding.approxValue(0x1p-11)).isEqualTo(0x1p-11);
        assertThat(LibreRounding.approxValue(0x1p-12)).isEqualTo(0x1p-12);
        // 2^-30 має 21 значущу цифру: округлюється до 15
        assertThat(LibreRounding.approxValue(0x1p-30)).isEqualTo(9.31322574615479E-10);
    }

    @Test
    void theNumberOfDigitsIsReadAsTheLibreOfficeApproximateFloorOfTheArgument() {
        assertThat(LibreRounding.roundNumber(1.25, 0.9999999999999999, Mode.CORRECTED)).isEqualTo(1.3);
        assertThat(LibreRounding.roundNumber(1.25, -0.9999999999999999, Mode.CORRECTED)).isEqualTo(0.0);
    }

    @Test
    void approxEqualAllowsTheLastFourMantissaBitsAndHalfOfTheFifteenthDigit() {
        assertThat(LibreRounding.approxEqual(1.0, 1.0)).isTrue();
        assertThat(LibreRounding.approxEqual(0.1 + 0.2, 0.3)).isTrue();
        assertThat(LibreRounding.approxEqual(1.0, 1.0 + 1e-14)).isFalse();
        assertThat(LibreRounding.approxEqual(1.0, 1.0 + 4e-15)).isTrue();
        assertThat(LibreRounding.approxEqual(1.0, 1.0 + 6e-15)).isFalse();
        assertThat(LibreRounding.approxEqual(-1.0, -(1.0 + 4e-15))).isTrue();
        assertThat(LibreRounding.approxEqual(1.0, -1.0)).isFalse();
        assertThat(LibreRounding.approxEqual(0.0, 1e-300)).isFalse();
        assertThat(LibreRounding.approxEqual(1e-300, 0.0)).isFalse();
        assertThat(LibreRounding.approxEqual(0x1p52, 0x1p52 + 1)).as("різні цілі ніколи не майже рівні").isFalse();
        assertThat(LibreRounding.approxEqual(3e15, 3e15 + 1)).isFalse();
        assertThat(LibreRounding.approxEqual(1e20, 1e20 * (1 + 1e-15))).isTrue();
        assertThat(LibreRounding.approxEqual(1e20, 1e20 * (1 + 1e-13))).isFalse();
        assertThat(LibreRounding.approxEqual(1e-20, 1e-20 * (1 + 4e-15))).isTrue();
        assertThat(LibreRounding.approxEqual(1e-20, 1e-20 * (1 + 1e-13))).isFalse();
    }

    @Test
    void approxSubGivesZeroForAlmostEqualNumbersOfTheSameSign() {
        assertThat(LibreRounding.approxSub(0.3, 0.1 + 0.2)).isZero();
        assertThat(LibreRounding.approxSub(-0.3, -(0.1 + 0.2))).isZero();
        assertThat(LibreRounding.approxSub(5.0, 3.0)).isEqualTo(2.0);
        assertThat(LibreRounding.approxSub(-5.0, 3.0)).isEqualTo(-8.0);
        assertThat(LibreRounding.approxSub(5.0, -3.0)).isEqualTo(8.0);
        assertThat(LibreRounding.approxSub(0.0, 0.0)).isZero();
        assertThat(LibreRounding.approxSub(1.0, 0.0)).isEqualTo(1.0);
        assertThat(LibreRounding.approxSub(0.0, 1.0)).isEqualTo(-1.0);
    }

    @Test
    void moduloFollowsTheSignOfTheDivisorAndStaysInsideItsRange() {
        assertThat(LibreRounding.mod(5, 5)).isZero();
        assertThat(LibreRounding.mod(-5, 5)).isZero();
        assertThat(LibreRounding.mod(5, -5)).isZero();
        assertThat(LibreRounding.mod(-5, -5)).isZero();
        assertThat(LibreRounding.mod(3, 5)).isEqualTo(3.0);
        assertThat(LibreRounding.mod(-3, 5)).isEqualTo(2.0);
        assertThat(LibreRounding.mod(3, -5)).isEqualTo(-2.0);
        assertThat(LibreRounding.mod(-3, -5)).isEqualTo(-3.0);
        assertThat(LibreRounding.mod(0, 5)).isZero();
        assertThat(LibreRounding.mod(7.5, 2)).isEqualTo(1.5);
        assertThat(LibreRounding.mod(0.3, 0.1)).isZero();
        assertThat(LibreRounding.mod(1e308, 1e-10)).as("частка не скінченна: LibreOffice дає #VALUE!").isNull();
        assertThat(LibreRounding.mod(5, 1e-310)).isNull();
    }

    @Test
    void roundingHandlesZeroNonFiniteIntegersAndHugeDigitCounts() {
        assertThat(LibreRounding.round(0.0, 2, Mode.CORRECTED)).isZero();
        assertThat(LibreRounding.round(12345.0, 3, Mode.UP)).as("ціле з додатними знаками не змінюється").isEqualTo(12345.0);
        assertThat(LibreRounding.round(0x1p52 + 0.0, 2, Mode.DOWN)).isEqualTo(0x1p52);
        assertThat(LibreRounding.round(2.5, 0, Mode.CORRECTED)).isEqualTo(3.0);
        assertThat(LibreRounding.round(-2.5, 0, Mode.CORRECTED)).isEqualTo(-3.0);
        assertThat(LibreRounding.round(2.5, 0, Mode.DOWN)).isEqualTo(2.0);
        assertThat(LibreRounding.round(2.1, 0, Mode.UP)).isEqualTo(3.0);
        assertThat(LibreRounding.round(1234.5678, -2, Mode.CORRECTED)).isEqualTo(1200.0);
        assertThat(LibreRounding.round(1250.0, -2, Mode.CORRECTED)).isEqualTo(1300.0);
        assertThat(LibreRounding.round(1234.5678, 2, Mode.CORRECTED)).isEqualTo(1234.57);
        assertThat(LibreRounding.round(1234.5678, 2, Mode.DOWN)).isEqualTo(1234.56);
        assertThat(LibreRounding.round(1234.5611, 2, Mode.UP)).isEqualTo(1234.57);
        assertThat(LibreRounding.round(0.5, 400, Mode.CORRECTED)).as("більше знаків, ніж є, — число як є").isEqualTo(0.5);
        assertThat(LibreRounding.round(0.5, -400, Mode.UP)).as("10^400 не вміщується: нуль").isZero();
        assertThat(LibreRounding.round(5.0, -309, Mode.UP)).isZero();
        assertThat(LibreRounding.round(5.0, -308, Mode.UP)).isEqualTo(1e308);
        assertThat(LibreRounding.round(1e-5, 300, Mode.CORRECTED)).isEqualTo(1e-5);
        assertThat(LibreRounding.round(1.0 / 3, 16, Mode.CORRECTED)).isEqualTo(1.0 / 3);
        assertThat(LibreRounding.round(0.1 + 0.2, 15, Mode.CORRECTED)).isEqualTo(0.3);
    }

    @Test
    void roundNumberClampsAndTruncatesTheDigitCountAndPreRoundsUpAndDownToTwelveDigits() {
        assertThat(LibreRounding.roundNumber(2.5, 1e10, Mode.CORRECTED)).isEqualTo(2.5);
        assertThat(LibreRounding.roundNumber(2.5, -1e10, Mode.CORRECTED)).isZero();
        assertThat(LibreRounding.roundNumber(2.5, 32767, Mode.UP)).isEqualTo(2.5);
        assertThat(LibreRounding.roundNumber(2.5, 32768, Mode.UP)).isEqualTo(2.5);
        assertThat(LibreRounding.roundNumber(1234.5, -1.5, Mode.CORRECTED)).isEqualTo(1230.0);
        assertThat(LibreRounding.roundNumber(1234.5678, 1.9, Mode.CORRECTED)).isEqualTo(1234.6);
        assertThat(LibreRounding.roundNumber(1234.5678, -0.5, Mode.CORRECTED)).isEqualTo(1235.0);
        assertThat(LibreRounding.roundNumber(-0.47 + 0.53, 2, Mode.UP)).isEqualTo(0.06);
        assertThat(LibreRounding.roundNumber(8.06 - 8, 2, Mode.UP)).isEqualTo(0.06);
        assertThat(LibreRounding.roundNumber(0.1 + 0.2, 15, Mode.UP)).isEqualTo(0.300000000000001);
        assertThat(LibreRounding.roundNumber(2.0 / 3, 15, Mode.DOWN)).isEqualTo(0.666666666666666);
        assertThat(LibreRounding.roundNumber(4.0 / 3, 11, Mode.UP)).isEqualTo(1.33333333333);
        assertThat(LibreRounding.roundNumber(123456.789, 11, Mode.DOWN)).isEqualTo(123456.789);
        assertThat(LibreRounding.roundNumber(5.0, -308, Mode.UP)).isEqualTo(1e308);
        assertThat(LibreRounding.roundNumber(5.0, -309, Mode.UP)).isZero();
        assertThat(LibreRounding.roundNumber(1e-300, 2, Mode.UP)).isEqualTo(0.01);
        assertThat(LibreRounding.roundNumber(1e300 / 3, -299, Mode.UP)).isEqualTo(4e299);
    }

    @Test
    void approxValueLeavesLargeNumbersAndNumbersWithFewFractionalBitsUntouched() {
        double large = 3e12 + 0.123456789;
        assertThat(LibreRounding.approxValue(large)).as("понад 2^41 — як є").isEqualTo(large);
        double elevenBits = 0x1p40 + 0x1p-11;
        assertThat(LibreRounding.approxValue(elevenBits)).as("не більше 11 дробових біт — як є").isEqualTo(elevenBits);
        assertThat(LibreRounding.approxValue(0x1p40 + 0x1p-12)).as("12 біт — округлюється до 15 цифр").isEqualTo(0x1p40);
    }

    @Test
    void roundingKeepsTheSignOfZeroAndHandlesNumbersTooSmallOrTooLargeForThePowerOfTen() {
        assertThat(LibreRounding.round(0.0, -2, Mode.CORRECTED)).isEqualTo(0.0);
        assertThat(LibreRounding.round(1e-300, 400, Mode.CORRECTED)).isEqualTo(1e-300);
        assertThat(LibreRounding.round(-1e-300, 400, Mode.UP)).isEqualTo(-1e-300);
        assertThat(LibreRounding.round(0.5, -400, Mode.UP)).isEqualTo(0.0);
        assertThat(LibreRounding.round(0x1p62, -5, Mode.CORRECTED)).as("розряди, яких у числі немає, не обмежують від'ємні знаки").isEqualTo(4.6116860184274E18);
        assertThat(LibreRounding.round(1e20, 2, Mode.CORRECTED)).isEqualTo(1e20);
    }

    @Test
    void modAndRoundKeepTheDifferencesAndDigitsThatTheApproximationMustNotErase() {
        // різниця більша за поріг наближеної рівності лишається собою, а не стає нулем
        assertThat(LibreRounding.mod(2.000000000000007, 2.0)).isEqualTo(7.105427357601002E-15);
        // 10^308 множник ще скінченний: число лишається собою, а не стає #NUM!
        assertThat(LibreRounding.roundNumber(2.1, 308, Mode.CORRECTED)).isEqualTo(2.1);
        assertThat(LibreRounding.roundNumber(2.1, 309, Mode.CORRECTED)).isEqualTo(2.1);
    }

    @Test
    void roundingAnIntegerToZeroDigitsLeavesItAloneEvenAboveTheFifteenthDigit() {
        // ціле до нуля знаків лишається собою (мутація, що пропускає це правило, дає те саме: x + 0,5 має не більш ніж 11 дробових бітів,
        // тож наближення його не чіпає; тест фіксує поведінку, а не вбиває мутанта)
        assertThat(LibreRounding.roundNumber(1234567890123456.0, 0, Mode.CORRECTED)).isEqualTo(1234567890123456.0);
        assertThat(LibreRounding.round(1234567890123456.0, 0, Mode.CORRECTED)).isEqualTo(1234567890123456.0);
        assertThat(LibreRounding.round(4503599627370495.0, 0, Mode.CORRECTED)).isEqualTo(4503599627370495.0);
    }

    @Test
    void aProductFromTwoToThePowerFiftyTwoIsNotRoundedAgain() {
        // 71726170116355,11 × 100 = 7172617011635511 (непарне): додавання 0,5 округлилося б до парного 7172617011635512
        assertThat(LibreRounding.round(71726170116355.11, 2, Mode.CORRECTED)).isEqualTo(71726170116355.11);
        assertThat(LibreRounding.round(859655383579257.5, 1, Mode.CORRECTED)).isEqualTo(859655383579257.5);
    }

    @Test
    void roundingZeroToNegativeDigitsGivesPositiveZero() {
        assertThat(Double.doubleToRawLongBits(LibreRounding.round(0.0, -1, Mode.CORRECTED))).isZero();
        assertThat(Double.doubleToRawLongBits(LibreRounding.round(0.0, -1, Mode.UP))).isZero();
    }
}
