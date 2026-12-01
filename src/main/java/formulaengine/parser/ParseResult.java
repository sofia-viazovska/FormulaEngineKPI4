package formulaengine.parser;

import java.util.Objects;

/** Результат розбору: успіх із формулою або помилка з позицією. */
public sealed interface ParseResult {

    /** Розбір вдався: результат обгортає формулу, а не є нею. */
    record Success(Formula formula) implements ParseResult {
        public Success {
            Objects.requireNonNull(formula, "formula");
        }

        public Success(Ast ast, boolean forceRecalc) {
            this(new Formula(ast, forceRecalc));
        }

        public Ast ast() {
            return formula.ast();
        }

        public boolean forceRecalc() {
            return formula.forceRecalc();
        }
    }

    record Failure(ParseError error) implements ParseResult {
        public Failure {
            Objects.requireNonNull(error, "error");
        }
    }
}
