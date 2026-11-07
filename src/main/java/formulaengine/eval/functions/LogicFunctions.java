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
import formulaengine.value.LogicalValue;
import formulaengine.value.NumberValue;
import formulaengine.value.Value;
import java.util.ArrayList;
import java.util.List;

/** IF (6.15.4), AND (6.15.2), OR (6.15.8), ISERROR (6.13.16), ISBLANK (6.13.14), TRUE (6.15.9), FALSE (6.15.3). */
final class LogicFunctions {

    private LogicFunctions() {
    }

    /**
     * Ліниво: обчислюється лише одна гілка. Відсутня гілка IfTrue дає TRUE, відсутня IfFalse — FALSE,
     * а присутня, але порожня ({@code IF(a;;b)}) — 0.
     */
    static Arg ifFunction(EvalContext ctx, List<Ast> args) {
        int n = args.size();
        if (n < 1 || n > 3) {
            return Results.WRONG_ARITY;
        }
        Value condition = Conversions.toLogical(ctx.scalarOf(args.get(0)));
        if (!(condition instanceof LogicalValue logical)) {
            return Results.of(condition);
        }
        if (logical.value()) {
            return n >= 2 ? branch(ctx, args.get(1)) : Results.logical(true);
        }
        return n == 3 ? branch(ctx, args.get(2)) : Results.logical(false);
    }

    private static Arg branch(EvalContext ctx, Ast node) {
        Arg result = ctx.eval(node);
        return result instanceof Missing ? Results.number(0) : result;
    }

    static Arg and(EvalContext ctx, List<Ast> args) {
        return fold(ctx, args, true);
    }

    static Arg or(EvalContext ctx, List<Ast> args) {
        return fold(ctx, args, false);
    }

    /**
     * З посилань беруться логічні значення й числа (ненульове число — TRUE), текст і порожні клітинки пропускаються;
     * значення напряму конвертуються в Logical. Якщо жодного значення не знайшлося — {@code #VALUE!}.
     */
    private static Arg fold(EvalContext ctx, List<Ast> args, boolean isAnd) {
        if (args.isEmpty()) {
            return Results.WRONG_ARITY;
        }
        List<Boolean> values = new ArrayList<>();
        ErrorValue[] failure = {null};
        for (Ast ast : args) {
            switch (ctx.eval(ast)) {
                case RangeArg range -> range.forEachCell((address, v) -> {
                    if (v instanceof LogicalValue l) {
                        values.add(l.value());
                    } else if (v instanceof NumberValue num) {
                        values.add(num.value() != 0);
                    } else if (v instanceof ErrorValue e && failure[0] == null) {
                        failure[0] = e;
                    }
                });
                case Scalar scalar -> direct(scalar.value(), values, failure);
                case Missing missing -> values.add(false);
            }
            if (failure[0] != null) {
                return Results.error(failure[0]);
            }
        }
        if (values.isEmpty()) {
            return Results.error(ErrorValue.VALUE);
        }
        return Results.logical(isAnd ? values.stream().allMatch(b -> b) : values.stream().anyMatch(b -> b));
    }

    private static void direct(Value value, List<Boolean> values, ErrorValue[] failure) {
        Value converted = Conversions.toLogical(value);
        if (converted instanceof LogicalValue l) {
            values.add(l.value());
        } else if (failure[0] == null) {
            failure[0] = (ErrorValue) converted;
        }
    }

    /** Єдиний перехоплювач помилок: TRUE для будь-якої, зокрема #N/A. */
    static Arg isError(EvalContext ctx, List<Ast> args) {
        if (args.size() != 1) {
            return Results.WRONG_ARITY;
        }
        return Results.logical(ctx.scalarOf(args.get(0)) instanceof ErrorValue);
    }

    /** Порожній рядок не є blank; помилка в аргументі не поширюється. */
    static Arg isBlank(EvalContext ctx, List<Ast> args) {
        if (args.size() != 1) {
            return Results.WRONG_ARITY;
        }
        return Results.logical(ctx.scalarOf(args.get(0)) instanceof EmptyValue);
    }

    static Arg trueFunction(EvalContext ctx, List<Ast> args) {
        return args.isEmpty() ? Results.logical(true) : Results.WRONG_ARITY;
    }

    static Arg falseFunction(EvalContext ctx, List<Ast> args) {
        return args.isEmpty() ? Results.logical(false) : Results.WRONG_ARITY;
    }
}
