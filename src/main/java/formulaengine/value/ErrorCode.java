package formulaengine.value;

import java.util.Optional;

/** Коди помилок (таблиця 4 специфікації) плюс власний {@code #CIRC!} для циклічних посилань. */
public enum ErrorCode {
    DIV0("#DIV/0!"),
    VALUE("#VALUE!"),
    REF("#REF!"),
    NAME("#NAME?"),
    NUM("#NUM!"),
    NA("#N/A"),
    CIRCULAR("#CIRC!");

    private final String literal;

    ErrorCode(String literal) {
        this.literal = literal;
    }

    public String literal() {
        return literal;
    }

    public static Optional<ErrorCode> fromLiteral(String text) {
        for (ErrorCode code : values()) {
            if (code.literal.equalsIgnoreCase(text)) {
                return Optional.of(code);
            }
        }
        return Optional.empty();
    }
}
