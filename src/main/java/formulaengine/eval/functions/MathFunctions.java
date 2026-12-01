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

/** ABS (6.16.2), ROUND (6.17.5), ROUNDUP, ROUNDDOWN, INT, SQRT, MOD (6.16.42). */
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
        return roundWith(ctx, args, RoundingMode.HALF_UP);
    }

    /** ROUNDUP (6.17.6): як ROUND, але завжди від нуля. */
    static Arg roundUp(EvalContext ctx, List<Ast> args) {
        return roundWith(ctx, args, RoundingMode.UP);
    }

    /** ROUNDDOWN (6.17.4): як ROUND, але завжди до нуля. */
    static Arg roundDown(EvalContext ctx, List<Ast> args) {
        return roundWith(ctx, args, RoundingMode.DOWN);
    }

    private static Arg roundWith(EvalContext ctx, List<Ast> args, RoundingMode mode) {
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
        // за межами ±400 знаків результат не залежить від кількості: число лишається як є або стає 0
        int scale = (int) Math.max(-MAX_DIGITS, Math.min(MAX_DIGITS, digits));
        BigDecimal rounded = BigDecimal.valueOf(number.value()).setScale(scale, mode);
        return Results.number(rounded.doubleValue());
    }

    /** INT: найближче ціле вниз (до від'ємної нескінченності), тож INT(-1.5) = -2. */
    static Arg integer(EvalContext ctx, List<Ast> args) {
        if (args.size() != 1) {
            return Results.WRONG_ARITY;
        }
        Value x = Conversions.toNumber(ctx.scalarOf(args.get(0)));
        return x instanceof NumberValue n ? Results.number(Math.floor(n.value())) : Results.of(x);
    }

    /** SQRT: квадратний корінь; від'ємне число — #NUM!. */
    static Arg sqrt(EvalContext ctx, List<Ast> args) {
        if (args.size() != 1) {
            return Results.WRONG_ARITY;
        }
        Value x = Conversions.toNumber(ctx.scalarOf(args.get(0)));
        if (!(x instanceof NumberValue n)) {
            return Results.of(x);
        }
        return Results.number(Math.sqrt(n.value())); // корінь від'ємного числа — NaN, який Results.number робить #NUM!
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
        // за визначенням у специфікації: a - b * ЦІЛА_ЧАСТИНА(a / b); частка округлюється до 15 значущих цифр (DEV-38),
        // щоб MOD(1; 0.1) було 0, а не 0.09999999999999995
        double quotient = dividend.value() / divisor.value();
        double r = dividend.value() - divisor.value() * Math.floor(approximate(quotient));
        if (Double.isNaN(r) || Double.isInfinite(r)) {
            return Results.error(ErrorValue.NUM);
        }
        return Results.number(r);
    }

    /** Округлення до 15 значущих цифр: зайві розряди подвійної точності — це шум, а не частка. */
    private static double approximate(double value) {
        if (value == 0 || Double.isInfinite(value) || Double.isNaN(value)) {
            return value;
        }
        return new BigDecimal(value).round(new java.math.MathContext(15, RoundingMode.HALF_UP)).doubleValue();
    }
}
