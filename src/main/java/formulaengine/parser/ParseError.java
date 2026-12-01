package formulaengine.parser;

/**
 * Помилка розбору: зміщення в рядку (з 0), вид помилки й англійське повідомлення. Це звичайний результат, а не виняток.
 * Вид дає інтерфейсу змогу показати власний текст або відрізнити перевищення обмеження від друкарської помилки,
 * не розбираючи повідомлення.
 */
public record ParseError(int position, Kind kind, String message) {

    public enum Kind {
        /** Формула не відповідає граматиці. */
        SYNTAX,
        /** Формула довша за {@link FormulaLimits#MAX_FORMULA_LENGTH}. */
        FORMULA_TOO_LONG,
        /** Виклики функцій вкладені глибше за {@link FormulaLimits#MAX_FUNCTION_NESTING}. */
        FUNCTIONS_TOO_DEEP,
        /** Вираз вкладений глибше за {@link FormulaLimits#MAX_NESTING}. */
        EXPRESSION_TOO_DEEP,
        /** У виклику більше за {@link FormulaLimits#MAX_ARGUMENTS} аргументів. */
        TOO_MANY_ARGUMENTS
    }
}
