package formulaengine.workbook;

import formulaengine.journal.Edit;
import formulaengine.ref.CellRef;
import formulaengine.version.UnknownVersionException;
import formulaengine.version.VersionId;
import formulaengine.version.VersionInfo;
import formulaengine.version.VersionStore;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Іменовані версії книги: збереження поточного введеного тексту, список, різниця між двома версіями (або версією
 * і поточним станом) і відновлення. Відновлення — звичайна операція журналу: одна подія, один крок скасування,
 * історія не переписується. Аркуші не видаляються, тому після відновлення аркуші, створені пізніше за версію, лишаються порожніми.
 */
public final class Versions {

    private final Workbook book;
    private VersionStore store;

    Versions(Workbook book, VersionStore store) {
        this.book = book;
        this.store = store;
    }

    VersionStore store() {
        return store;
    }

    void adopt(VersionStore loaded) {
        this.store = loaded;
    }

    /** Ідентифікатор поточного стану, який можна передати в {@link #diff}. */
    public VersionId current() {
        return VersionId.CURRENT;
    }

    /**
     * Зберігає введений текст усіх клітинок під назвою.
     *
     * @throws IllegalArgumentException порожня назва
     * @throws IllegalStateException викликано всередині транзакції
     */
    public VersionId save(String name) {
        book.requireNoTransaction("save a version");
        return store.save(name, book.inputs());
    }

    public List<VersionInfo> list() {
        return store.list();
    }

    /**
     * Що треба змінити в {@code a}, щоб отримати {@code b}: клітинки, чий введений текст різний, за аркушем, рядком і колонкою.
     *
     * @throws formulaengine.version.UnknownVersionException такої версії немає
     */
    public List<Edit> diff(VersionId a, VersionId b) {
        return VersionStore.diff(stateOf(a), stateOf(b));
    }

    /**
     * Повертає введений текст усіх клітинок до стану версії однією операцією.
     *
     * @throws formulaengine.version.UnknownVersionException такої версії немає; книга не змінюється
     */
    public void restore(VersionId id) {
        Objects.requireNonNull(id, "id");
        if (id.isCurrent()) {
            throw new UnknownVersionException(id); // поточний стан відновлювати нема до чого
        }
        Map<CellRef, String> target = stateOf(id);
        List<Edit> edits = VersionStore.diff(book.inputs(), target);
        book.applyRestore("Restore " + id, edits);
    }

    private Map<CellRef, String> stateOf(VersionId id) {
        Objects.requireNonNull(id, "id");
        return id.isCurrent() ? book.inputs() : store.stateOf(id);
    }
}
