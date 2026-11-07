package formulaengine.graph;

import formulaengine.parser.Ast;
import formulaengine.ref.CellAddress;
import formulaengine.ref.RangeAddress;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Збирає з дерева формули всі області, від яких вона залежить. Це надмножина реально прочитаних клітинок:
 * гілки {@code IF} враховуються обидві, щоб цикл не залежав від значень.
 * Особливий випадок — третій аргумент {@code SUMIF}: сумується область форми першого аргумента від лівого верхнього
 * кута третього, тож залежність береться саме такою, а не тією, що написана у формулі.
 */
public final class DependencyExtractor {

    private DependencyExtractor() {
    }

    /** @param sheet аркуш формули: посилання без аркуша належать йому */
    public static List<Dependency> extract(Ast ast, String sheet) {
        Set<Dependency> found = new LinkedHashSet<>();
        collect(ast, sheet, found);
        return new ArrayList<>(found);
    }

    private static void collect(Ast node, String sheet, Set<Dependency> out) {
        switch (node) {
            case Ast.Reference ref -> out.add(new Dependency(sheetOf(ref, sheet), ref.toRange()));
            case Ast.Unary u -> collect(u.operand(), sheet, out);
            case Ast.Percent p -> collect(p.operand(), sheet, out);
            case Ast.Binary b -> {
                collect(b.left(), sheet, out);
                collect(b.right(), sheet, out);
            }
            case Ast.Call call -> collectCall(call, sheet, out);
            case Ast.NumberLit n -> { }
            case Ast.TextLit t -> { }
            case Ast.BrokenRef b -> { }
            case Ast.EmptyArg e -> { }
        }
    }

    private static void collectCall(Ast.Call call, String sheet, Set<Dependency> out) {
        List<Ast> args = call.args();
        boolean shaped = call.name().equals("SUMIF") && args.size() == 3
                && args.get(0) instanceof Ast.Reference && args.get(2) instanceof Ast.Reference;
        for (int i = 0; i < args.size(); i++) {
            if (shaped && i == 2) {
                Ast.Reference criteria = (Ast.Reference) args.get(0);
                Ast.Reference sums = (Ast.Reference) args.get(2);
                out.add(new Dependency(sheetOf(sums, sheet), sameShapeAt(sums.toRange().topLeft(), criteria.toRange())));
            } else {
                collect(args.get(i), sheet, out);
            }
        }
    }

    private static RangeAddress sameShapeAt(CellAddress topLeft, RangeAddress shape) {
        int right = (int) Math.min((long) topLeft.column() + shape.width() - 1, CellAddress.MAX_COLUMN);
        int bottom = (int) Math.min((long) topLeft.row() + shape.height() - 1, CellAddress.MAX_ROW);
        return new RangeAddress(topLeft, new CellAddress(right, bottom));
    }

    private static String sheetOf(Ast.Reference ref, String current) {
        return ref.sheet() == null ? current : ref.sheet();
    }
}
