package formulaengine.parser;

/** Внутрішній сигнал для розбору; ззовні завжди перетворюється на {@link ParseResult.Failure}. */
final class SyntaxError extends RuntimeException {

    private final int position;

    SyntaxError(int position, String message) {
        super(message, null, false, false);
        this.position = position;
    }

    int position() {
        return position;
    }
}
