package formulaengine.parser;

import formulaengine.parser.Token.Kind;
import formulaengine.value.NumberText;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Розбиває текст формули на лексеми (розділ 5). Помилки — через {@link SyntaxError}. */
final class Lexer {

    private final String s;
    private int i;

    Lexer(String text, int start) {
        this.s = text;
        this.i = start;
    }

    List<Token> tokenize() {
        List<Token> tokens = new ArrayList<>();
        while (true) {
            skipWhitespace();
            if (i >= s.length()) {
                tokens.add(new Token(Kind.END, i, null));
                return tokens;
            }
            tokens.add(next());
        }
    }

    private Token next() {
        char c = s.charAt(i);
        int start = i;
        if (isDigit(c) || (c == '.' && i + 1 < s.length() && isDigit(s.charAt(i + 1)))) {
            return number();
        }
        if (c == '"') {
            return text();
        }
        if (c == '[') {
            return reference();
        }
        if (isNameStart(c)) {
            return name();
        }
        i++;
        return switch (c) {
            case '+' -> new Token(Kind.PLUS, start, null);
            case '-' -> new Token(Kind.MINUS, start, null);
            case '*' -> new Token(Kind.STAR, start, null);
            case '/' -> new Token(Kind.SLASH, start, null);
            case '^' -> new Token(Kind.CARET, start, null);
            case '&' -> new Token(Kind.AMP, start, null);
            case '%' -> new Token(Kind.PERCENT, start, null);
            case '=' -> new Token(Kind.EQ, start, null);
            case '(' -> new Token(Kind.LPAREN, start, null);
            case ')' -> new Token(Kind.RPAREN, start, null);
            case ';' -> new Token(Kind.SEMICOLON, start, null);
            case '<' -> {
                if (peek() == '=') {
                    i++;
                    yield new Token(Kind.LE, start, null);
                }
                if (peek() == '>') {
                    i++;
                    yield new Token(Kind.NE, start, null);
                }
                yield new Token(Kind.LT, start, null);
            }
            case '>' -> {
                if (peek() == '=') {
                    i++;
                    yield new Token(Kind.GE, start, null);
                }
                yield new Token(Kind.GT, start, null);
            }
            case ',' -> throw new SyntaxError(start, "',' is not a separator, use ';' between arguments");
            case '!', '~' -> throw new SyntaxError(start, "operator '" + c + "' is not supported");
            default -> throw new SyntaxError(start, "unexpected character '" + c + "'");
        };
    }

    private Token number() {
        int start = i;
        int end = NumberText.scanUnsigned(s, i);
        double value = Double.parseDouble(s.substring(start, end));
        if (Double.isInfinite(value)) {
            throw new SyntaxError(start, "number is out of range");
        }
        i = end;
        return new Token(Kind.NUMBER, start, value);
    }

    private Token text() {
        int start = i;
        StringBuilder value = new StringBuilder();
        i++;
        while (true) {
            if (i >= s.length()) {
                throw new SyntaxError(start, "unterminated string");
            }
            char c = s.charAt(i++);
            if (c == '"') {
                if (peek() == '"') {
                    value.append('"');
                    i++;
                } else {
                    return new Token(Kind.TEXT, start, value.toString());
                }
            } else {
                value.append(c);
            }
        }
    }

    private Token reference() {
        int start = i;
        i++;
        boolean quoted = false;
        while (true) {
            if (i >= s.length()) {
                throw new SyntaxError(start, "unterminated reference, expected ']'");
            }
            char c = s.charAt(i);
            if (c == '\'') {
                quoted = !quoted;
            } else if (c == ']' && !quoted) {
                break;
            }
            i++;
        }
        String content = s.substring(start + 1, i);
        i++; // ']'
        return new Token(Kind.REFERENCE, start, ReferenceParser.parse(content, start + 1));
    }

    private Token name() {
        int start = i;
        while (i < s.length() && isNamePart(s.charAt(i))) {
            i++;
        }
        return new Token(Kind.NAME, start, s.substring(start, i).toUpperCase(Locale.ROOT));
    }

    private void skipWhitespace() {
        while (i < s.length() && isWhitespace(s.charAt(i))) {
            i++;
        }
    }

    private char peek() {
        return i < s.length() ? s.charAt(i) : '\0';
    }

    static boolean isWhitespace(char c) {
        return c == ' ' || c == '\t' || c == '\r' || c == '\n';
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    /** Імена функцій — лише ASCII: верхній регістр не має змінювати довжину чи клас символів. */
    private static boolean isNameStart(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || c == '_';
    }

    private static boolean isNamePart(char c) {
        return isNameStart(c) || isDigit(c) || c == '.';
    }
}
