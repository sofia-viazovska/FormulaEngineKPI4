package formulaengine.eval.functions;

import formulaengine.eval.Arg;
import formulaengine.eval.EvalContext;
import formulaengine.parser.Ast;
import formulaengine.value.ErrorValue;
import java.util.List;
import java.util.function.Function;

/** SUM (6.16.61), AVERAGE (6.18.3), MIN (6.18.48), MAX (6.18.45), COUNT (6.13.6). */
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

    /** Єдина агрегація, що не поширює помилки: рахує лише числа. */
    static Arg count(EvalContext ctx, List<Ast> args) {
        if (args.isEmpty()) {
            return NumberSequence.arityError();
        }
        return Results.number(NumberSequence.collect(ctx, args).numbers.size());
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
