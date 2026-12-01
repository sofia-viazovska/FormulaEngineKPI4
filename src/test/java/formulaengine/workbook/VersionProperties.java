package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.eval.FormulaEvaluator;
import formulaengine.journal.Edit;
import formulaengine.ref.CellRef;
import formulaengine.version.VersionId;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;
import net.jqwik.api.constraints.IntRange;

/**
 * P-12…P-13: версії книги. Після будь-якої послідовності операцій, undo/redo, збережень і відновлень:
 * відновлена версія — це рівно той введений текст, що був збережений (і значення збігаються з перерахунком з нуля);
 * diff між будь-якими двома версіями збігається з брутфорс-порівнянням збережених копій; відновлення — один крок
 * undo; збереження й завантаження книги відтворюють той самий стан, версії й байти.
 */
class VersionProperties {

    /** Дія над книгою; {@code copies} — повні копії введеного тексту на момент кожного збереження (оракул). */
    record Action(String text, Runner run) {
        @Override
        public String toString() {
            return text;
        }
    }

    interface Runner {
        void apply(Workbook book, List<Map<CellRef, String>> copies);
    }

    @Provide
    Arbitrary<List<Action>> actions() {
        Arbitrary<Action> edit = HistoryProperties.operation().map(op -> new Action(op.text(), (book, copies) -> {
            try {
                op.step().apply(book);
            } catch (IllegalArgumentException rejected) {
                // відхилена операція не змінює книгу
            }
        }));
        Arbitrary<Action> undo = Arbitraries.just(new Action("undo", (book, copies) -> book.undo()));
        Arbitrary<Action> redo = Arbitraries.just(new Action("redo", (book, copies) -> book.redo()));
        Arbitrary<Action> save = Arbitraries.just(new Action("save version", (book, copies) -> {
            copies.add(inputs(book));
            assertThat(book.versions().save("v" + copies.size())).isEqualTo(new VersionId(copies.size()));
        }));
        Arbitrary<Action> restore = Arbitraries.integers().between(0, 99).map(k -> new Action("restore #" + k, (book, copies) -> {
            if (copies.isEmpty()) {
                return;
            }
            int index = k % copies.size();
            Map<CellRef, String> before = inputs(book);
            int steps = book.history().size();
            book.versions().restore(new VersionId(index + 1));
            assertThat(inputs(book)).as("після відновлення v%d", index + 1).isEqualTo(copies.get(index));
            HistoryProperties.assertMatchesFromScratch(book, "відновлення v" + (index + 1));
            if (book.history().size() > steps) {
                assertThat(book.history().size()).as("відновлення — один крок").isEqualTo(steps + 1);
                assertThat(book.undo()).isTrue();
                assertThat(inputs(book)).as("undo відновлення").isEqualTo(before);
                assertThat(book.redo()).isTrue();
                assertThat(inputs(book)).isEqualTo(copies.get(index));
            } else {
                assertThat(before).as("без кроку журналу стан не змінився").isEqualTo(copies.get(index));
            }
        }));
        return Arbitraries.frequencyOf(Tuple.of(10, edit), Tuple.of(2, undo), Tuple.of(2, redo), Tuple.of(4, save), Tuple.of(3, restore))
                .list().ofMinSize(1).ofMaxSize(30);
    }

    private static Map<CellRef, String> inputs(Workbook book) {
        Map<CellRef, String> state = new LinkedHashMap<>();
        HistoryProperties.snapshot(book).forEach((key, view) -> state.put(key, view.input()));
        return state;
    }

    private static Workbook run(List<Action> actions, int threshold, List<Map<CellRef, String>> copies) {
        Workbook book = new Workbook(new FormulaEvaluator(), threshold);
        book.addSheet("S1");
        book.addSheet("S2");
        for (Action action : actions) {
            action.run().apply(book, copies);
        }
        return book;
    }

    /** Брутфорс-різниця без VersionStore: перебір усіх клітинок обох станів і впорядкування за рядком тексту. */
    private static List<Edit> bruteDiff(Map<CellRef, String> from, Map<CellRef, String> to) {
        Set<CellRef> keys = new LinkedHashSet<>(from.keySet());
        keys.addAll(to.keySet());
        List<CellRef> ordered = new ArrayList<>(keys);
        ordered.sort((a, b) -> sortKey(a).compareTo(sortKey(b)));
        List<Edit> edits = new ArrayList<>();
        for (CellRef key : ordered) {
            String before = from.containsKey(key) ? from.get(key) : "";
            String after = to.containsKey(key) ? to.get(key) : "";
            if (!before.equals(after)) {
                edits.add(new Edit(key, before, after));
            }
        }
        return edits;
    }

    private static String sortKey(CellRef key) {
        return key.sheet() + "|" + String.format("%08d|%08d", key.address().row(), key.address().column());
    }

    @Property(tries = 700)
    void everySavedVersionIsRestoredExactlyAndDiffsMatchBruteForce(@ForAll("actions") List<Action> actions,
            @ForAll @IntRange(min = 1, max = 6) int threshold) {
        List<Map<CellRef, String>> copies = new ArrayList<>();
        Workbook book = run(actions, threshold, copies);
        assertThat(book.versions().list()).hasSize(copies.size());
        Map<CellRef, String> current = inputs(book);
        for (int i = 0; i < copies.size(); i++) {
            VersionId id = new VersionId(i + 1);
            assertThat(book.versions().list().get(i).cellCount()).isEqualTo(copies.get(i).size());
            assertThat(book.versions().diff(id, book.versions().current())).as("v%d → поточний", i + 1)
                    .isEqualTo(bruteDiff(copies.get(i), current));
            for (int j = 0; j < copies.size(); j++) {
                assertThat(book.versions().diff(id, new VersionId(j + 1))).as("v%d → v%d", i + 1, j + 1)
                        .isEqualTo(bruteDiff(copies.get(i), copies.get(j)));
            }
        }
    }

    @Property(tries = 400)
    void savingAndLoadingReproducesTheBookItsVersionsAndTheBytes(@ForAll("actions") List<Action> actions,
            @ForAll @IntRange(min = 1, max = 6) int threshold) throws IOException {
        List<Map<CellRef, String>> copies = new ArrayList<>();
        Workbook book = run(actions, threshold, copies);
        ByteArrayOutputStream first = new ByteArrayOutputStream();
        book.save(first);
        Workbook loaded = Workbook.load(new ByteArrayInputStream(first.toByteArray()));
        assertThat(loaded.sheetNames()).isEqualTo(book.sheetNames());
        assertThat(HistoryProperties.snapshot(loaded)).isEqualTo(HistoryProperties.snapshot(book));
        HistoryProperties.assertMatchesFromScratch(loaded, "завантаження");
        assertThat(loaded.versions().list()).isEqualTo(book.versions().list());
        for (int i = 0; i < copies.size(); i++) {
            assertThat(loaded.versions().diff(new VersionId(i + 1), loaded.versions().current()))
                    .isEqualTo(bruteDiff(copies.get(i), inputs(loaded)));
        }
        ByteArrayOutputStream second = new ByteArrayOutputStream();
        loaded.save(second);
        assertThat(second.toByteArray()).isEqualTo(first.toByteArray());
        assertThat(loaded.canUndo()).isFalse();
    }
}
