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
        return Double.isNaN(value) || Double.isInfinite(value) ? new Scalar(ErrorValue.NUM) : new Scalar(new NumberValue(value));
    }

    static Scalar logical(boolean value) {
        return new Scalar(LogicalValue.of(value));
    }

    static Arg error(ErrorValue error) {
        return new Scalar(error);
    }
}
