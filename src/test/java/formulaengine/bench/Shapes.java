package formulaengine.bench;

import formulaengine.ref.CellAddress;
import java.util.LinkedHashMap;
import java.util.Map;

/** Форми графів залежностей для вимірювань: ланцюжок, віяло й сітка. Кожна повертає введений текст клітинок аркуша S. */
final class Shapes {

    static final String SHEET = "S";

    private Shapes() {
    }

    private static String a1(int column, int row) {
        return new CellAddress(column, row).toString();
    }

    /** {@code A1 = 1, A(i) = A(i-1) + 1}: зміна першої клітинки зачіпає всі, останньої — лише її саму. */
    static Map<String, String> chain(int n) {
        Map<String, String> inputs = new LinkedHashMap<>();
        inputs.put("A1", "1");
        for (int row = 2; row <= n; row++) {
            inputs.put(a1(1, row), "=[.A" + (row - 1) + "]+1");
        }
        return inputs;
    }

    /** {@code A(i) = i}, {@code B1 = SUM(A1:A(n))}, {@code C(i) = B1 + i}: зміна будь-якого A зачіпає B1 і всі C. */
    static Map<String, String> fan(int n) {
        Map<String, String> inputs = new LinkedHashMap<>();
        for (int row = 1; row <= n; row++) {
            inputs.put(a1(1, row), Integer.toString(row));
        }
        inputs.put("B1", "=SUM([.A1:.A" + n + "])");
        for (int row = 1; row <= n; row++) {
            inputs.put(a1(3, row), "=[.B1]+" + row);
        }
        return inputs;
    }

    /** Сітка side×side: перший рядок і стовпець — числа, решта {@code = зверху + ліворуч}. */
    static Map<String, String> grid(int side) {
        Map<String, String> inputs = new LinkedHashMap<>();
        for (int row = 1; row <= side; row++) {
            for (int column = 1; column <= side; column++) {
                String value = row == 1 || column == 1
                        ? "1"
                        : "=[." + a1(column, row - 1) + "]+[." + a1(column - 1, row) + "]";
                inputs.put(a1(column, row), value);
            }
        }
        return inputs;
    }

    /**
     * Наростаючі підсумки: {@code A(i) = i}, {@code B(i) = SUM(A$1:A(i))}. Кожна формула читає свій діапазон, тож у графі n
     * різних діапазонів: правка останнього A зачіпає одну формулу, першого — всі.
     */
    static Map<String, String> runningTotals(int n) {
        Map<String, String> inputs = new LinkedHashMap<>();
        for (int row = 1; row <= n; row++) {
            inputs.put(a1(1, row), Integer.toString(row));
        }
        for (int row = 1; row <= n; row++) {
            inputs.put(a1(2, row), "=SUM([.$A$1:.A" + row + "])");
        }
        return inputs;
    }
}
