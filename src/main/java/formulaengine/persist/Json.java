package formulaengine.persist;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Мінімальний JSON без залежностей: об'єкти ({@code Map<String, Object>}), масиви ({@code List<Object>}), рядки,
 * цілі числа ({@code Long}), {@code true}/{@code false}/{@code null}. Дробові числа не підтримуються: у форматі книги їх немає.
 * Вивід детермінований: ключі об'єктів у лексикографічному порядку, без зайвих пробілів.
 */
final class Json {

    private static final int MAX_DEPTH = 64;

    private Json() {
    }

    // ---- запис

    static String write(Object value) {
        StringBuilder out = new StringBuilder();
        write(value, out);
        return out.toString();
    }

    private static void write(Object value, StringBuilder out) {
        switch (value) {
            case null -> out.append("null");
            case Boolean b -> out.append(b);
            case Long n -> out.append(n);
            case Integer n -> out.append(n);
            case String s -> writeString(s, out);
            case List<?> list -> {
                out.append('[');
                for (int i = 0; i < list.size(); i++) {
                    if (i > 0) {
                        out.append(',');
                    }
                    write(list.get(i), out);
                }
                out.append(']');
            }
            case Map<?, ?> map -> {
                out.append('{');
                boolean first = true;
                for (Map.Entry<?, ?> entry : new TreeMap<>(map).entrySet()) {
                    if (!first) {
                        out.append(',');
                    }
                    first = false;
                    writeString((String) entry.getKey(), out);
                    out.append(':');
                    write(entry.getValue(), out);
                }
                out.append('}');
            }
            default -> throw new IllegalArgumentException("not a JSON value: " + value.getClass());
        }
    }

    /** Лапки, зворотна скісна риска, керівні символи й непарні сурогати екрануються; решта йде як є (UTF-8). */
    private static void writeString(String text, StringBuilder out) {
        out.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    boolean pairStart = Character.isHighSurrogate(c) && i + 1 < text.length() && Character.isLowSurrogate(text.charAt(i + 1));
                    if (pairStart) {
                        out.append(c).append(text.charAt(++i));
                    } else if (c < 0x20 || Character.isSurrogate(c)) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
    }

    // ---- читання

    /** @throws SnapshotFormatException {@code MALFORMED_JSON} з позицією */
    static Object parse(String text) {
        Parser parser = new Parser(text);
        parser.skipWhitespace();
        Object value = parser.value(0);
        parser.skipWhitespace();
        if (!parser.atEnd()) {
            throw parser.error("unexpected content after the value");
        }
        return value;
    }

    private static final class Parser {

        private final String text;
        private int pos;

        Parser(String text) {
            this.text = text;
        }

        boolean atEnd() {
            return pos >= text.length();
        }

        SnapshotFormatException error(String message) {
            return new SnapshotFormatException(SnapshotFormatException.Kind.MALFORMED_JSON, pos, message);
        }

        void skipWhitespace() {
            while (pos < text.length() && " \t\n\r".indexOf(text.charAt(pos)) >= 0) {
                pos++;
            }
        }

        Object value(int depth) {
            if (depth >= MAX_DEPTH) {
                throw error("nesting is too deep");
            }
            if (atEnd()) {
                throw error("unexpected end of input");
            }
            char c = text.charAt(pos);
            return switch (c) {
                case '{' -> object(depth);
                case '[' -> array(depth);
                case '"' -> string();
                case 't' -> literal("true", Boolean.TRUE);
                case 'f' -> literal("false", Boolean.FALSE);
                case 'n' -> literal("null", null);
                default -> {
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        yield number();
                    }
                    throw error("unexpected character '" + c + "'");
                }
            };
        }

        private Object literal(String word, Object value) {
            if (!text.startsWith(word, pos)) {
                throw error("expected " + word);
            }
            pos += word.length();
            return value;
        }

        private Object number() {
            int start = pos;
            if (text.charAt(pos) == '-') {
                pos++;
            }
            int digits = pos;
            while (pos < text.length() && text.charAt(pos) >= '0' && text.charAt(pos) <= '9') {
                pos++;
            }
            if (pos == digits) {
                throw error("a digit is expected");
            }
            if (text.charAt(digits) == '0' && pos - digits > 1) {
                throw error("leading zeros are not allowed");
            }
            if (pos < text.length() && ".eE".indexOf(text.charAt(pos)) >= 0) {
                throw error("only integers are supported");
            }
            try {
                return Long.parseLong(text.substring(start, pos));
            } catch (NumberFormatException tooBig) {
                pos = start;
                throw error("the number does not fit into 64 bits");
            }
        }

        private String string() {
            pos++; // відкривальні лапки
            StringBuilder out = new StringBuilder();
            while (true) {
                if (atEnd()) {
                    throw error("unterminated string");
                }
                char c = text.charAt(pos++);
                if (c == '"') {
                    return out.toString();
                }
                if (c < 0x20) {
                    pos--;
                    throw error("a control character must be escaped");
                }
                if (c != '\\') {
                    out.append(c);
                    continue;
                }
                if (atEnd()) {
                    throw error("unterminated escape");
                }
                char escape = text.charAt(pos++);
                switch (escape) {
                    case '"', '\\', '/' -> out.append(escape);
                    case 'b' -> out.append('\b');
                    case 'f' -> out.append('\f');
                    case 'n' -> out.append('\n');
                    case 'r' -> out.append('\r');
                    case 't' -> out.append('\t');
                    case 'u' -> out.append(unicode());
                    default -> {
                        pos--;
                        throw error("unknown escape \\" + escape);
                    }
                }
            }
        }

        private char unicode() {
            if (pos + 4 > text.length()) {
                throw error("a \\u escape needs four hex digits");
            }
            int code = 0;
            for (int i = 0; i < 4; i++) {
                int digit = Character.digit(text.charAt(pos + i), 16);
                if (digit < 0) {
                    pos += i;
                    throw error("a hex digit is expected");
                }
                code = code * 16 + digit;
            }
            pos += 4;
            return (char) code;
        }

        private List<Object> array(int depth) {
            pos++;
            List<Object> items = new ArrayList<>();
            skipWhitespace();
            if (!atEnd() && text.charAt(pos) == ']') {
                pos++;
                return items;
            }
            while (true) {
                skipWhitespace();
                items.add(value(depth + 1));
                skipWhitespace();
                if (atEnd()) {
                    throw error("unterminated array");
                }
                char c = text.charAt(pos++);
                if (c == ']') {
                    return items;
                }
                if (c != ',') {
                    pos--;
                    throw error("',' or ']' is expected");
                }
            }
        }

        private Map<String, Object> object(int depth) {
            pos++;
            Map<String, Object> members = new LinkedHashMap<>();
            skipWhitespace();
            if (!atEnd() && text.charAt(pos) == '}') {
                pos++;
                return members;
            }
            while (true) {
                skipWhitespace();
                if (atEnd() || text.charAt(pos) != '"') {
                    throw error("a member name is expected");
                }
                int nameAt = pos;
                String name = string();
                skipWhitespace();
                if (atEnd() || text.charAt(pos) != ':') {
                    throw error("':' is expected");
                }
                pos++;
                skipWhitespace();
                Object member = value(depth + 1);
                if (members.containsKey(name)) {
                    pos = nameAt;
                    throw error("duplicate member '" + name + "'");
                }
                members.put(name, member);
                skipWhitespace();
                if (atEnd()) {
                    throw error("unterminated object");
                }
                char c = text.charAt(pos++);
                if (c == '}') {
                    return members;
                }
                if (c != ',') {
                    pos--;
                    throw error("',' or '}' is expected");
                }
            }
        }
    }
}
