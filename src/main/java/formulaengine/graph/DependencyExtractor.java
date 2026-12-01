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
 * кута третього, тож залежність береться саме такою, а не тією, що написана у формулі (див. {@link #collectSumIf}).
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

    /** Функції, чия область сум має форму діапазону умови (SUMIF, AVERAGEIF). */
    private static final Set<String> SUM_SHAPED = Set.of("SUMIF", "AVERAGEIF");

    private static void collectCall(Ast.Call call, String sheet, Set<Dependency> out) {
        List<Ast> args = call.args();
        if (SUM_SHAPED.contains(call.name()) && args.size() == 3) {
            collectSumIf(args, sheet, out);
            return;
        }
        for (Ast arg : args) {
            collect(arg, sheet, out);
        }
    }

    /**
     * Область сум {@code SUMIF} має форму діапазону умови від лівого верхнього кута третього аргумента. Коли обидва
     * аргументи — прямі посилання, це один прямокутник. Якщо хоч один з них — вираз (діапазон приходить з гілки
     * {@code IF}), форма й кут залежать від значень, тож беруться всі пари «кут × форма» з посилань у цих виразах.
     */
    private static void collectSumIf(List<Ast> args, String sheet, Set<Dependency> out) {
        Ast criteria = args.get(0);
        Ast sums = args.get(2);
        collect(criteria, sheet, out);
        collect(args.get(1), sheet, out);
        if (!(sums instanceof Ast.Reference)) {
            collect(sums, sheet, out);
        }
        Set<Dependency> shapes = new LinkedHashSet<>();
        Set<Dependency> origins = new LinkedHashSet<>();
        collect(criteria, sheet, shapes);
        collect(sums, sheet, origins);
        for (Dependency origin : origins) {
            for (Dependency shape : shapes) {
                out.add(new Dependency(origin.sheet(), sameShapeAt(origin.range().topLeft(), shape.range())));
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
