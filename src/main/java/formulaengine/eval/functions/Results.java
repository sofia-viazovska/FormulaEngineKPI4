package formulaengine.eval.functions;

import formulaengine.eval.Arg;
import formulaengine.eval.Arg.Scalar;
import formulaengine.value.ErrorValue;
import formulaengine.value.LogicalValue;
import formulaengine.value.NumberValue;
import formulaengine.value.Value;

/** Короткі конструктори результатів для функцій. */
final class Results {

    static final Scalar WRONG_ARITY = new Scalar(ErrorValue.VALUE);

    private Results() {
    }

    static Scalar of(Value value) {
        return new Scalar(value);
    }

    static Scalar number(double value) {
        return Double.isFinite(value) ? new Scalar(new NumberValue(value)) : new Scalar(ErrorValue.NUM);
    }

    static Scalar logical(boolean value) {
        return new Scalar(LogicalValue.of(value));
    }

    static Arg error(ErrorValue error) {
        return new Scalar(error);
    }

    /** Аргумент мав бути діапазоном: помилка, що прийшла замість нього, поширюється, усе інше — #VALUE!. */
    static Arg notARange(Arg arg) {
        return arg instanceof Scalar scalar && scalar.value() instanceof ErrorValue error ? error(error) : error(ErrorValue.VALUE);
    }
}
