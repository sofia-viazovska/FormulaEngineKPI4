package formulaengine.eval.functions;

import formulaengine.eval.Arg;
import formulaengine.eval.EvalContext;
import formulaengine.parser.Ast;
import formulaengine.value.Conversions;
import formulaengine.value.NumberValue;
import formulaengine.value.TextValue;
import formulaengine.value.Value;
import java.util.List;

/** LEFT (6.20.12), LEN (6.20.13). Довжина рахується в символах Unicode, а не в байтах. */
final class TextFunctions {

    private TextFunctions() {
    }

    /** LEFT(Text [; Length]): за замовчуванням 1 символ; Length округлюється вниз; від'ємна довжина — помилка. */
    static Arg left(EvalContext ctx, List<Ast> args) {
        if (args.isEmpty() || args.size() > 2) {
            return Results.WRONG_ARITY;
        }
        Value text = Conversions.toText(ctx.scalarOf(args.get(0)));
        if (!(text instanceof TextValue t)) {
            return Results.of(text);
        }
        double length = 1;
        if (args.size() == 2) {
            Value l = Conversions.toNumber(ctx.scalarOf(args.get(1)));
            if (!(l instanceof NumberValue ln)) {
                return Results.of(l);
            }
            length = Math.floor(ln.value());
        }
        if (length < 0) {
            return Results.error(formulaengine.value.ErrorValue.VALUE);
        }
        String s = t.value();
        int codePoints = s.codePointCount(0, s.length());
        if (length >= codePoints) {
            return Results.of(t);
        }
        return Results.of(new TextValue(s.substring(0, s.offsetByCodePoints(0, (int) length))));
    }

    static Arg len(EvalContext ctx, List<Ast> args) {
        if (args.size() != 1) {
            return Results.WRONG_ARITY;
        }
        Value text = Conversions.toText(ctx.scalarOf(args.get(0)));
        if (!(text instanceof TextValue t)) {
            return Results.of(text);
        }
        return Results.number(t.value().codePointCount(0, t.value().length()));
    }
}
