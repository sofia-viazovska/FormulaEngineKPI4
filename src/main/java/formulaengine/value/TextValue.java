package formulaengine.value;

import java.util.Objects;

/** Текстове значення; null не допускається. */
public record TextValue(String value) implements Value {

    /** Найбільша довжина тексту, який будує рушій, у символах Unicode (кодових точках), DEV-53. */
    public static final int MAX_LENGTH = 32_767;

    public TextValue {
        Objects.requireNonNull(value, "value");
    }

    /** Довжина в символах Unicode: символ поза BMP — один, хоч Java зберігає його як дві кодові одиниці. */
    public static int length(String text) {
        return text.codePointCount(0, text.length());
    }

    /**
     * Перевірка довжини тексту, побудованого функцією: довший за {@link #MAX_LENGTH} стає {@code #VALUE!}. Її викликає
     * реєстр функцій для результату кожної функції, тож окрема функція про ліміт не знає; функції, що можуть
     * побудувати величезний текст, спершу рахують довжину ({@link #fits}) і не будують його, якщо він не вміститься.
     */
    public static Value computed(String text) {
        return text.length() <= MAX_LENGTH || length(text) <= MAX_LENGTH ? new TextValue(text) : ErrorValue.VALUE;
    }

    /** Чи вміщується текст такої довжини (у символах); рахується в {@code long}, щоб добуток не переповнювався. */
    public static boolean fits(long length) {
        return length <= MAX_LENGTH;
    }

    /**
     * Чи може текст довжиною {@code utf16Length} одиниць UTF-16 вміститися в ліміт. Кодових точок не менше, ніж половина
     * одиниць, і не більше, ніж одиниць (різниця — пари, які утворюються на стиках зі сторонніх сурогатів: розділена
     * пара склеюється, коли текст будується з частин). Тож відповідь «ні» остаточна, а «так» ще не гарантія: точну
     * довжину перевіряє {@link #computed} на виході. Так довжина результату рахується до його побудови, не помиляючись на стиках.
     */
    public static boolean mayFit(long utf16Length) {
        return (utf16Length + 1) / 2 <= MAX_LENGTH;
    }
}
