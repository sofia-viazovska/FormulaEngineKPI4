package formulaengine.structure;

/**
 * Структурна правка переписала б збережену формулу довше за межу розбору (DEV-06). Це стан даних користувача, а не
 * помилка програміста, як і {@link GridFullException}: книга лишається без змін, а інтерфейс може сказати, яку клітинку
 * треба скоротити.
 */
public final class FormulaTooLongException extends IllegalStateException {

    public FormulaTooLongException(String message) {
        super(message);
    }
}
