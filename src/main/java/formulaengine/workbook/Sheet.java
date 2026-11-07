package formulaengine.workbook;

import formulaengine.ref.CellAddress;
import formulaengine.ref.RangeAddress;
import formulaengine.structure.Axis;
import formulaengine.value.Value;
import java.util.Map;
import java.util.Objects;

/** Аркуш книги: вузький фасад над {@link Workbook}, прив'язаний до імені. */
public final class Sheet {

    private final Workbook workbook;
    private final String name;

    Sheet(Workbook workbook, String name) {
        this.workbook = workbook;
        this.name = name;
    }

    public String name() {
        return name;
    }

    /** @param input текст користувача: число, текст або формула, що починається з «=» */
    public SetCellResult setCell(CellAddress address, String input) {
        return workbook.setCell(name, Objects.requireNonNull(address, "address"), input);
    }

    public SetCellResult setCell(String a1, String input) {
        return setCell(CellAddress.of(a1), input);
    }

    public SetCellResult clear(CellAddress address) {
        return setCell(address, "");
    }

    public CellView getCell(CellAddress address) {
        return workbook.view(name, Objects.requireNonNull(address, "address"));
    }

    public CellView getCell(String a1) {
        return getCell(CellAddress.of(a1));
    }

    public Value getValue(CellAddress address) {
        return getCell(address).value();
    }

    public Value getValue(String a1) {
        return getValue(CellAddress.of(a1));
    }

    /** Усі непорожні клітинки, рядок за рядком: для відображення аркуша й збереження. */
    public Map<CellAddress, CellView> cells() {
        return workbook.cells(name);
    }

    // ---- структурні операції: кожна — одна операція журналу, одна подія

    /** Вставляє {@code count} порожніх рядків перед рядком {@code at}; посилання на всіх аркушах зсуваються. */
    public ChangeSet insertRows(int at, int count) {
        return workbook.insert(Axis.ROW, name, at, count);
    }

    /** Видаляє рядки; посилання на видалені клітинки стають {@code [#REF!]}, діапазони стискаються. */
    public ChangeSet deleteRows(int at, int count) {
        return workbook.delete(Axis.ROW, name, at, count);
    }

    public ChangeSet insertColumns(int at, int count) {
        return workbook.insert(Axis.COLUMN, name, at, count);
    }

    public ChangeSet deleteColumns(int at, int count) {
        return workbook.delete(Axis.COLUMN, name, at, count);
    }

    /** Автозаповнення: клітинки {@code target} беруть вміст {@code source}, що повторюється; відносні посилання зсуваються. */
    public ChangeSet fill(RangeAddress source, RangeAddress target) {
        return workbook.fill(name, source, target);
    }
}
