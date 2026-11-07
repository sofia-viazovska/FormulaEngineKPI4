package formulaengine.eval;

import formulaengine.value.Value;

/** Дає тестам інших пакетів компактний запис значень. */
public final class EvalTestSupportBridge {

    private EvalTestSupportBridge() {
    }

    public static String show(Value value) {
        return EvalTestSupport.show(value);
    }
}
