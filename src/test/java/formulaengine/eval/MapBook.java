package formulaengine.eval;

import formulaengine.ref.CellAddress;
import formulaengine.ref.RangeAddress;
import formulaengine.value.EmptyValue;
import formulaengine.value.ErrorValue;
import formulaengine.value.LogicalValue;
import formulaengine.value.NumberValue;
import formulaengine.value.TextValue;
import formulaengine.value.Value;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Тестовий двійник книги: аркуші в пам'яті, запам'ятовує, які діапазони читали. */
final class MapBook implements CellReader {

    static final String CURRENT = "Sheet1";

    private final Map<String, Map<CellAddress, Value>> sheets = new HashMap<>();
    final List<RangeAddress> rangeReads = new ArrayList<>();
    int cellReads;

    MapBook() {
        sheets.put(CURRENT, new HashMap<>());
    }

    /** Значення за правилом: Double/Integer — число, String — текст, Boolean — логічне, ErrorValue — помилка. */
    MapBook put(String address, Object value) {
        return put(CURRENT, address, value);
    }

    MapBook put(String sheet, String address, Object value) {
        sheets.computeIfAbsent(sheet, s -> new HashMap<>()).put(CellAddress.of(address), toValue(value));
        return this;
    }

    private static Value toValue(Object value) {
        return switch (value) {
            case Value v -> v;
            case Number n -> new NumberValue(n.doubleValue());
            case String s -> new TextValue(s);
            case Boolean b -> LogicalValue.of(b);
            default -> throw new IllegalArgumentException(String.valueOf(value));
        };
    }

    /** Книга з перелічених пар «адреса, значення»: {@code cells("A1", 1, "A2", true)}. Дані лежать прямо в тесті. */
    static MapBook cells(Object... addressesAndValues) {
        MapBook book = new MapBook();
        for (int i = 0; i < addressesAndValues.length; i += 2) {
            book.put((String) addressesAndValues[i], addressesAndValues[i + 1]);
        }
        return book;
    }

    private Map<CellAddress, Value> sheet(String name) {
        return sheets.get(name == null ? CURRENT : name);
    }

    @Override
    public boolean hasSheet(String sheet) {
        return sheet == null || sheets.containsKey(sheet);
    }

    @Override
    public Value read(String sheet, CellAddress address) {
        cellReads++;
        return sheet(sheet).getOrDefault(address, EmptyValue.INSTANCE);
    }

    @Override
    public List<Value> read(String sheet, RangeAddress range) {
        rangeReads.add(range);
        if (range.cellCount() > MAX_RANGE_CELLS) {
            throw new formulaengine.eval.RangeTooLargeException(range.cellCount());
        }
        List<Value> result = new ArrayList<>();
        for (int row = range.topLeft().row(); row <= range.bottomRight().row(); row++) {
            for (int column = range.topLeft().column(); column <= range.bottomRight().column(); column++) {
                result.add(sheet(sheet).getOrDefault(new CellAddress(column, row), EmptyValue.INSTANCE));
            }
        }
        return result;
    }

    @Override
    public CellAddress extent(String sheet) {
        int column = 1;
        int row = 1;
        for (CellAddress a : sheet(sheet).keySet()) {
            column = Math.max(column, a.column());
            row = Math.max(row, a.row());
        }
        return new CellAddress(column, row);
    }
}
