package formulaengine.workbook;

import formulaengine.parser.ParseError;

/**
 * Результат запису клітинки: прийнято (з переліком змін), прийнято всередині транзакції (зміни стануть відомі, коли
 * транзакція завершиться, їх повертає {@code transaction}) або відхилено через помилку в формулі — тоді нічого не змінилось.
 */
public sealed interface SetCellResult {

    record Accepted(ChangeSet changes) implements SetCellResult {
    }

    /** Запис прийнято, але зміни ще невідомі: його зафіксує зовнішня транзакція. */
    record Deferred() implements SetCellResult {
    }

    record Rejected(ParseError error) implements SetCellResult {
    }

    /** {@code true}, якщо запис прийнято (одразу чи в межах транзакції). */
    default boolean isAccepted() {
        return !(this instanceof Rejected);
    }
}
