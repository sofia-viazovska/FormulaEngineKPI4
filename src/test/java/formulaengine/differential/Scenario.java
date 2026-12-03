package formulaengine.differential;

import java.util.List;
import java.util.Map;

/**
 * Один аркуш для порівняння: дані в {@code A1:C6} (адреса → введений текст) і формули у стовпці E,
 * по одній у рядку: {@code E1}, {@code E2}, … Формули можуть посилатися на попередні клітинки стовпця E.
 * {@code expectedDivergences} — формули (текст), де відомо, що LibreOffice дає інший результат, з ідентифікатором
 * відхилення в docs/deviations.md.
 */
record Scenario(String name, Map<String, String> data, List<String> formulas, Map<String, String> expectedDivergences) {

    Scenario(String name, Map<String, String> data, List<String> formulas) {
        this(name, data, formulas, Map.of());
    }

    static final String FORMULA_COLUMN = "E";

    /** Підібрані вручну сценарії: кожна їхня розбіжність має бути названа за формулою, а не за загальним правилом. */
    boolean curated() {
        return name.equals("C0") || name.equals("K0");
    }

    String formulaAddress(int index) {
        return FORMULA_COLUMN + (index + 1);
    }
}
