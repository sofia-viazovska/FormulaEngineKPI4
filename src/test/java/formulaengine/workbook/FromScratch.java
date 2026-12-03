package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.ref.CellRef;
import formulaengine.value.Value;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Глобальний інваріант для будь-якого тесту книги: значення всіх клітинок дорівнюють перерахунку з нуля
 * наївним обчислювачем без графа залежностей. Приклад-тести викликають це в {@code @AfterEach}, тож кожен
 * їхній сценарій додатково звіряється з оракулом без жодного нового вхідного прикладу.
 */
public final class FromScratch {

    private FromScratch() {
    }

    public static void assertMatches(Workbook book) {
        Map<CellRef, CellView> state = new LinkedHashMap<>();
        for (String sheet : book.sheetNames()) {
            book.cells(sheet).forEach((address, view) -> state.put(new CellRef(sheet, address), view));
        }
        NaiveBook oracle = new NaiveBook();
        book.sheetNames().forEach(oracle::addSheet);
        state.forEach((key, view) -> assertThat(oracle.set(key.sheet(), key.address().toString(), view.input()))
                .as("вміст %s має розбиратись: %s", key, view.input()).isTrue());
        Map<CellRef, Value> expected = oracle.compute();
        assertThat(state.keySet()).as("непорожні клітинки").isEqualTo(expected.keySet());
        state.forEach((key, view) -> assertThat(view.value()).as("%s: значення проти перерахунку з нуля", key)
                .isEqualTo(expected.get(key)));
    }
}
