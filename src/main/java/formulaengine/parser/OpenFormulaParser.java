package formulaengine.parser;

import formulaengine.parser.Ast.BinaryOp;
import formulaengine.parser.Ast.UnaryOp;
import formulaengine.parser.Token.Kind;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Парсер OpenFormula (методом пріоритетів, 5.5). Від найслабшого зв'язування до найсильнішого:
 * порівняння, {@code &}, {@code + -}, {@code * /}, {@code ^}, постфіксний {@code %}, префіксні {@code + -}.
 * Усі бінарні оператори лівоасоціативні; префіксний мінус сильніший за {@code ^}, тому {@code -2^2} дорівнює 4.
 */
public final class OpenFormulaParser implements FormulaParser {

    @Override
    public ParseResult parse(String formula) {
        Objects.requireNonNull(formula, "formula");
        if (FormulaLimits.length(formula) > FormulaLimits.MAX_FORMULA_LENGTH) {
            return failure(formula.offsetByCodePoints(0, FormulaLimits.MAX_FORMULA_LENGTH), ParseError.Kind.FORMULA_TOO_LONG,
                    "formula is longer than " + FormulaLimits.MAX_FORMULA_LENGTH + " characters");
        }
        try {
            return new Run(formula).run();
        } catch (SyntaxError e) {
            return failure(e.position(), e.kind(), e.getMessage());
        }
    }

    @Override
    public String print(Ast ast) {
        return FormulaPrinter.print(ast);
    }

    @Override
    public String print(Formula formula) {
        return (formula.forceRecalc() ? "==" : "=") + FormulaPrinter.print(formula.ast());
    }

    private static ParseResult failure(int position, ParseError.Kind kind, String message) {
        return new ParseResult.Failure(new ParseError(position, kind, message));
    }

    private static final class Run {

        private final String text;
        private List<Token> tokens;
        private int index;
        private int nesting;
        private int functionNesting;

        Run(String text) {
            this.text = text;
        }

        ParseResult run() {
            int start = 0;
            while (start < text.length() && Lexer.isWhitespace(text.charAt(start))) {
                start++;
            }
            boolean forced = false;
            if (start < text.length() && text.charAt(start) == '=') {
                start++;
                if (start < text.length() && text.charAt(start) == '=') {
                    forced = true;
                    start++;
                }
            }
            tokens = new Lexer(text, start).tokenize();
            if (peek().kind() == Kind.END) {
                throw new SyntaxError(peek().position(), "empty formula");
            }
            Ast ast = binary(1);
            if (peek().kind() != Kind.END) {
                throw new SyntaxError(peek().position(), "unexpected " + describe(peek()));
            }
            return new ParseResult.Success(ast, forced);
        }

        private Ast binary(int minPrecedence) {
            Ast left = unary();
            while (true) {
                BinaryOp op = binaryOp(peek().kind());
                if (op == null || op.precedence() < minPrecedence) {
                    return left;
                }
                advance();
                Ast right = binary(op.precedence() + 1);
                left = new Ast.Binary(op, left, right);
            }
        }

        /** Префіксні знаки, операнд, потім постфіксні відсотки: {@code -5%} = {@code (-5)%}. */
        private Ast unary() {
            List<UnaryOp> prefixes = new ArrayList<>();
            while (peek().kind() == Kind.PLUS || peek().kind() == Kind.MINUS) {
                enter(peek().position());
                prefixes.add(advance().kind() == Kind.PLUS ? UnaryOp.PLUS : UnaryOp.MINUS);
            }
            Ast operand = primary();
            for (int k = prefixes.size() - 1; k >= 0; k--) {
                operand = new Ast.Unary(prefixes.get(k), operand);
                nesting--;
            }
            while (peek().kind() == Kind.PERCENT) {
                advance();
                operand = new Ast.Percent(operand);
            }
            return operand;
        }

        private Ast primary() {
            Token t = peek();
            switch (t.kind()) {
                case NUMBER:
                    advance();
                    return new Ast.NumberLit((Double) t.value());
                case TEXT:
                    advance();
                    return new Ast.TextLit((String) t.value());
                case REFERENCE:
                    advance();
                    return (Ast) t.value();
                case NAME:
                    return call();
                case LPAREN: {
                    advance();
                    enter(t.position());
                    Ast inner = binary(1);
                    expect(Kind.RPAREN, "')'");
                    nesting--;
                    return inner;
                }
                default:
                    throw new SyntaxError(t.position(), "expected a value, found " + describe(t));
            }
        }

        private Ast call() {
            Token nameToken = advance();
            if (peek().kind() != Kind.LPAREN) {
                throw new SyntaxError(nameToken.position(),
                        "'" + nameToken.value() + "' is not a function call: names without parentheses are not supported");
            }
            advance();
            if (++functionNesting > FormulaLimits.MAX_FUNCTION_NESTING) {
                throw new SyntaxError(nameToken.position(), ParseError.Kind.FUNCTIONS_TOO_DEEP,
                        "functions are nested deeper than " + FormulaLimits.MAX_FUNCTION_NESTING + " levels");
            }
            List<Ast> args = new ArrayList<>();
            if (peek().kind() == Kind.RPAREN) {
                advance();
            } else {
                while (true) {
                    if (args.size() == FormulaLimits.MAX_ARGUMENTS) {
                        throw new SyntaxError(peek().position(), ParseError.Kind.TOO_MANY_ARGUMENTS,
                                "more than " + FormulaLimits.MAX_ARGUMENTS + " arguments");
                    }
                    Kind k = peek().kind();
                    args.add(k == Kind.SEMICOLON || k == Kind.RPAREN ? new Ast.EmptyArg() : binary(1));
                    if (peek().kind() == Kind.SEMICOLON) {
                        advance();
                    } else if (peek().kind() == Kind.RPAREN) {
                        advance();
                        break;
                    } else {
                        throw new SyntaxError(peek().position(), "expected ';' or ')', found " + describe(peek()));
                    }
                }
            }
            functionNesting--;
            return new Ast.Call((String) nameToken.value(), args);
        }

        private void enter(int position) {
            if (++nesting > FormulaLimits.MAX_NESTING) {
                throw new SyntaxError(position, ParseError.Kind.EXPRESSION_TOO_DEEP, "expression is nested deeper than " + FormulaLimits.MAX_NESTING + " levels");
            }
        }

        private void expect(Kind kind, String what) {
            if (peek().kind() != kind) {
                throw new SyntaxError(peek().position(), "expected " + what + ", found " + describe(peek()));
            }
            advance();
        }

        private Token peek() {
            return tokens.get(index);
        }

        private Token advance() {
            return tokens.get(index++);
        }

        private static BinaryOp binaryOp(Kind kind) {
            return switch (kind) {
                case EQ -> BinaryOp.EQ;
                case NE -> BinaryOp.NE;
                case LT -> BinaryOp.LT;
                case LE -> BinaryOp.LE;
                case GT -> BinaryOp.GT;
                case GE -> BinaryOp.GE;
                case AMP -> BinaryOp.CONCAT;
                case PLUS -> BinaryOp.ADD;
                case MINUS -> BinaryOp.SUB;
                case STAR -> BinaryOp.MUL;
                case SLASH -> BinaryOp.DIV;
                case CARET -> BinaryOp.POW;
                default -> null;
            };
        }

        private static String describe(Token t) {
            return switch (t.kind()) {
                case END -> "end of formula";
                case NUMBER -> "number";
                case TEXT -> "string";
                case REFERENCE -> "reference";
                case NAME -> "name '" + t.value() + "'";
                default -> "'" + symbol(t.kind()) + "'";
            };
        }

        private static String symbol(Kind kind) {
            return switch (kind) {
                case PLUS -> "+";
                case MINUS -> "-";
                case STAR -> "*";
                case SLASH -> "/";
                case CARET -> "^";
                case AMP -> "&";
                case PERCENT -> "%";
                case EQ -> "=";
                case NE -> "<>";
                case LT -> "<";
                case LE -> "<=";
                case GT -> ">";
                case GE -> ">=";
                case LPAREN -> "(";
                case RPAREN -> ")";
                case SEMICOLON -> ";";
                default -> kind.name();
            };
        }
    }
}
