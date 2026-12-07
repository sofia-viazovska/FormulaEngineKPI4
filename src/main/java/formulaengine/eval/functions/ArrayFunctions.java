package formulaengine.eval.functions;

import formulaengine.eval.Arg;
import formulaengine.eval.Arg.RangeArg;
import formulaengine.eval.EvalContext;
import formulaengine.parser.Ast;
import formulaengine.ref.RangeAddress;
import formulaengine.value.Conversions;
import formulaengine.value.ErrorValue;
import formulaengine.value.NumberValue;
import formulaengine.value.Value;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** SUMPRODUCT і RANK: функції, що працюють із позицією клітинки в діапазоні, а не лише з набором чисел. */
final class ArrayFunctions {

    private ArrayFunctions() {
    }

    /**
     * SUMPRODUCT(Range1; Range2; ...): сума добутків клітинок, що стоять на однакових позиціях. Усі аргументи — діапазони
     * однакових розмірів (інакше #VALUE!); нечислові й порожні клітинки дають 0; перша помилка поширюється. Порожні клітинки
     * не зберігаються, тож цілі колонки коштують стільки, скільки в них заповнених клітинок.
     */
    static Arg sumproduct(EvalContext ctx, List<Ast> args) {
        if (args.isEmpty()) {
            return Results.WRONG_ARITY;
        }
        List<RangeArg> ranges = new ArrayList<>();
        for (Ast ast : args) {
            Arg arg = ctx.eval(ast);
            if (!(arg instanceof RangeArg range)) {
                return Results.notARange(arg);
            }
            ranges.add(range);
        }
        for (RangeArg range : ranges) {
            if (range.width() != ranges.get(0).width() || range.height() != ranges.get(0).height()) {
                return Results.error(ErrorValue.VALUE);
            }
        }
        ErrorValue[] firstError = new ErrorValue[1];
        List<Map<Long, Double>> grids = new ArrayList<>();
        for (RangeArg range : ranges) {
            grids.add(numbersByPosition(range, firstError));
        }
        if (firstError[0] != null) {
            return Results.error(firstError[0]);
        }
        double total = 0;
        for (Map.Entry<Long, Double> cell : grids.get(0).entrySet()) {
            double product = cell.getValue();
            for (int i = 1; i < grids.size(); i++) {
                Double other = grids.get(i).get(cell.getKey());
                product = other == null ? 0 : product * other;
            }
            total += product;
        }
        return Results.number(total);
    }

    /** Числа діапазону за позицією відносно його кута (рядок * ширина + колонка), впорядковані за нею, тож SUMPRODUCT додає в тому ж порядку, що й SUM; перша помилка запам'ятовується. */
    private static Map<Long, Double> numbersByPosition(RangeArg range, ErrorValue[] firstError) {
        Map<Long, Double> numbers = new TreeMap<>(); // за зростанням позиції: порядок додавання не залежить від хешів
        RangeAddress box = range.clipped();
        if (box == null) {
            return numbers;
        }
        List<Value> values = range.reader().read(range.sheet(), box);
        for (int i = 0; i < values.size(); i++) {
            Value value = values.get(i);
            if (value instanceof NumberValue n) {
                // діапазон обрізається лише знизу й справа, тож лівий верхній кут збігається з кутом аргумента
                long row = i / box.width();
                long column = i % box.width();
                numbers.put(row * range.width() + column, n.value());
            } else if (value instanceof ErrorValue error && firstError[0] == null) {
                firstError[0] = error;
            }
        }
        return numbers;
    }

    /**
     * RANK(Value; Data [; Order]): місце числа в діапазоні; за замовчуванням від найбільшого (Order = 0), будь-який інший
     * Order — від найменшого. Однакові числа мають однакове місце; якщо числа в діапазоні немає — #N/A.
     */
    static Arg rank(EvalContext ctx, List<Ast> args) {
        if (args.size() < 2 || args.size() > 3) {
            return Results.WRONG_ARITY;
        }
        Value target = Conversions.toNumber(ctx.scalarOf(args.get(0)));
        if (!(target instanceof NumberValue wanted)) {
            return Results.of(target);
        }
        Arg data = ctx.eval(args.get(1));
        if (!(data instanceof RangeArg range)) {
            return Results.notARange(data);
        }
        boolean ascending = false;
        if (args.size() == 3) {
            Value order = Conversions.toNumber(ctx.scalarOf(args.get(2)));
            if (!(order instanceof NumberValue o)) {
                return Results.of(order);
            }
            ascending = o.value() != 0;
        }
        NumberSequence sequence = NumberSequence.ofRange(range);
        if (sequence.firstError != null) {
            return Results.error(sequence.firstError);
        }
        int ahead = 0;
        boolean found = false;
        for (double number : sequence.numbers) {
            found |= number == wanted.value();
            if (ascending ? number < wanted.value() : number > wanted.value()) {
                ahead++;
            }
        }
        return found ? Results.number(ahead + 1) : Results.error(ErrorValue.NA);
    }
}
