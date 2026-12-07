package formulaengine.eval.functions;

import formulaengine.eval.Arg;
import formulaengine.eval.Arg.RangeArg;
import formulaengine.eval.Arg.Scalar;
import formulaengine.eval.EvalContext;
import formulaengine.parser.Ast;
import formulaengine.ref.CellAddress;
import formulaengine.ref.RangeAddress;
import formulaengine.value.Comparison;
import formulaengine.value.Conversions;
import formulaengine.value.EmptyValue;
import formulaengine.value.ErrorValue;
import formulaengine.value.LogicalValue;
import formulaengine.value.NumberValue;
import formulaengine.value.TextValue;
import formulaengine.value.Value;
import java.util.List;
import java.util.OptionalInt;

/**
 * INDEX і MATCH доповнюють VLOOKUP. INDEX(Range; Row [; Column]) повертає клітинку діапазону;
 * для діапазону з одного рядка єдиний індекс — номер колонки. MATCH(Key; Range [; Type]) шукає ключ в одновимірному
 * діапазоні: 1 (за замовчуванням) — останнє значення не більше за ключ у зростаючому ряді, 0 — перший збіг, -1 — останнє
 * значення не менше за ключ у спадному ряді. Порівнюються лише значення одного типу, як у VLOOKUP.
 *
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
        double column = LibreRounding.approxFloor(columnNumber.value());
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
        OptionalInt row = sorted ? findSorted(table, key) : findExact(table, exactKey(key));
        if (row.isEmpty()) {
            return Results.error(ErrorValue.NA);
        }
        return Results.of(table.valueAt(table.address().topLeft().column() + (int) column - 1, row.getAsInt()));
    }

    static Arg index(EvalContext ctx, List<Ast> args) {
        if (args.size() < 2 || args.size() > 3) {
            return Results.WRONG_ARITY;
        }
        Arg first = ctx.eval(args.get(0));
        if (!(first instanceof RangeArg range)) {
            return rangeError(first);
        }
        Value rowValue = Conversions.toNumber(ctx.scalarOf(args.get(1)));
        if (!(rowValue instanceof NumberValue rowNumber)) {
            return Results.of(rowValue);
        }
        double row = LibreRounding.approxFloor(rowNumber.value());
        double column = 1;
        if (args.size() == 3) {
            Value columnValue = Conversions.toNumber(ctx.scalarOf(args.get(2)));
            if (!(columnValue instanceof NumberValue columnNumber)) {
                return Results.of(columnValue);
            }
            column = LibreRounding.approxFloor(columnNumber.value());
        } else if (range.height() == 1) {
            column = row;
            row = 1;
        } else if (range.width() > 1) {
            // без стовпця у двовимірному діапазоні результат — ціла стрічка, тобто масив, якого ми не підтримуємо
            return Results.error(ErrorValue.VALUE);
        }
        // нуль означає «увесь рядок (стовпець)»: коли в ньому одна клітинка, це й є результат (DEV-61); довших — масив, якого немає
        if (row == 0 && range.height() == 1) {
            row = 1;
        }
        if (column == 0 && range.width() == 1) {
            column = 1;
        }
        if (row < 1 || column < 1) {
            return Results.error(ErrorValue.VALUE);
        }
        if (row > range.height() || column > range.width()) {
            return Results.error(ErrorValue.REF);
        }
        // результат — посилання на клітинку, а не її значення: SUM(INDEX(...)) пропускає текст так само, як SUM(клітинка)
        CellAddress cell = new CellAddress(range.address().topLeft().column() + (int) column - 1,
                range.address().topLeft().row() + (int) row - 1);
        return new RangeArg(range.sheet(), new RangeAddress(cell, cell), range.extent(), range.reader());
    }

    static Arg match(EvalContext ctx, List<Ast> args) {
        if (args.size() < 2 || args.size() > 3) {
            return Results.WRONG_ARITY;
        }
        Value key = ctx.scalarOf(args.get(0));
        if (key instanceof ErrorValue e) {
            return Results.error(e);
        }
        Arg second = ctx.eval(args.get(1));
        if (!(second instanceof RangeArg range)) {
            return rangeError(second);
        }
        int direction = 1;
        if (args.size() == 3) {
            Value typeValue = Conversions.toNumber(ctx.scalarOf(args.get(2)));
            if (!(typeValue instanceof NumberValue typeNumber)) {
                return Results.of(typeValue);
            }
            // тип читається як ціле з відкиданням дробової частини (0,9 — точний пошук, −1,5 — як −1); модуль ≥ 2 — помилка (DEV-49)
            double type = typeNumber.value();
            double whole = type < 0 ? Math.ceil(type) : Math.floor(type);
            if (Math.abs(whole) >= 2) {
                return Results.error(ErrorValue.VALUE);
            }
            direction = (int) whole;
        }
        if (range.width() > 1 && range.height() > 1) {
            return Results.error(ErrorValue.NA);
        }
        boolean vertical = range.width() == 1;
        int length = vertical ? Math.min(range.height(), range.extent().row() - range.address().topLeft().row() + 1)
                : Math.min(range.width(), range.extent().column() - range.address().topLeft().column() + 1);
        int found = 0;
        for (int position = 1; position <= length; position++) {
            Value cell = range.valueAt(range.address().topLeft().column() + (vertical ? 0 : position - 1),
                    range.address().topLeft().row() + (vertical ? position - 1 : 0));
            OptionalInt c = Comparison.compareSameType(cell, exactKey(key));
            if (c.isEmpty()) {
                continue;
            }
            if (direction == 0) {
                if (c.getAsInt() == 0) {
                    return Results.number(position);
                }
            } else if (c.getAsInt() * direction > 0) {
                break; // ряд пішов у бік, де значення вже «перевищують» ключ
            } else {
                found = position;
            }
        }
        return found == 0 ? Results.error(ErrorValue.NA) : Results.number(found);
    }

    /** Порожній ключ пошуку читається як порожній текст і знаходить клітинку з {@code =""} (DEV-58, як у LibreOffice). */
    private static Value exactKey(Value key) {
        return key instanceof EmptyValue ? new TextValue("") : key;
    }

    /** Аргумент мав бути діапазоном: помилка зі скаляра проходить далі, інше — {@code #VALUE!}. */
    private static Arg rangeError(Arg arg) {
        return arg instanceof Scalar s && s.value() instanceof ErrorValue e ? Results.error(e) : Results.error(ErrorValue.VALUE);
    }

    private static int lastRow(RangeArg table) {
        return Math.min(table.address().bottomRight().row(), table.extent().row());
    }

    private static OptionalInt findExact(RangeArg table, Value key) {
        int column = table.address().topLeft().column();
        for (int row = table.address().topLeft().row(); row <= lastRow(table); row++) {
            OptionalInt c = Comparison.compareSameType(key, table.valueAt(column, row));
            if (c.isPresent() && c.getAsInt() == 0) {
                return OptionalInt.of(row);
            }
        }
        return OptionalInt.empty();
    }

    private static OptionalInt findSorted(RangeArg table, Value key) {
        int column = table.address().topLeft().column();
        OptionalInt found = OptionalInt.empty();
        for (int row = table.address().topLeft().row(); row <= lastRow(table); row++) {
            OptionalInt c = Comparison.compareSameType(table.valueAt(column, row), key);
            if (c.isEmpty()) {
                continue;
            }
            if (c.getAsInt() > 0) {
                break;
            }
            found = OptionalInt.of(row);
        }
        return found;
    }
}
