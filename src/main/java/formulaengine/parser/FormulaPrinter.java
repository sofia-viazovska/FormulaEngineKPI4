package formulaengine.parser;

import formulaengine.parser.Ast.Part;
import formulaengine.parser.Ast.Reference;
import formulaengine.ref.ColumnLetters;
import formulaengine.value.NumberText;
import java.util.List;

/** Канонічний запис виразу: без зайвих пробілів, дужки лише там, де їх вимагає пріоритет. */
final class FormulaPrinter {

    private static final int PERCENT = 6;
    private static final int PREFIX = 7;
    private static final int ATOM = 8;

    private FormulaPrinter() {
    }

    static String print(Ast ast) {
        StringBuilder out = new StringBuilder();
        write(ast, out);
        return out.toString();
    }

    private static void write(Ast ast, StringBuilder out) {
        switch (ast) {
            case Ast.NumberLit n -> out.append(NumberText.format(n.value()));
            case Ast.TextLit t -> out.append('"').append(t.value().replace("\"", "\"\"")).append('"');
            case Ast.BrokenRef b -> out.append("[#REF!]");
            case Ast.EmptyArg e -> { }
            case Ast.Reference r -> writeReference(r, out);
            case Ast.Unary u -> {
                out.append(u.op().symbol());
                writeOperand(u.operand(), PREFIX, out);
            }
            case Ast.Percent p -> {
                writeOperand(p.operand(), PERCENT, out);
                out.append('%');
            }
            case Ast.Binary b -> {
                int precedence = b.op().precedence();
                writeOperand(b.left(), precedence, out);
                out.append(b.op().symbol());
                writeOperand(b.right(), precedence + 1, out);
            }
            case Ast.Call c -> {
                out.append(c.name()).append('(');
                List<Ast> args = c.args();
                for (int i = 0; i < args.size(); i++) {
                    if (i > 0) {
                        out.append(';');
                    }
                    write(args.get(i), out);
                }
                out.append(')');
            }
        }
    }

    /** Пише операнд у дужках, якщо він зв'язує слабше, ніж потрібно в цьому місці. */
    private static void writeOperand(Ast operand, int requiredPrecedence, StringBuilder out) {
        if (precedence(operand) < requiredPrecedence) {
            out.append('(');
            write(operand, out);
            out.append(')');
        } else {
            write(operand, out);
        }
    }

    private static int precedence(Ast ast) {
        return switch (ast) {
            case Ast.Binary b -> b.op().precedence();
            case Ast.Percent p -> PERCENT;
            case Ast.Unary u -> PREFIX;
            default -> ATOM;
        };
    }

    private static void writeReference(Reference r, StringBuilder out) {
        out.append('[');
        if (r.sheet() != null) {
            if (r.sheetAbsolute()) {
                out.append('$');
            }
            out.append(sheetName(r.sheet()));
        }
        out.append('.');
        writePart(r.from(), out);
        if (r.to() != null) {
            out.append(":.");
            writePart(r.to(), out);
        }
        out.append(']');
    }

    private static void writePart(Part part, StringBuilder out) {
        if (part.column() != null) {
            if (part.columnAbsolute()) {
                out.append('$');
            }
            out.append(ColumnLetters.format(part.column()));
        }
        if (part.row() != null) {
            if (part.rowAbsolute()) {
                out.append('$');
            }
            out.append(part.row());
        }
    }

    private static String sheetName(String name) {
        for (int i = 0; i < name.length(); i++) {
            if (!ReferenceParser.isSheetNameChar(name.charAt(i))) {
                return "'" + name.replace("'", "''") + "'";
            }
        }
        return name;
    }
}
