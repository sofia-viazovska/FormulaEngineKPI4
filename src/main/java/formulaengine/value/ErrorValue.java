package formulaengine.value;

import java.util.Objects;

/** Значення-помилка клітинки (#DIV/0!, #VALUE!, #REF!, #NAME?, #NUM!, #N/A). */
public record ErrorValue(ErrorCode code) implements Value {

    public static final ErrorValue DIV0 = new ErrorValue(ErrorCode.DIV0);
    public static final ErrorValue VALUE = new ErrorValue(ErrorCode.VALUE);
    public static final ErrorValue REF = new ErrorValue(ErrorCode.REF);
    public static final ErrorValue NAME = new ErrorValue(ErrorCode.NAME);
    public static final ErrorValue NUM = new ErrorValue(ErrorCode.NUM);
    public static final ErrorValue NA = new ErrorValue(ErrorCode.NA);

    public ErrorValue {
        Objects.requireNonNull(code, "code");
    }
}
