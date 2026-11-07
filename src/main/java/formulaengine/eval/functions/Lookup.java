package formulaengine.eval.functions;

import formulaengine.eval.Arg;
import formulaengine.eval.Arg.RangeArg;
import formulaengine.eval.Arg.Scalar;
import formulaengine.eval.EvalContext;
import formulaengine.parser.Ast;
import formulaengine.value.Comparison;
import formulaengine.value.Conversions;
import formulaengine.value.EmptyValue;
import formulaengine.value.ErrorValue;
import formulaengine.value.LogicalValue;
import formulaengine.value.NumberValue;
import formulaengine.value.Value;
import java.util.List;
import java.util.OptionalInt;

/**
 * VLOOKUP(Key; Table; Column [; Sorted]) (6.14.12). Сортований пошук (за замовчуванням) бере останній рядок,
 * перший стовпець якого не перевищує ключ, і зупиняється на першому більшому. Точний бере перший збіг зверху.
 * Порівнюються лише значення одного типу: текст проти числа в даних — не збіг.
 */
final class Lookup {

    private Lookup() {
    }

    static Arg vlookup(EvalContext ctx, List<Ast> args) {
        if (args.size() < 3 || args.size() > 4) {
            return Results.WRONG_ARITY;
        }
        Value key = ctx.scalarOf(args.get(0));
        if (key instanceof ErrorValue e) {
            return Results.error(e);
        }
        Arg tableArg = ctx.eval(args.get(1));
        if (!(tableArg instanceof RangeArg table)) {
            return tableArg instanceof Scalar s && s.value() instanceof ErrorValue e ? Results.error(e) : Results.error(ErrorValue.VALUE);
        }
        Value columnValue = Conversions.toNumber(ctx.scalarOf(args.get(2)));
        if (!(columnValue instanceof NumberValue columnNumber)) {
            return Results.of(columnValue);
        }
        double column = Math.floor(columnNumber.value());
        if (column < 1) {
            return Results.error(ErrorValue.VALUE);
        }
        if (column > table.width()) {
            return Results.error(ErrorValue.REF);
        }
        boolean sorted = true;
        if (args.size() == 4) {
            Value flag = Conversions.toLogical(ctx.scalarOf(args.get(3)));
            if (!(flag instanceof LogicalValue l)) {
                return Results.of(flag);
            }
            sorted = l.value();
        }
        int row = sorted ? findSorted(table, key) : findExact(table, key);
        if (row < 0) {
            return Results.error(ErrorValue.NA);
        }
        return Results.of(table.valueAt(table.address().topLeft().column() + (int) column - 1, row));
    }

    private static int lastRow(RangeArg table) {
        return Math.min(table.address().bottomRight().row(), table.extent().row());
    }

    private static int findExact(RangeArg table, Value key) {
        int column = table.address().topLeft().column();
        for (int row = table.address().topLeft().row(); row <= lastRow(table); row++) {
            OptionalInt c = Comparison.compareSameType(key, table.valueAt(column, row));
            if (c.isPresent() && c.getAsInt() == 0) {
                return row;
            }
        }
        return -1;
    }

    private static int findSorted(RangeArg table, Value key) {
        int column = table.address().topLeft().column();
        int found = -1;
        for (int row = table.address().topLeft().row(); row <= lastRow(table); row++) {
            Value cell = table.valueAt(column, row);
            if (cell instanceof EmptyValue || cell instanceof ErrorValue) {
                continue;
            }
            OptionalInt c = Comparison.compareSameType(cell, key);
            if (c.isEmpty()) {
                continue;
            }
            if (c.getAsInt() > 0) {
                break;
            }
            found = row;
        }
        return found;
    }
}
