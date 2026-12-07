package formulaengine.eval.functions;

import formulaengine.eval.Arg;
import formulaengine.eval.Arg.Missing;
import formulaengine.eval.Arg.RangeArg;
import formulaengine.eval.Arg.Scalar;
import formulaengine.eval.EvalContext;
import formulaengine.parser.Ast;
import formulaengine.value.Conversions;
import formulaengine.value.EmptyValue;
import formulaengine.value.ErrorValue;
import formulaengine.value.NumberValue;
import formulaengine.value.Value;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

/** SUM (6.16.61), AVERAGE (6.18.3), MIN (6.18.48), MAX (6.18.45), COUNT (6.13.6), COUNTA, PRODUCT, MEDIAN, LARGE, SMALL. */
final class Aggregates {

    private Aggregates() {
    }

    static Arg sum(EvalContext ctx, List<Ast> args) {
        return aggregate(ctx, args, seq -> Results.number(seq.sum()));
    }

    static Arg average(EvalContext ctx, List<Ast> args) {
        return aggregate(ctx, args, seq -> seq.numbers.isEmpty()
                ? Results.error(ErrorValue.DIV0)
                : Results.number(seq.sum() / seq.numbers.size()));
    }

    static Arg min(EvalContext ctx, List<Ast> args) {
        return aggregate(ctx, args, seq -> Results.number(seq.numbers.stream().mapToDouble(d -> d).min().orElse(0)));
    }

    static Arg max(EvalContext ctx, List<Ast> args) {
        return aggregate(ctx, args, seq -> Results.number(seq.numbers.stream().mapToDouble(d -> d).max().orElse(0)));
    }

    /** PRODUCT: добуток чисел; без жодного числа — 0 (а не 1), як у LibreOffice. */
    static Arg product(EvalContext ctx, List<Ast> args) {
        return aggregate(ctx, args, seq -> {
            if (seq.numbers.isEmpty()) {
                return Results.number(0);
            }
            double product = 1;
            for (double n : seq.numbers) {
                product *= n;
            }
            return Results.number(product);
        });
    }

    /** MEDIAN: середнє двох середніх за порядком чисел, якщо їх парна кількість; без чисел — #NUM!. */
    static Arg median(EvalContext ctx, List<Ast> args) {
        return aggregate(ctx, args, seq -> {
            if (seq.numbers.isEmpty()) {
                return Results.error(ErrorValue.NUM);
            }
            List<Double> sorted = new ArrayList<>(seq.numbers);
            Collections.sort(sorted);
            int middle = sorted.size() / 2;
            return Results.number(sorted.size() % 2 == 1 ? sorted.get(middle) : (sorted.get(middle - 1) + sorted.get(middle)) / 2);
        });
    }

    /** LARGE(Data; K): K-те за величиною число діапазону; K округлюється вниз, поза [1; кількість чисел] — #NUM!. */
    static Arg large(EvalContext ctx, List<Ast> args) {
        return kth(ctx, args, true);
    }

    /** SMALL(Data; K): K-те від найменшого число діапазону; K як у LARGE. */
    static Arg small(EvalContext ctx, List<Ast> args) {
        return kth(ctx, args, false);
    }

    private static Arg kth(EvalContext ctx, List<Ast> args, boolean fromTop) {
        if (args.size() != 2) {
            return Results.WRONG_ARITY;
        }
        Arg data = ctx.eval(args.get(0));
        if (!(data instanceof RangeArg range)) {
            return Results.notARange(data);
        }
        NumberSequence sequence = NumberSequence.ofRange(range);
        if (sequence.firstError != null) {
            return Results.error(sequence.firstError);
        }
        Value k = Conversions.toNumber(ctx.scalarOf(args.get(1)));
        if (!(k instanceof NumberValue position)) {
            return Results.of(k);
        }
        double rank = fromTop ? LibreRounding.approxCeil(position.value()) : LibreRounding.approxFloor(position.value());
        if (rank < 1 || rank > sequence.numbers.size()) {
            return Results.error(ErrorValue.NUM);
        }
        List<Double> sorted = new ArrayList<>(sequence.numbers);
        Collections.sort(sorted);
        return Results.number(sorted.get(fromTop ? sorted.size() - (int) rank : (int) rank - 1));
    }

    /** Єдина агрегація, що не поширює помилки: рахує лише числа. */
    static Arg count(EvalContext ctx, List<Ast> args) {
        if (args.isEmpty()) {
            return NumberSequence.arityError();
        }
        return Results.number(NumberSequence.collect(ctx, args).numbers.size());
    }

    /** COUNTA: рахує все, що не порожнє: числа, текст (і порожній), логічні значення й помилки; пропущений аргумент не рахується. */
    static Arg counta(EvalContext ctx, List<Ast> args) {
        if (args.isEmpty()) {
            return Results.WRONG_ARITY;
        }
        int[] count = {0};
        for (Ast ast : args) {
            switch (ctx.eval(ast)) {
                case RangeArg range -> range.forEachValue(value -> {
                    if (!(value instanceof EmptyValue)) {
                        count[0]++;
                    }
                });
                case Scalar scalar -> count[0]++;
                case Missing missing -> { }
            }
        }
        return Results.number(count[0]);
    }

    private static Arg aggregate(EvalContext ctx, List<Ast> args, Function<NumberSequence, Arg> result) {
        if (args.isEmpty()) {
            return NumberSequence.arityError();
        }
        NumberSequence sequence = NumberSequence.collect(ctx, args);
        if (sequence.firstError != null) {
            return Results.error(sequence.firstError);
        }
        return result.apply(sequence);
    }
}
