package formulaengine.eval.functions;

import formulaengine.eval.Arg;
import formulaengine.eval.Arg.Missing;
import formulaengine.eval.Arg.RangeArg;
import formulaengine.eval.Arg.Scalar;
import formulaengine.eval.EvalContext;
import formulaengine.parser.Ast;
import formulaengine.ref.CellAddress;
import formulaengine.ref.RangeAddress;
import formulaengine.value.EmptyValue;
import formulaengine.value.ErrorValue;
import formulaengine.value.NumberValue;
import formulaengine.value.Value;
import java.util.List;

/**
 * SUMIF(Range; Criterion [; SumRange]) (6.16.62), AVERAGEIF з тими самими аргументами (середнє числових клітинок сум,
 * що збіглися з умовою; жодної — {@code #DIV/0!}) і COUNTIF(Range; Criterion). Діапазон сум береться від свого лівого
 * верхнього кута з геометрією діапазону умови (його залежності збирає {@code DependencyExtractor}). Помилка в сумованій
 * клітинці, що збіглася з умовою, поширюється. Результат не залежить від розміру використаної області (DEV-32).
 */
final class SumIf {

    private SumIf() {
    }

    static Arg sumif(EvalContext ctx, List<Ast> args) {
        return conditional(ctx, args, false);
    }

    static Arg averageif(EvalContext ctx, List<Ast> args) {
        return conditional(ctx, args, true);
    }

    /** COUNTIF(Range; Criterion): скільки клітинок діапазону збіглося; порожні поза використаною областю рахуються, якщо умова їх обирає. */
    static Arg countif(EvalContext ctx, List<Ast> args) {
        if (args.size() != 2) {
            return Results.WRONG_ARITY;
        }
        Arg rangeArg = ctx.eval(args.get(0));
        if (!(rangeArg instanceof RangeArg range)) {
            return rangeArg instanceof Scalar s && s.value() instanceof ErrorValue e ? Results.error(e) : Results.error(ErrorValue.VALUE);
        }
        Value criterionValue = ctx.scalarOf(args.get(1));
        if (criterionValue instanceof ErrorValue e) {
            return Results.error(e);
        }
        Criterion criterion = Criterion.of(criterionValue);
        long[] count = {0};
        range.forEachValue(cell -> count[0] += criterion.matches(cell) ? 1 : 0);
        RangeAddress box = range.clipped();
        long unvisited = range.address().cellCount() - (box == null ? 0 : box.cellCount());
        return Results.number(count[0] + (criterion.matchesEmpty() ? unvisited : 0));
    }

    private static Arg conditional(EvalContext ctx, List<Ast> args, boolean average) {
        if (args.size() < 2 || args.size() > 3) {
            return Results.WRONG_ARITY;
        }
        Arg rangeArg = ctx.eval(args.get(0));
        if (!(rangeArg instanceof RangeArg range)) {
            return rangeArg instanceof Scalar s && s.value() instanceof ErrorValue e ? Results.error(e) : Results.error(ErrorValue.VALUE);
        }
        Value criterionValue = ctx.scalarOf(args.get(1));
        if (criterionValue instanceof ErrorValue e) {
            return Results.error(e);
        }
        RangeArg sumRange = range;
        if (args.size() == 3) {
            Arg third = ctx.eval(args.get(2));
            if (third instanceof RangeArg r) {
                sumRange = r;
            } else if (!(third instanceof Missing)) {
                return third instanceof Scalar s && s.value() instanceof ErrorValue e ? Results.error(e) : Results.error(ErrorValue.VALUE);
            }
        }
        return sum(range, Criterion.of(criterionValue), sumRange, average);
    }

    /**
     * Проходить зміщення в логічному діапазоні умови по рядках. Клітинки поза використаною областю порожні: вони
     * важливі лише тоді, коли умова збігається з порожнім (<code>&lt;&gt;</code>), і тоді зміщення, для яких існує
     * непорожня клітинка сум, теж враховуються. Результат не залежить від того, наскільки велика використана область.
     */
    private static Arg sum(RangeArg range, Criterion criterion, RangeArg sums, boolean average) {
        RangeAddress box = range.clipped();
        int visibleColumns = box == null ? 0 : box.width();
        int visibleRows = box == null ? 0 : box.height();
        int columns = visibleColumns;
        int rows = visibleRows;
        int sumColumn = sums.address().topLeft().column();
        int sumRow = sums.address().topLeft().row();
        if (criterion.matchesEmpty()) {
            columns = Math.min(range.width(), Math.max(columns, sums.extent().column() - sumColumn + 1));
            rows = Math.min(range.height(), Math.max(rows, sums.extent().row() - sumRow + 1));
            boolean unvisited = range.width() > columns || range.height() > rows;
            boolean beyondGrid = range.width() > CellAddress.MAX_COLUMN - sumColumn + 1
                    || range.height() > CellAddress.MAX_ROW - sumRow + 1;
            if (unvisited && beyondGrid) {
                return Results.error(ErrorValue.REF);
            }
        }
        double total = 0;
        long numbers = 0;
        for (int dr = 0; dr < rows; dr++) {
            for (int dc = 0; dc < columns; dc++) {
                Value cell = dc < visibleColumns && dr < visibleRows
                        ? range.valueAt(range.address().topLeft().column() + dc, range.address().topLeft().row() + dr)
                        : EmptyValue.INSTANCE;
                if (!criterion.matches(cell)) {
                    continue;
                }
                int column = sumColumn + dc;
                int row = sumRow + dr;
                if (column > CellAddress.MAX_COLUMN || row > CellAddress.MAX_ROW) {
                    return Results.error(ErrorValue.REF);
                }
                Value summed = sums.valueAt(column, row);
                if (summed instanceof NumberValue n) {
                    total += n.value();
                    numbers++;
                } else if (summed instanceof ErrorValue e) {
                    return Results.error(e);
                }
            }
        }
        if (average) {
            return numbers == 0 ? Results.error(ErrorValue.DIV0) : Results.number(total / numbers);
        }
        return Results.number(total);
    }
}
