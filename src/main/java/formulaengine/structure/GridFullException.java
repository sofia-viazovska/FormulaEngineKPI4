package formulaengine.structure;

/**
 * Вставка виштовхнула б непорожню клітинку за сітку аркуша. Це стан даних користувача, а не помилка програміста
 * (для неї лишається {@link IllegalArgumentException}): інтерфейс може показати «аркуш заповнений» і нічого не змінювати.
 */
public final class GridFullException extends IllegalStateException {

    public GridFullException(String message) {
        super(message);
    }
}
