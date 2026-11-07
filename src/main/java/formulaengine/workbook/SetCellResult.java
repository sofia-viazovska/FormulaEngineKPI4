package formulaengine.workbook;

import formulaengine.parser.ParseError;

/** Результат запису клітинки: прийнято (з переліком змін) або відхилено через помилку в формулі — тоді нічого не змінилось. */
public sealed interface SetCellResult {

    record Accepted(ChangeSet changes) implements SetCellResult {
    }

    record Rejected(ParseError error) implements SetCellResult {
    }

    default boolean isAccepted() {
        return this instanceof Accepted;
    }
}
