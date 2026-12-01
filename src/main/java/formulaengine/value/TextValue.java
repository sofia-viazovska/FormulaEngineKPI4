package formulaengine.value;

import java.util.Objects;

/** Текстове значення; null не допускається. */
public record TextValue(String value) implements Value {

    public TextValue {
        Objects.requireNonNull(value, "value");
    }
}
