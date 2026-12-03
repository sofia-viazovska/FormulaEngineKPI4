package formulaengine.eval.functions;

import formulaengine.eval.Arg;
import formulaengine.eval.EvalContext;
import formulaengine.parser.Ast;
import formulaengine.value.Conversions;
import formulaengine.value.ErrorValue;
import formulaengine.value.NumberValue;
import formulaengine.value.Value;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.List;

/** ABS (6.16.2), ROUND (6.17.5), ROUNDUP, ROUNDDOWN, INT, SQRT, MOD (6.16.42). */
final class MathFunctions {

    private static final int MAX_DIGITS = 400;
    private static final int SIGNIFICANT_DIGITS = 15;
    private static final double UNRESOLVABLE_QUOTIENT = 1e15;
    private static final double EXACT_FLOOR_LIMIT = 2199023255552.0; // 2^41: вище цього INT не округлює до 15 цифр
    private static final double EXACT_INTEGERS = 9007199254740992.0; // 2^53: до цієї межі кожне ціле подвійної точності точне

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
            digits = dn.value();
        }
        // дробова частина кількості знаків відкидається до нуля (приведення double до int робить саме це), як у LibreOffice;
        // за межами ±400 знаків результат не залежить від кількості: число лишається як є або стає 0
        int scale = (int) Math.max(-MAX_DIGITS, Math.min(MAX_DIGITS, digits));
        BigDecimal decimal = decimalOf(number.value());
        if (decimal.scale() <= scale) {
            // нічого округлювати, але повертається 15-цифровий запис, а не двійковий шум (DEV-18); ціле з 16+ цифрами
            // (scale < 0) 15 цифр уже не описують, його double лишається як є, як і в LibreOffice
            return Results.number(decimal.scale() < 0 ? number.value() : decimal.doubleValue());
        }
        return Results.number(decimal.setScale(scale, mode).doubleValue());
    }

    /**
     * INT: найближче ціле вниз (до від'ємної нескінченності), тож INT(-1.5) = -2. Як і ROUND*, рахується над десятковим
     * записом з 15 значущих цифр (DEV-65): {@code INT(4.35*100)} = 435, а не 434, бо 4.35*100 у double — 434.99999999999994.
     * Для чисел за модулем понад 2^41 (там 15 цифр не лишають дробової частини) береться точна підлога, як у LibreOffice.
     */
    static Arg integer(EvalContext ctx, List<Ast> args) {
        if (args.size() != 1) {
            return Results.WRONG_ARITY;
        }
        Value x = Conversions.toNumber(ctx.scalarOf(args.get(0)));
        if (!(x instanceof NumberValue n)) {
            return Results.of(x);
        }
        double value = n.value();
        if (Math.abs(value) > EXACT_FLOOR_LIMIT) {
            return Results.number(Math.floor(value));
        }
        return Results.number(decimalOf(value).setScale(0, RoundingMode.FLOOR).doubleValue());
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
        // за визначенням у специфікації: a - b * ЦІЛА_ЧАСТИНА(a / b), але в десятковому записі з 15 значущих цифр (DEV-38):
        // MOD(0.3; 0.1) дорівнює 0, а не -5.55E-17, і результат має знак дільника
        double x = dividend.value();
        double y = divisor.value();
        if (x == Math.rint(x) && y == Math.rint(y) && Math.abs(x) < EXACT_INTEGERS && Math.abs(y) < EXACT_INTEGERS) {
            return Results.number(Math.floorMod((long) x, (long) y)); // цілі до 2^53 точні (16 цифр не вміщуються в десяткові 15)
        }
        double quotient = x / y;
        if (Double.isInfinite(quotient)) {
            return Results.error(ErrorValue.VALUE); // обидва операнди скінченні й дільник не нуль, тож NaN неможливий; LibreOffice дає #VALUE!
        }
        if (Math.abs(quotient) >= UNRESOLVABLE_QUOTIENT) {
            return Results.number(0); // у частці вже немає дробових розрядів, остача невизначена; LibreOffice дає 0
        }
        BigDecimal exactDividend = decimalOf(dividend.value());
        BigDecimal exactDivisor = decimalOf(divisor.value());
        BigDecimal whole = exactDividend.divide(exactDivisor, 0, RoundingMode.FLOOR);
        return Results.number(exactDividend.subtract(exactDivisor.multiply(whole)).doubleValue());
    }

    /** Десятковий запис числа з 15 значущих цифр: зайві розряди подвійної точності — це шум обчислення, а не значення. */
    private static BigDecimal decimalOf(double value) {
        return new BigDecimal(value).round(new MathContext(SIGNIFICANT_DIGITS, RoundingMode.HALF_UP));
    }
}
