package formulaengine.eval.functions;

import formulaengine.eval.Arg;
import formulaengine.eval.EvalContext;
import formulaengine.parser.Ast;
import formulaengine.value.Conversions;
import formulaengine.value.NumberValue;
import formulaengine.value.TextValue;
import formulaengine.value.Value;
import java.util.List;
import java.util.Locale;

/** LEFT (6.20.12), RIGHT, MID, LEN (6.20.13), UPPER, LOWER, FIND, SUBSTITUTE, TRIM, EXACT, REPT. Довжина й позиції рахуються в символах Unicode, а не в байтах. */
final class TextFunctions {

    /** Найбільше значення кількості символів, позиції чи номера входження: вище — #VALUE! (LibreOffice: Err:502, DEV-74). */
    private static final double MAX_COUNT = Integer.MAX_VALUE;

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
            length = LibreRounding.approxFloor(ln.value());
        }
        if (length < 0 || length > MAX_COUNT) {
            return Results.error(formulaengine.value.ErrorValue.VALUE);
        }
        String s = t.value();
        int codePoints = s.codePointCount(0, s.length());
        if (length >= codePoints) {
            return Results.of(new TextValue(s));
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

    /** RIGHT(Text [; Length]): останні Length символів, за замовчуванням один. */
    static Arg right(EvalContext ctx, List<Ast> args) {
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
            length = LibreRounding.approxFloor(ln.value());
        }
        if (length < 0 || length > MAX_COUNT) {
            return Results.error(formulaengine.value.ErrorValue.VALUE);
        }
        String s = t.value();
        int codePoints = s.codePointCount(0, s.length());
        return length >= codePoints ? Results.of(new TextValue(s))
                : Results.of(new TextValue(s.substring(s.offsetByCodePoints(0, codePoints - (int) length))));
    }

    /** MID(Text; Start; Length): Length символів з позиції Start (з 1); за межами тексту — порожній текст. */
    static Arg mid(EvalContext ctx, List<Ast> args) {
        if (args.size() != 3) {
            return Results.WRONG_ARITY;
        }
        Value text = Conversions.toText(ctx.scalarOf(args.get(0)));
        if (!(text instanceof TextValue t)) {
            return Results.of(text);
        }
        double[] numbers = new double[2];
        for (int i = 0; i < 2; i++) {
            Value v = Conversions.toNumber(ctx.scalarOf(args.get(i + 1)));
            if (!(v instanceof NumberValue n)) {
                return Results.of(v);
            }
            numbers[i] = LibreRounding.approxFloor(n.value());
        }
        if (numbers[0] < 1 || numbers[1] < 0 || numbers[0] > MAX_COUNT || numbers[1] > MAX_COUNT) {
            return Results.error(formulaengine.value.ErrorValue.VALUE);
        }
        String s = t.value();
        int codePoints = s.codePointCount(0, s.length());
        if (numbers[0] > codePoints) {
            return Results.of(new TextValue(""));
        }
        int from = s.offsetByCodePoints(0, (int) numbers[0] - 1);
        int count = (int) Math.min(numbers[1], codePoints - (numbers[0] - 1));
        return Results.of(new TextValue(s.substring(from, s.offsetByCodePoints(from, count))));
    }

    /** FIND(Find; Within [; Start]): позиція (з 1, у символах) першого входження з урахуванням регістру; немає — #VALUE!. */
    static Arg find(EvalContext ctx, List<Ast> args) {
        if (args.size() < 2 || args.size() > 3) {
            return Results.WRONG_ARITY;
        }
        Value needle = Conversions.toText(ctx.scalarOf(args.get(0)));
        if (!(needle instanceof TextValue find)) {
            return Results.of(needle);
        }
        Value haystack = Conversions.toText(ctx.scalarOf(args.get(1)));
        if (!(haystack instanceof TextValue within)) {
            return Results.of(haystack);
        }
        double start = 1;
        if (args.size() == 3) {
            Value s = Conversions.toNumber(ctx.scalarOf(args.get(2)));
            if (!(s instanceof NumberValue sn)) {
                return Results.of(s);
            }
            start = Math.floor(sn.value());
        }
        String text = within.value();
        if (start < 1 || start > text.codePointCount(0, text.length())) {
            return Results.error(formulaengine.value.ErrorValue.VALUE);
        }
        int at = text.indexOf(find.value(), text.offsetByCodePoints(0, (int) start - 1));
        return at < 0 ? Results.error(formulaengine.value.ErrorValue.VALUE) : Results.number(text.codePointCount(0, at) + 1);
    }

    /**
     * SUBSTITUTE(Text; Old; New [; Instance]): замінює всі входження Old (з урахуванням регістру, без перекриття) або
     * лише Instance-те; Instance &lt; 1 — #VALUE!; порожній Old не змінює текст.
     */
    static Arg substitute(EvalContext ctx, List<Ast> args) {
        if (args.size() < 3 || args.size() > 4) {
            return Results.WRONG_ARITY;
        }
        TextValue[] parts = new TextValue[3];
        for (int i = 0; i < 3; i++) {
            Value v = Conversions.toText(ctx.scalarOf(args.get(i)));
            if (!(v instanceof TextValue t)) {
                return Results.of(v);
            }
            parts[i] = t;
        }
        double instance = 0;
        if (args.size() == 4) {
            Value n = Conversions.toNumber(ctx.scalarOf(args.get(3)));
            if (!(n instanceof NumberValue number)) {
                return Results.of(n);
            }
            instance = LibreRounding.approxFloor(number.value());
            if (instance < 1 || instance > MAX_COUNT) {
                return Results.error(formulaengine.value.ErrorValue.VALUE);
            }
        }
        String text = parts[0].value();
        String old = parts[1].value();
        if (old.isEmpty()) {
            return Results.of(parts[0]);
        }
        // довжина результату в одиницях UTF-16 відома до побудови: кількість замін помножена на різницю довжин (DEV-53); точну
        // довжину в кодових точках дає лише готовий текст (заміна може склеїти розділену сурогатну пару), її перевіряє реєстр функцій
        long matches = 0;
        for (int at = text.indexOf(old); at >= 0; at = text.indexOf(old, at + old.length())) {
            matches++;
        }
        long replaced = instance == 0 ? matches : (instance <= matches ? 1 : 0);
        long length = text.length() + replaced * ((long) parts[2].value().length() - old.length());
        if (!TextValue.mayFit(length)) {
            return Results.error(formulaengine.value.ErrorValue.VALUE);
        }
        StringBuilder result = new StringBuilder();
        int position = 0;
        int seen = 0;
        for (int at = text.indexOf(old); at >= 0; at = text.indexOf(old, position)) {
            seen++;
            boolean replace = instance == 0 || seen == instance;
            result.append(text, position, at).append(replace ? parts[2].value() : old);
            position = at + old.length();
        }
        return Results.of(new TextValue(result.append(text, position, text.length()).toString()));
    }

    /** TRIM: прибирає пробіли на краях і зводить послідовність пробілів усередині до одного (лише U+0020). */
    static Arg trim(EvalContext ctx, List<Ast> args) {
        if (args.size() != 1) {
            return Results.WRONG_ARITY;
        }
        Value text = Conversions.toText(ctx.scalarOf(args.get(0)));
        if (!(text instanceof TextValue t)) {
            return Results.of(text);
        }
        return Results.of(new TextValue(String.join(" ", java.util.Arrays.stream(t.value().split(" "))
                .filter(word -> !word.isEmpty()).toList())));
    }

    /** REPT(Text; Count): Count копій тексту поспіль; Count округлюється вниз, від'ємний — #VALUE!, результат довший за 32767 символів — #VALUE!. */
    static Arg rept(EvalContext ctx, List<Ast> args) {
        if (args.size() != 2) {
            return Results.WRONG_ARITY;
        }
        Value text = Conversions.toText(ctx.scalarOf(args.get(0)));
        if (!(text instanceof TextValue t)) {
            return Results.of(text);
        }
        Value times = Conversions.toNumber(ctx.scalarOf(args.get(1)));
        if (!(times instanceof NumberValue n)) {
            return Results.of(times);
        }
        double count = LibreRounding.approxFloor(n.value());
        if (count < 0 || !TextValue.mayFit((long) Math.min(count, Integer.MAX_VALUE) * t.value().length())) {
            return Results.error(formulaengine.value.ErrorValue.VALUE);
        }
        return Results.of(new TextValue(t.value().repeat((int) count)));
    }

    /** EXACT(A; B): чи збігаються два тексти з урахуванням регістру. */
    static Arg exact(EvalContext ctx, List<Ast> args) {
        if (args.size() != 2) {
            return Results.WRONG_ARITY;
        }
        Value first = Conversions.toText(ctx.scalarOf(args.get(0)));
        if (!(first instanceof TextValue a)) {
            return Results.of(first);
        }
        Value second = Conversions.toText(ctx.scalarOf(args.get(1)));
        return second instanceof TextValue b ? Results.logical(a.value().equals(b.value())) : Results.of(second);
    }

    static Arg upper(EvalContext ctx, List<Ast> args) {
        return changeCase(ctx, args, true);
    }

    static Arg lower(EvalContext ctx, List<Ast> args) {
        return changeCase(ctx, args, false);
    }

    /** Регістр за правилами Unicode без урахування локалі (Locale.ROOT), щоб результат не залежав від машини. */
    private static Arg changeCase(EvalContext ctx, List<Ast> args, boolean upper) {
        if (args.size() != 1) {
            return Results.WRONG_ARITY;
        }
        Value text = Conversions.toText(ctx.scalarOf(args.get(0)));
        if (!(text instanceof TextValue t)) {
            return Results.of(text);
        }
        return Results.of(new TextValue(upper ? t.value().toUpperCase(Locale.ROOT) : t.value().toLowerCase(Locale.ROOT)));
    }
}
