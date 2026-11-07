package formulaengine.workbook;

import formulaengine.eval.CellReader;
import formulaengine.eval.FormulaEvaluator;
import formulaengine.graph.CellKey;
import formulaengine.parser.Ast;
import formulaengine.parser.OpenFormulaParser;
import formulaengine.parser.ParseResult;
import formulaengine.ref.CellAddress;
import formulaengine.ref.RangeAddress;
import formulaengine.value.EmptyValue;
import formulaengine.value.ErrorCode;
import formulaengine.value.ErrorValue;
import formulaengine.value.NumberText;
import formulaengine.value.NumberValue;
import formulaengine.value.TextValue;
import formulaengine.value.Value;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.OptionalDouble;

/**
 * Оракул: наївний повний перерахунок з нуля. Не має графа залежностей, кешу між мутаціями й топологічного сортування:
 * залежності читаються з дерева, цикл — це клітинка, що досяжна сама з себе (замикання), решта обчислюється
 * рекурсивно з запам'ятовуванням у межах одного проходу.
 */
final class NaiveBook {

    private static final OpenFormulaParser PARSER = new OpenFormulaParser();

    private final Set<String> sheets = new HashSet<>();
    private final Map<CellKey, String> inputs = new LinkedHashMap<>();

    void addSheet(String name) {
        sheets.add(name);
    }

    /** @return {@code false}, якщо формула не розбирається: книга не змінюється, як і в справжній реалізації */
    boolean set(String sheet, String a1, String input) {
        if (input.startsWith("=") && !(PARSER.parse(input) instanceof ParseResult.Success)) {
            return false;
        }
        CellKey key = new CellKey(sheet, CellAddress.of(a1));
        if (input.isEmpty()) {
            inputs.remove(key);
        } else {
            inputs.put(key, input);
        }
        return true;
    }

    /** Значення всіх непорожніх клітинок. */
    Map<CellKey, Value> compute() {
        Map<CellKey, Ast> formulas = new LinkedHashMap<>();
        for (Map.Entry<CellKey, String> entry : inputs.entrySet()) {
            if (entry.getValue().startsWith("=")) {
                formulas.put(entry.getKey(), ((ParseResult.Success) PARSER.parse(entry.getValue())).ast());
            }
        }
        Map<CellKey, Set<CellKey>> reads = new HashMap<>();
        formulas.forEach((key, ast) -> reads.put(key, readCells(ast, key.sheet())));
        Set<CellKey> cyclic = new HashSet<>();
        for (CellKey start : formulas.keySet()) {
            if (reaches(start, start, reads, new HashSet<>())) {
                cyclic.add(start);
            }
        }
        Map<CellKey, Value> values = new HashMap<>();
        for (CellKey key : inputs.keySet()) {
            value(key, formulas, cyclic, values);
        }
        return values;
    }

    private boolean reaches(CellKey from, CellKey target, Map<CellKey, Set<CellKey>> reads, Set<CellKey> seen) {
        for (CellKey next : reads.getOrDefault(from, Set.of())) {
            if (next.equals(target)) {
                return true;
            }
            if (reads.containsKey(next) && seen.add(next) && reaches(next, target, reads, seen)) {
                return true;
            }
        }
        return false;
    }

    private Value value(CellKey key, Map<CellKey, Ast> formulas, Set<CellKey> cyclic, Map<CellKey, Value> memo) {
        if (!inputs.containsKey(key)) {
            return EmptyValue.INSTANCE;
        }
        Value known = memo.get(key);
        if (known != null) {
            return known;
        }
        Value result;
        if (!formulas.containsKey(key)) {
            String raw = inputs.get(key);
            OptionalDouble number = NumberText.parse(raw);
            result = number.isPresent() ? new NumberValue(number.getAsDouble()) : new TextValue(raw);
        } else if (cyclic.contains(key)) {
            result = new ErrorValue(ErrorCode.CIRCULAR);
        } else {
            result = new FormulaEvaluator().evaluate(formulas.get(key), key.address(), new RecursiveReader(key.sheet(), formulas, cyclic, memo));
        }
        memo.put(key, result);
        return result;
    }

    /** Існуючі клітинки, які формула може прочитати за своїм деревом. Область сум SUMIF береться за правилом специфікації. */
    private Set<CellKey> readCells(Ast ast, String sheet) {
        Set<CellKey> cells = new HashSet<>();
        walk(ast, sheet, cells);
        return cells;
    }

    private void walk(Ast node, String sheet, Set<CellKey> out) {
        switch (node) {
            case Ast.Reference ref -> addRange(ref.sheet() == null ? sheet : ref.sheet(), ref.toRange(), out);
            case Ast.Unary u -> walk(u.operand(), sheet, out);
            case Ast.Percent p -> walk(p.operand(), sheet, out);
            case Ast.Binary b -> {
                walk(b.left(), sheet, out);
                walk(b.right(), sheet, out);
            }
            case Ast.Call call -> {
                List<Ast> args = call.args();
                for (int i = 0; i < args.size(); i++) {
                    if (call.name().equals("SUMIF") && i == 2 && args.size() == 3
                            && args.get(0) instanceof Ast.Reference criteria && args.get(2) instanceof Ast.Reference sums) {
                        RangeAddress shape = criteria.toRange();
                        CellAddress origin = sums.toRange().topLeft();
                        int right = Math.min(origin.column() + shape.width() - 1, CellAddress.MAX_COLUMN);
                        int bottom = Math.min(origin.row() + shape.height() - 1, CellAddress.MAX_ROW);
                        addRange(sums.sheet() == null ? sheet : sums.sheet(), new RangeAddress(origin, new CellAddress(right, bottom)), out);
                    } else {
                        walk(args.get(i), sheet, out);
                    }
                }
            }
            default -> { }
        }
    }

    private void addRange(String sheet, RangeAddress range, Set<CellKey> out) {
        for (CellKey key : inputs.keySet()) {
            if (key.sheet().equals(sheet) && range.contains(key.address())) {
                out.add(key);
            }
        }
    }

    private final class RecursiveReader implements CellReader {
        private final String current;
        private final Map<CellKey, Ast> formulas;
        private final Set<CellKey> cyclic;
        private final Map<CellKey, Value> memo;

        RecursiveReader(String current, Map<CellKey, Ast> formulas, Set<CellKey> cyclic, Map<CellKey, Value> memo) {
            this.current = current;
            this.formulas = formulas;
            this.cyclic = cyclic;
            this.memo = memo;
        }

        private String resolve(String sheet) {
            return sheet == null ? current : sheet;
        }

        @Override
        public boolean hasSheet(String sheet) {
            return sheet == null || sheets.contains(sheet);
        }

        @Override
        public Value read(String sheet, CellAddress address) {
            return value(new CellKey(resolve(sheet), address), formulas, cyclic, memo);
        }

        @Override
        public List<Value> read(String sheet, RangeAddress range) {
            List<Value> values = new ArrayList<>();
            for (int row = range.topLeft().row(); row <= range.bottomRight().row(); row++) {
                for (int column = range.topLeft().column(); column <= range.bottomRight().column(); column++) {
                    values.add(read(sheet, new CellAddress(column, row)));
                }
            }
            return values;
        }

        @Override
        public CellAddress extent(String sheet) {
            int column = 1;
            int row = 1;
            for (CellKey key : inputs.keySet()) {
                if (key.sheet().equals(resolve(sheet))) {
                    column = Math.max(column, key.address().column());
                    row = Math.max(row, key.address().row());
                }
            }
            return new CellAddress(column, row);
        }
    }
}
