package formulaengine.structure;

import formulaengine.parser.Ast.Part;
import formulaengine.ref.CellAddress;

/** Вісь, уздовж якої вставляють чи видаляють: рядки або колонки. */
public enum Axis {
    ROW, COLUMN;

    public int max() {
        return this == ROW ? CellAddress.MAX_ROW : CellAddress.MAX_COLUMN;
    }

    public int of(CellAddress address) {
        return this == ROW ? address.row() : address.column();
    }

    /** Індекс частини посилання вздовж осі; {@code null} для цілих колонок (вісь рядків) і навпаки. */
    public Integer of(Part part) {
        return this == ROW ? part.row() : part.column();
    }

    public Part with(Part part, int index) {
        return this == ROW
                ? new Part(part.column(), part.columnAbsolute(), index, part.rowAbsolute())
                : new Part(index, part.columnAbsolute(), part.row(), part.rowAbsolute());
    }

    public CellAddress with(CellAddress address, int index) {
        return this == ROW ? new CellAddress(address.column(), index) : new CellAddress(index, address.row());
    }
}
