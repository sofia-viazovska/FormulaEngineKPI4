package formulaengine.eval.functions;

import formulaengine.eval.Arg;
import formulaengine.eval.Arg.Missing;
import formulaengine.eval.Arg.RangeArg;
import formulaengine.eval.Arg.Scalar;
import formulaengine.eval.EvalContext;
import formulaengine.parser.Ast;
import formulaengine.ref.CellAddress;
import formulaengine.value.ErrorValue;
import formulaengine.value.NumberValue;
import formulaengine.value.Value;
import java.util.List;

/**
 * SUMIF(Range; Criterion [; SumRange]) (6.16.62). Діапазон сум береться від свого лівого верхнього кута
 * з геометрією діапазону умови. Помилка в сумованій клітинці, що збіглася з умовою, поширюється.
 */
final class SumIf {

    private SumIf() {
    }

    static Arg sumif(EvalContext ctx, List<Ast> args) {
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
        Criterion criterion = Criterion.of(criterionValue);
        double[] total = {0};
        ErrorValue[] failure = {null};
        RangeArg sums = sumRange;
        range.forEachCell((address, value) -> {
            if (failure[0] != null || !criterion.matches(value)) {
                return;
            }
            int column = sums.address().topLeft().column() + address.column() - range.address().topLeft().column();
            int row = sums.address().topLeft().row() + address.row() - range.address().topLeft().row();
            if (column > CellAddress.MAX_COLUMN || row > CellAddress.MAX_ROW) {
                failure[0] = ErrorValue.REF;
                return;
            }
            Value summed = sums.valueAt(column, row);
            if (summed instanceof NumberValue n) {
                total[0] += n.value();
            } else if (summed instanceof ErrorValue e) {
                failure[0] = e;
            }
        });
        return failure[0] != null ? Results.error(failure[0]) : Results.number(total[0]);
    }
}
