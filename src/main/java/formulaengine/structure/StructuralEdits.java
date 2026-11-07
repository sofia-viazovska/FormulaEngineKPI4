package formulaengine.structure;

import formulaengine.graph.CellKey;
import formulaengine.journal.Edit;
import formulaengine.parser.Ast;
import formulaengine.parser.OpenFormulaParser;
import formulaengine.parser.ParseResult;
import formulaengine.ref.CellAddress;
import formulaengine.ref.RangeAddress;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Обчислює, які зміни введеного тексту дає структурна операція: вставка чи видалення рядків і колонок,
 * автозаповнення. Нічого не застосовує: повертає список змін, який Workbook виконує як одну операцію.
 * Формули переписуються лише там, де змінилось дерево; решта зберігає введений текст.
 */
public final class StructuralEdits {

    private static final OpenFormulaParser PARSER = new OpenFormulaParser();

    private StructuralEdits() {
    }

    /**
     * Вставляє {@code count} порожніх рядків чи колонок перед {@code at}.
     *
     * @throws IllegalArgumentException некоректні числа або клітинки зійшли б із сітки
     */
    public static List<Edit> insert(Axis axis, String sheet, int at, int count, Map<CellKey, String> inputs) {
        checkIndex(axis, at, count);
        for (CellKey key : inputs.keySet()) {
            if (key.sheet().equals(sheet) && axis.of(key.address()) >= at && (long) axis.of(key.address()) + count > axis.max()) {
                throw new IllegalArgumentException("inserting would push " + key + " off the grid");
            }
        }
        return restructure(sheet, new Shift(axis, true, at, count), axis, inputs);
    }

    /** Видаляє {@code count} рядків чи колонок, починаючи з {@code at}; їхній вміст зникає. */
    public static List<Edit> delete(Axis axis, String sheet, int at, int count, Map<CellKey, String> inputs) {
        checkIndex(axis, at, count);
        if ((long) at + count - 1 > axis.max()) {
            throw new IllegalArgumentException("deleting beyond the grid: " + at + "+" + count);
        }
        return restructure(sheet, new Shift(axis, false, at, count), axis, inputs);
    }

    private static void checkIndex(Axis axis, int at, int count) {
        if (at < 1 || at > axis.max() || count < 1) {
            throw new IllegalArgumentException("invalid position or count: " + at + ", " + count);
        }
    }

    private static List<Edit> restructure(String target, Shift shift, Axis axis, Map<CellKey, String> inputs) {
        Map<CellKey, String> result = new LinkedHashMap<>();
        for (Map.Entry<CellKey, String> entry : inputs.entrySet()) {
            CellKey key = entry.getKey();
            String text = rewrite(entry.getValue(), ast -> ReferenceRewriter.map(ast, ref -> shift.reference(ref, key.sheet(), target)));
            CellKey place = key;
            if (key.sheet().equals(target)) {
                int moved = shift.cell(axis.of(key.address()));
                if (moved == Shift.GONE) {
                    continue; // клітинка видалена
                }
                place = new CellKey(key.sheet(), axis.with(key.address(), moved));
            }
            result.put(place, text);
        }
        return diff(inputs, result);
    }

    /**
     * Автозаповнення: клітинки {@code target} беруть вміст клітинок {@code source}, що повторюються плиткою.
     * Формули зсуваються на відстань від клітинки-джерела; порожні джерела очищають ціль.
     */
    public static List<Edit> fill(String sheet, RangeAddress source, RangeAddress target, Map<CellKey, String> inputs) {
        Map<CellKey, String> result = new LinkedHashMap<>(inputs);
        for (int row = target.topLeft().row(); row <= target.bottomRight().row(); row++) {
            for (int column = target.topLeft().column(); column <= target.bottomRight().column(); column++) {
                int sourceColumn = source.topLeft().column() + Math.floorMod(column - source.topLeft().column(), source.width());
                int sourceRow = source.topLeft().row() + Math.floorMod(row - source.topLeft().row(), source.height());
                String text = inputs.getOrDefault(new CellKey(sheet, new CellAddress(sourceColumn, sourceRow)), "");
                Translate translate = new Translate(column - sourceColumn, row - sourceRow);
                String moved = rewrite(text, ast -> ReferenceRewriter.map(ast, translate::reference));
                result.put(new CellKey(sheet, new CellAddress(column, row)), moved);
            }
        }
        return diff(inputs, result);
    }

    /** Переписує формулу; текст, що не формула, і формулу без змін у дереві повертає без змін. */
    private static String rewrite(String input, java.util.function.UnaryOperator<Ast> transform) {
        if (!input.startsWith("=")) {
            return input;
        }
        ParseResult.Success parsed = (ParseResult.Success) PARSER.parse(input);
        Ast changed = transform.apply(parsed.ast());
        return changed.equals(parsed.ast()) ? input : PARSER.print(new ParseResult.Success(changed, parsed.forceRecalc()));
    }

    private static List<Edit> diff(Map<CellKey, String> before, Map<CellKey, String> after) {
        Set<CellKey> keys = new LinkedHashSet<>(before.keySet());
        keys.addAll(after.keySet());
        List<Edit> edits = new ArrayList<>();
        for (CellKey key : keys) {
            Edit edit = new Edit(key, before.getOrDefault(key, ""), after.getOrDefault(key, ""));
            if (!edit.isNoop()) {
                edits.add(edit);
            }
        }
        return edits;
    }
}
