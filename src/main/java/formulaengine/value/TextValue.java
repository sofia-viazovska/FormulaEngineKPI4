package formulaengine.value;

import java.util.Objects;

public record TextValue(String value) implements Value {

    public TextValue {
        Objects.requireNonNull(value, "value");
    }
}
