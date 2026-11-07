package formulaengine.structure;

import formulaengine.parser.Ast;
import formulaengine.parser.Ast.Part;
import formulaengine.ref.CellAddress;

/** Перенесення формули на інше місце (автозаповнення): відносні частини посилань зсуваються, абсолютні (з {@code $}) стоять. */
final class Translate {

    private final int columns;
    private final int rows;

    Translate(int columns, int rows) {
        this.columns = columns;
        this.rows = rows;
    }

    Ast reference(Ast.Reference ref) {
        Part from = part(ref.from());
        Part to = ref.to() == null ? null : part(ref.to());
        if (from == null || (ref.to() != null && to == null)) {
            return new Ast.BrokenRef();
        }
        return new Ast.Reference(ref.sheet(), ref.sheetAbsolute(), from, to);
    }

    /** {@code null}, якщо зсунута частина вийшла за межі сітки. */
    private Part part(Part part) {
        Integer column = part.column();
        Integer row = part.row();
        if (column != null && !part.columnAbsolute()) {
            column += columns;
        }
        if (row != null && !part.rowAbsolute()) {
            row += rows;
        }
        boolean inside = (column == null || (column >= 1 && column <= CellAddress.MAX_COLUMN))
                && (row == null || (row >= 1 && row <= CellAddress.MAX_ROW));
        return inside ? new Part(column, part.columnAbsolute(), row, part.rowAbsolute()) : null;
    }
}
