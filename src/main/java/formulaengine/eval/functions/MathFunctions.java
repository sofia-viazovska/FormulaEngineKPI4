package formulaengine.eval.functions;

import formulaengine.eval.Arg;
import formulaengine.eval.EvalContext;
import formulaengine.parser.Ast;
import formulaengine.value.Conversions;
import formulaengine.value.ErrorValue;
import formulaengine.value.NumberValue;
import formulaengine.value.Value;
import java.util.List;

/** ABS (6.16.2), ROUND (6.17.5), ROUNDUP, ROUNDDOWN, INT, SQRT, MOD (6.16.42). */
final class MathFunctions {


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
        return roundWith(ctx, args, LibreRounding.Mode.CORRECTED);
    }

    /** ROUNDUP (6.17.6): як ROUND, але завжди від нуля. */
    static Arg roundUp(EvalContext ctx, List<Ast> args) {
        return roundWith(ctx, args, LibreRounding.Mode.UP);
    }

    /** ROUNDDOWN (6.17.4): як ROUND, але завжди до нуля. */
    static Arg roundDown(EvalContext ctx, List<Ast> args) {
        return roundWith(ctx, args, LibreRounding.Mode.DOWN);
    }

    private static Arg roundWith(EvalContext ctx, List<Ast> args, LibreRounding.Mode mode) {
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
            digits = dn.value();
        }
        // усе округлення — переклад алгоритмів LibreOffice (LibreRounding): дробова частина кількості знаків відкидається,
        // кількість знаків обмежена ±32767, шум обчислення в молодших розрядах прибирається (DEV-18)
        return Results.number(LibreRounding.roundNumber(number.value(), digits, mode));
    }

    /**
     * INT: найближче ціле вниз (до від'ємної нескінченності), тож INT(-1.5) = -2. Як і в LibreOffice, це підлога
     * числа, з якого прибрано шум обчислення (DEV-65): {@code INT(4.35*100)} = 435, а не 434, бо 4.35*100 у double —
     * 434.99999999999994; числа понад 2^41 беруться як є.
     */
    static Arg integer(EvalContext ctx, List<Ast> args) {
        if (args.size() != 1) {
            return Results.WRONG_ARITY;
        }
        Value x = Conversions.toNumber(ctx.scalarOf(args.get(0)));
        if (!(x instanceof NumberValue n)) {
            return Results.of(x);
        }
        return Results.number(LibreRounding.approxFloor(n.value()));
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
        // як у LibreOffice: x - підлога(x / y) * y з «наближеною» підлогою й різницею (DEV-38); результат поза
        // [0; y) (або (y; 0] для від'ємного дільника) LibreOffice віддає як #VALUE!
        Double result = LibreRounding.mod(dividend.value(), divisor.value());
        return result == null ? Results.error(ErrorValue.VALUE) : Results.number(result);
    }
}
