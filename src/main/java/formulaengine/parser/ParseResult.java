package formulaengine.parser;

import java.util.Objects;

public sealed interface ParseResult {

    /** @param forceRecalc формула почалася з {@code ==}: перераховувати щоразу (5.2) */
    record Success(Ast ast, boolean forceRecalc) implements ParseResult {
        public Success {
            Objects.requireNonNull(ast, "ast");
        }
    }

    record Failure(ParseError error) implements ParseResult {
        public Failure {
            Objects.requireNonNull(error, "error");
        }
    }
}
