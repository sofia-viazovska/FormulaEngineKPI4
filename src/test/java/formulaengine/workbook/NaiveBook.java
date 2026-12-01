package formulaengine.workbook;

import formulaengine.eval.CellReader;
import formulaengine.eval.FormulaEvaluator;
import formulaengine.graph.Dependency;
import formulaengine.graph.DependencyExtractor;
import formulaengine.parser.Ast;
import formulaengine.parser.OpenFormulaParser;
import formulaengine.parser.ParseResult;
import formulaengine.ref.CellAddress;
import formulaengine.ref.CellRef;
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
import java.util.OptionalDouble;
import java.util.Set;

/**
 * Оракул: наївний повний перерахунок з нуля. Не має графа залежностей, кешу між мутаціями й топологічного сортування:
 * залежності читаються з дерева, цикл — це клітинка, що досяжна сама з себе (замикання), решта обчислюється
 * рекурсивно з запам'ятовуванням у межах одного проходу.
 */
final class NaiveBook {

    private static final OpenFormulaParser PARSER = new OpenFormulaParser();

    private final Set<String> sheets = new HashSet<>();
    private final Map<CellRef, String> inputs = new LinkedHashMap<>();

    void addSheet(String name) {
        sheets.add(name);
    }

    /** @return {@code false}, якщо формула не розбирається: книга не змінюється, як і в справжній реалізації */
    boolean set(String sheet, String a1, String input) {
        if (input.startsWith("=") && !(PARSER.parse(input) instanceof ParseResult.Success)) {
            return false;
        }
        CellRef key = new CellRef(sheet, CellAddress.of(a1));
        if (input.isEmpty()) {
            inputs.remove(key);
        } else {
            inputs.put(key, input);
        }
        return true;
    }

    /** Значення всіх непорожніх клітинок. */
    Map<CellRef, Value> compute() {
        Map<CellRef, Ast> formulas = new LinkedHashMap<>();
        for (Map.Entry<CellRef, String> entry : inputs.entrySet()) {
            if (entry.getValue().startsWith("=")) {
                formulas.put(entry.getKey(), ((ParseResult.Success) PARSER.parse(entry.getValue())).ast());
            }
        }
        Map<CellRef, Set<CellRef>> reads = new HashMap<>();
        formulas.forEach((key, ast) -> reads.put(key, readCells(ast, key.sheet())));
        Set<CellRef> cyclic = new HashSet<>();
        for (CellRef start : formulas.keySet()) {
            if (reaches(start, start, reads, new HashSet<>())) {
                cyclic.add(start);
            }
        }
        Map<CellRef, Value> values = new HashMap<>();
        for (CellRef key : inputs.keySet()) {
            value(key, formulas, cyclic, values);
        }
        return values;
    }

    private boolean reaches(CellRef from, CellRef target, Map<CellRef, Set<CellRef>> reads, Set<CellRef> seen) {
        for (CellRef next : reads.getOrDefault(from, Set.of())) {
            if (next.equals(target)) {
                return true;
            }
            if (reads.containsKey(next) && seen.add(next) && reaches(next, target, reads, seen)) {
                return true;
            }
        }
        return false;
    }

    private Value value(CellRef key, Map<CellRef, Ast> formulas, Set<CellRef> cyclic, Map<CellRef, Value> memo) {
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

    /**
     * Існуючі клітинки, які формула може прочитати. Області беруться з {@link DependencyExtractor}: що формула справді
     * читає лише в цих областях, перевіряє окрема властивість (кожне читання лежить у залежностях), а не копія правил тут.
     */
    private Set<CellRef> readCells(Ast ast, String sheet) {
        Set<CellRef> cells = new HashSet<>();
        for (Dependency dependency : DependencyExtractor.extract(ast, sheet)) {
            addRange(dependency.sheet(), dependency.range(), cells);
        }
        return cells;
    }

    private void addRange(String sheet, RangeAddress range, Set<CellRef> out) {
        for (CellRef key : inputs.keySet()) {
            if (key.sheet().equals(sheet) && range.contains(key.address())) {
                out.add(key);
            }
        }
    }

    private final class RecursiveReader implements CellReader {
        private final String current;
        private final Map<CellRef, Ast> formulas;
        private final Set<CellRef> cyclic;
        private final Map<CellRef, Value> memo;

        RecursiveReader(String current, Map<CellRef, Ast> formulas, Set<CellRef> cyclic, Map<CellRef, Value> memo) {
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
            return value(new CellRef(resolve(sheet), address), formulas, cyclic, memo);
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
            for (CellRef key : inputs.keySet()) {
                if (key.sheet().equals(resolve(sheet))) {
                    column = Math.max(column, key.address().column());
                    row = Math.max(row, key.address().row());
                }
            }
            return new CellAddress(column, row);
        }
    }
}
