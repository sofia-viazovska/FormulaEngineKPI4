package formulaengine.parser;

/** Ліміти розбору. Перші три — мінімум зі специфікації (3.7), який ми беремо як максимум; решта захищає від глибокої рекурсії. */
public final class FormulaLimits {

    public static final int MAX_FORMULA_LENGTH = 1024; // у символах (кодових точках), див. length(String)
    public static final int MAX_ARGUMENTS = 30;
    public static final int MAX_FUNCTION_NESTING = 7;
    /** Глибина вкладених дужок і ланцюжка префіксних знаків. */
    public static final int MAX_NESTING = 64;

    /** Довжина формули в символах (кодових точках Unicode, а не одиницях UTF-16), як у {@code TextValue.length}. */
    public static int length(String formula) {
        return formula.codePointCount(0, formula.length());
    }

    private FormulaLimits() {
    }
}
