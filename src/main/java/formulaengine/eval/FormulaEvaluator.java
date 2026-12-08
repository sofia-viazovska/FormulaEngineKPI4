package formulaengine.eval;

import formulaengine.eval.Arg.Missing;
import formulaengine.eval.Arg.RangeArg;
import formulaengine.eval.Arg.Scalar;
import formulaengine.eval.functions.Function;
import formulaengine.eval.functions.FunctionRegistry;
import formulaengine.parser.Ast;
import formulaengine.ref.CellAddress;
import formulaengine.ref.RangeAddress;
import formulaengine.value.Comparison;
import formulaengine.value.Conversions;
import formulaengine.value.EmptyValue;
import formulaengine.value.ErrorValue;
import formulaengine.value.LogicalValue;
import formulaengine.value.NumberValue;
import formulaengine.value.TextValue;
import formulaengine.value.Value;
import java.util.Objects;
import java.util.Optional;

/** Обчислювач дерева формули: оператори (6.3, 6.4), посилання з неявним перетином і виклики функцій. */
public final class FormulaEvaluator implements Evaluator {

    @Override
    public Value evaluate(Ast ast, CellAddress origin, CellReader cells) {
        Objects.requireNonNull(ast, "ast");
        Value result = new Context(origin, cells).scalarOf(ast);
        // Формула, що дає порожнє значення (=A1 для порожньої A1), показує 0.
        return result instanceof EmptyValue ? new NumberValue(0) : result;
    }

    private record Context(CellAddress origin, CellReader cells) implements EvalContext {

        @Override
        public Arg eval(Ast node) {
            return switch (node) {
                case Ast.NumberLit n -> new Scalar(new NumberValue(n.value()));
                case Ast.TextLit t -> new Scalar(new TextValue(t.value()));
                case Ast.BrokenRef b -> new Scalar(ErrorValue.REF);
                case Ast.EmptyArg e -> Missing.INSTANCE;
                case Ast.Unary u -> new Scalar(unary(u));
                case Ast.Percent p -> new Scalar(percent(p));
                case Ast.Binary b -> new Scalar(binary(b));
                case Ast.Call c -> call(c);
                case Ast.Reference r -> reference(r);
            };
        }

        @Override
        public Value scalar(Arg arg) {
            return switch (arg) {
                case Scalar s -> s.value();
                case Missing m -> EmptyValue.INSTANCE;
                case RangeArg r -> intersect(r);
            };
        }

        /** Неявний перетин (6.3.3). */
        private Value intersect(RangeArg range) {
            RangeAddress a = range.address();
            int left = a.topLeft().column();
            int top = a.topLeft().row();
            if (range.width() == 1 && range.height() == 1) {
                return range.valueAt(left, top);
            }
            if (range.width() == 1 && origin.row() >= top && origin.row() <= a.bottomRight().row()) {
                return range.valueAt(left, origin.row());
            }
            if (range.height() == 1 && origin.column() >= left && origin.column() <= a.bottomRight().column()) {
                return range.valueAt(origin.column(), top);
            }
            if (a.contains(origin)) { // двовимірний діапазон; вузькі випадки розібрано вище
                return range.valueAt(origin.column(), origin.row());
            }
            return ErrorValue.VALUE;
        }

        private Arg reference(Ast.Reference ref) {
            if (!cells.hasSheet(ref.sheet())) { // для аркуша null (поточного) hasSheet завжди true
                return new Scalar(ErrorValue.REF);
            }
            CellAddress extent = cells.extent(ref.sheet());
            return new RangeArg(ref.sheet(), ref.toRange(), extent, cells);
        }

        private Arg call(Ast.Call call) {
            Optional<Function> function = FunctionRegistry.find(call.name());
            if (function.isEmpty()) {
                return new Scalar(ErrorValue.NAME);
            }
            try {
                return function.get().call(this, call.args());
            } catch (RangeTooLargeException tooLarge) {
                return new Scalar(ErrorValue.VALUE); // виклик функції дає помилку, яку охоплююча ISERROR може перехопити
            }
        }

        private Value unary(Ast.Unary u) {
            Value operand = Conversions.toNumber(scalarOf(u.operand()));
            if (!(operand instanceof NumberValue n)) {
                return operand;
            }
            return u.op() == Ast.UnaryOp.MINUS ? new NumberValue(-n.value()) : n;
        }

        private Value percent(Ast.Percent p) {
            Value operand = Conversions.toNumber(scalarOf(p.operand()));
            return operand instanceof NumberValue n ? number(n.value() / 100) : operand;
        }

        private Value binary(Ast.Binary b) {
            Value left = scalarOf(b.left());
            Value right = scalarOf(b.right());
            return switch (b.op()) {
                case EQ, NE, LT, LE, GT, GE -> compare(b.op(), left, right);
                case CONCAT -> concat(left, right);
                default -> arithmetic(b.op(), left, right);
            };
        }

        private static Value compare(Ast.BinaryOp op, Value left, Value right) {
            if (left instanceof ErrorValue) {
                return left;
            }
            if (right instanceof ErrorValue) {
                return right;
            }
            int c = Comparison.compare(left, right);
            boolean result = switch (op) {
                case EQ -> c == 0;
                case NE -> c != 0;
                case LT -> c < 0;
                case LE -> c <= 0;
                case GT -> c > 0;
                default -> c >= 0;
            };
            return LogicalValue.of(result);
        }

        private static Value concat(Value left, Value right) {
            Value a = Conversions.toText(left);
            if (!(a instanceof TextValue ta)) {
                return a;
            }
            Value b = Conversions.toText(right);
            if (!(b instanceof TextValue tb)) {
                return b;
            }
            // довжина в кодових точках точна лише для склеєного тексту: розділена сурогатна пара на стику (A1 = "\uD83D",
            // A2 = "\uDE00") — одна кодова точка, тож довжини частин не складаються (DEV-59); виділення пам'яті обмежене сумою вхідних
            return TextValue.computed(ta.value() + tb.value());
        }

        private static Value arithmetic(Ast.BinaryOp op, Value left, Value right) {
            Value a = Conversions.toNumber(left);
            if (!(a instanceof NumberValue na)) {
                return a;
            }
            Value b = Conversions.toNumber(right);
            if (!(b instanceof NumberValue nb)) {
                return b;
            }
            double x = na.value();
            double y = nb.value();
            return switch (op) {
                case ADD -> number(x + y);
                case SUB -> number(x - y);
                case MUL -> number(x * y);
                case DIV -> y == 0 ? ErrorValue.DIV0 : number(x / y);
                default -> x == 0 && y < 0 ? ErrorValue.DIV0 : number(Math.pow(x, y));
            };
        }

        /** Переповнення й невизначені результати (наприклад, корінь із від'ємного) — {@code #NUM!}. */
        private static Value number(double value) {
            return Double.isFinite(value) ? new NumberValue(value) : ErrorValue.NUM;
        }
    }
}
