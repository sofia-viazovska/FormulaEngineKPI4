package formulaengine.parser;

/** Внутрішній сигнал для розбору; ззовні завжди перетворюється на {@link ParseResult.Failure}. */
final class SyntaxError extends RuntimeException {

    private final int position;
    private final ParseError.Kind kind;

    SyntaxError(int position, String message) {
        this(position, ParseError.Kind.SYNTAX, message);
    }

    SyntaxError(int position, ParseError.Kind kind, String message) {
        super(message, null, false, false);
        this.position = position;
        this.kind = kind;
    }

    ParseError.Kind kind() {
        return kind;
    }

    int position() {
        return position;
    }
}
