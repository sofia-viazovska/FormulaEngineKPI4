package formulaengine.eval.functions;

import formulaengine.eval.Arg;
import formulaengine.eval.Arg.Missing;
import formulaengine.eval.Arg.RangeArg;
import formulaengine.eval.Arg.Scalar;
import formulaengine.eval.EvalContext;
import formulaengine.parser.Ast;
import formulaengine.value.Conversions;
import formulaengine.value.ErrorValue;
import formulaengine.value.NumberValue;
import formulaengine.value.Value;
import java.util.ArrayList;
import java.util.List;

/**
 * NumberSequence (6.3.7). З посилання беруться лише Number та Error; текст, логічні й порожні клітинки пропускаються.
 * Значення, передані напряму, конвертуються в Number (6.3.5); порожній аргумент рахується як 0.
 */
final class NumberSequence {

    final List<Double> numbers = new ArrayList<>();
    /** Перша помилка в порядку аргументів і клітинок; {@code null}, якщо помилок не було. */
    ErrorValue firstError;

    static NumberSequence collect(EvalContext ctx, List<Ast> args) {
        NumberSequence sequence = new NumberSequence();
        for (Ast ast : args) {
            switch (ctx.eval(ast)) {
                case RangeArg range -> range.forEachValue(sequence::fromReference);
                case Scalar scalar -> sequence.direct(scalar.value());
                case Missing missing -> sequence.numbers.add(0.0);
            }
        }
        return sequence;
    }

    /** Послідовність з одного діапазону за правилами посилання: числа й помилки, решта пропускається. */
    static NumberSequence ofRange(RangeArg range) {
        NumberSequence sequence = new NumberSequence();
        range.forEachValue(sequence::fromReference);
        return sequence;
    }

    private void fromReference(Value value) {
        if (value instanceof NumberValue n) {
            numbers.add(n.value());
        } else if (value instanceof ErrorValue e) {
            remember(e);
        }
    }

    private void direct(Value value) {
        Value converted = Conversions.toNumber(value);
        if (converted instanceof NumberValue n) {
            numbers.add(n.value());
        } else {
            remember((ErrorValue) converted);
        }
    }

    private void remember(ErrorValue error) {
        if (firstError == null) {
            firstError = error;
        }
    }

    double sum() {
        double total = 0;
        for (double n : numbers) {
            total += n;
        }
        return total;
    }

    static Arg arityError() {
        return Results.WRONG_ARITY;
    }
}
