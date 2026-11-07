package formulaengine.eval.functions;

import formulaengine.eval.Arg;
import formulaengine.eval.EvalContext;
import formulaengine.parser.Ast;
import formulaengine.value.Conversions;
import formulaengine.value.ErrorValue;
import formulaengine.value.NumberValue;
import formulaengine.value.Value;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** ABS (6.16.2), ROUND (6.17.5), MOD (6.16.42). */
final class MathFunctions {

    private static final int MAX_DIGITS = 400;

    private MathFunctions() {
    }

    static Arg abs(EvalContext ctx, List<Ast> args) {
        if (args.size() != 1) {
            return Results.WRONG_ARITY;
        }
        Value x = Conversions.toNumber(ctx.scalarOf(args.get(0)));
        return x instanceof NumberValue n ? Results.number(Math.abs(n.value())) : Results.of(x);
    }

    /** Округлення до найближчого кратного 10^-Digits; середина — від нуля. Digits може бути від'ємним, за замовчуванням 0. */
    static Arg round(EvalContext ctx, List<Ast> args) {
        if (args.isEmpty() || args.size() > 2) {
            return Results.WRONG_ARITY;
        }
        Value x = Conversions.toNumber(ctx.scalarOf(args.get(0)));
        if (!(x instanceof NumberValue number)) {
            return Results.of(x);
        }
        double digits = 0;
        if (args.size() == 2) {
            Value d = Conversions.toNumber(ctx.scalarOf(args.get(1)));
            if (!(d instanceof NumberValue dn)) {
                return Results.of(d);
            }
            digits = Math.floor(dn.value());
        }
        if (digits > MAX_DIGITS) {
            return Results.number(number.value());
        }
        if (digits < -MAX_DIGITS) {
            return Results.number(0);
        }
        BigDecimal rounded = BigDecimal.valueOf(number.value()).setScale((int) digits, RoundingMode.HALF_UP);
        return Results.number(rounded.doubleValue());
    }

    /** Остача зі знаком дільника. */
    static Arg mod(EvalContext ctx, List<Ast> args) {
        if (args.size() != 2) {
            return Results.WRONG_ARITY;
        }
        Value a = Conversions.toNumber(ctx.scalarOf(args.get(0)));
        if (!(a instanceof NumberValue dividend)) {
            return Results.of(a);
        }
        Value b = Conversions.toNumber(ctx.scalarOf(args.get(1)));
        if (!(b instanceof NumberValue divisor)) {
            return Results.of(b);
        }
        if (divisor.value() == 0) {
            return Results.error(ErrorValue.DIV0);
        }
        double r = dividend.value() % divisor.value();
        if (r != 0 && (r < 0) != (divisor.value() < 0)) {
            r += divisor.value();
        }
        return Results.number(r);
    }
}
