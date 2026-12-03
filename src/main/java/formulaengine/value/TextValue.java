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
     * Єдине місце, де текст, побудований обчисленням, перевіряється на довжину: довший за {@link #MAX_LENGTH} стає
     * {@code #VALUE!}. Функції, що можуть будувати великий текст, спершу рахують довжину ({@link #fits}), а потім
     * будують його; ця перевірка — страховка для тих, чия довжина обмежена лише зверху.
     */
    public static Value computed(String text) {
        return text.length() <= MAX_LENGTH || length(text) <= MAX_LENGTH ? new TextValue(text) : ErrorValue.VALUE;
    }

    /** Чи вміщується текст такої довжини (у символах); рахується в {@code long}, щоб добуток не переповнювався. */
    public static boolean fits(long length) {
        return length <= MAX_LENGTH;
    }
}
