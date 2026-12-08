package formulaengine.version;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import formulaengine.journal.Edit;
import formulaengine.ref.CellAddress;
import formulaengine.ref.CellRef;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** U/G-тести сховища версій: знімки, дельти, відновлення стану, різниця. */
class VersionStoreTest {

    private static CellRef key(String sheet, String a1) {
        return new CellRef(sheet, CellAddress.of(a1));
    }

    private static Map<CellRef, String> state(String... pairs) {
        Map<CellRef, String> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            String[] parts = pairs[i].split("!");
            map.put(key(parts[0], parts[1]), pairs[i + 1]);
        }
        return map;
    }

    // DEV-34: Що зберігає версія
    @Test
    void theFirstVersionIsAFullSnapshotAndLaterOnesAreDeltasUntilTheThresholdIsExceeded() {
        VersionStore store = new VersionStore(2);
        store.save("one", state("S!A1", "1"));
        store.save("two", state("S!A1", "2"));                         // 1 зміна: дельта
        store.save("three", state("S!A1", "2", "S!A2", "x", "S!A3", "y")); // 2 зміни, усього 3 > 2: знімок
        store.save("four", state("S!A1", "2", "S!A2", "x", "S!A3", "y")); // 0 змін: дельта
        assertThat(store.entries()).extracting(VersionStore.Entry::full).containsExactly(true, false, true, false);
        assertThat(store.entries().get(3).changes()).isEmpty();
    }

    /**
     * Лічильник змін після знімка накопичується через кілька дельт: кожна дельта окремо менша за поріг, а разом вони
     * його перевищують. Те саме правило має діяти й у сховищі, відновленому з файлу (воно перераховує лічильник).
     */
    @Test
    void changesAccumulateAcrossSeveralDeltasUntilTheThresholdIsExceeded() {
        VersionStore store = new VersionStore(3);
        store.save("v1", state("S!A1", "1"));                                    // знімок
        store.save("v2", state("S!A1", "2"));                                    // 1 зміна, усього 1
        store.save("v3", state("S!A1", "3"));                                    // усього 2
        store.save("v4", state("S!A1", "4"));                                    // усього 3: рівно поріг, ще дельта
        assertThat(store.entries()).extracting(VersionStore.Entry::full).containsExactly(true, false, false, false);

        VersionStore restored = VersionStore.restore(3, store.entries());
        store.save("v5", state("S!A1", "5"));                                    // 3 + 1 > 3: знімок
        restored.save("v5", state("S!A1", "5"));
        assertThat(store.entries().get(4).full()).isTrue();
        assertThat(restored.entries().get(4).full()).as("відновлене сховище вирішує так само").isTrue();

        VersionStore early = VersionStore.restore(3, store.entries().subList(0, 3)); // знімок і дві дельти: усього 2
        early.save("v4", state("S!A1", "4"));
        early.save("v5", state("S!A1", "5"));
        assertThat(early.entries()).extracting(VersionStore.Entry::full).containsExactly(true, false, false, false, true);
    }

    @Test
    void aDeltaThatExactlyFillsTheThresholdStillStaysADelta() {
        VersionStore store = new VersionStore(2);
        store.save("one", state("S!A1", "1"));
        store.save("two", state("S!A1", "2", "S!A2", "x"));            // рівно 2 зміни
        assertThat(store.entries().get(1).full()).isFalse();
    }

    @Test
    void everyVersionIsRestoredExactlyWhateverTheChainOfDeltasLooksLike() {
        for (int threshold = 1; threshold <= 6; threshold++) {
            VersionStore store = new VersionStore(threshold);
            List<Map<CellRef, String>> saved = List.of(
                    state("S!A1", "1"),
                    state("S!A1", "1", "S!B1", "=[.A1]"),
                    state("S!B1", "=[.A1]+1", "T!A1", "t"),
                    state(),
                    state("T!A1", "back", "S!C9", "z", "S!A1", "9"),
                    state("T!A1", "back"));
            saved.forEach(s -> store.save("v", s));
            for (int i = 0; i < saved.size(); i++) {
                assertThat(store.stateOf(new VersionId(i + 1))).as("threshold %d, version %d", threshold, i + 1).isEqualTo(saved.get(i));
            }
        }
    }

    @Test
    void emptyTextMeansNoCellAndIsNeverStored() {
        VersionStore store = new VersionStore(5);
        store.save("v", state("S!A1", "1", "S!A2", ""));
        assertThat(store.stateOf(new VersionId(1))).containsOnlyKeys(key("S", "A1"));
        assertThat(store.list().get(0).cellCount()).isEqualTo(1);
    }

    // DEV-34: Що зберігає версія
    @Test
    void aCellWhoseTextIsOnlyWhitespaceIsStillACell() {
        VersionStore store = new VersionStore(5);
        store.save("v", state("S!A1", " ", "S!A2", "\u2003"));
        assertThat(store.stateOf(new VersionId(1))).containsEntry(key("S", "A1"), " ").containsEntry(key("S", "A2"), "\u2003");
        store.save("w", state("S!A1", " ", "S!A2", "x"));
        assertThat(store.stateOf(new VersionId(2))).containsEntry(key("S", "A1"), " ").containsEntry(key("S", "A2"), "x");
        assertThat(store.list().get(0).cellCount()).isEqualTo(2);
    }

    @Test
    void listReportsIdsNamesAndSizesInSaveOrder() {
        VersionStore store = new VersionStore(5);
        store.save("first", state("S!A1", "1"));
        store.save("second", state("S!A1", "1", "S!A2", "2"));
        store.save("third", state());
        assertThat(store.list()).containsExactly(
                new VersionInfo(new VersionId(1), "first", 1),
                new VersionInfo(new VersionId(2), "second", 2),
                new VersionInfo(new VersionId(3), "third", 0));
    }

    @Test
    void namesMayRepeatButCannotBeEmpty() {
        VersionStore store = new VersionStore(5);
        store.save("same", state());
        store.save("same", state());
        assertThat(store.list()).hasSize(2);
        assertThatThrownBy(() -> store.save("", state())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.save("  \t", state())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.save("\u2003", state())).as("пробіл Unicode, який trim() не прибирає").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.save(null, state())).isInstanceOf(NullPointerException.class);
        assertThat(store.list()).hasSize(2);
    }

    @Test
    void thresholdMustBePositive() {
        assertThatThrownBy(() -> new VersionStore(0)).isInstanceOf(IllegalArgumentException.class);
        new VersionStore(1);
    }

    @Test
    void unknownVersionsAreReportedWithTheirId() {
        VersionStore store = new VersionStore(5);
        store.save("v", state());
        assertThatThrownBy(() -> store.stateOf(new VersionId(2))).isInstanceOf(UnknownVersionException.class)
                .satisfies(e -> assertThat(((UnknownVersionException) e).id()).isEqualTo(new VersionId(2)));
        assertThatThrownBy(() -> store.stateOf(VersionId.CURRENT)).isInstanceOf(UnknownVersionException.class);
        assertThat(store.stateOf(new VersionId(1))).isEmpty();
    }

    @Test
    void diffListsOnlyChangedCellsInSheetRowColumnOrder() {
        Map<CellRef, String> from = state("S!B2", "1", "S!A1", "same", "S!C1", "gone", "A!Z9", "1");
        Map<CellRef, String> to = state("S!B2", "2", "S!A1", "same", "S!A2", "new", "A!Z9", "1");
        assertThat(VersionStore.diff(from, to)).containsExactly(
                new Edit(key("S", "C1"), "gone", ""),
                new Edit(key("S", "A2"), "", "new"),
                new Edit(key("S", "B2"), "1", "2"));
        assertThat(VersionStore.diff(from, from)).isEmpty();
    }

    @Test
    void orderingIsBySheetThenRowThenColumn() {
        assertThat(VersionStore.ORDER.compare(key("A", "Z9"), key("B", "A1"))).isNegative();
        assertThat(VersionStore.ORDER.compare(key("S", "Z1"), key("S", "A2"))).isNegative();
        assertThat(VersionStore.ORDER.compare(key("S", "A1"), key("S", "B1"))).isNegative();
        assertThat(VersionStore.ORDER.compare(key("S", "B1"), key("S", "A1"))).isPositive();
        assertThat(VersionStore.ORDER.compare(key("S", "A1"), key("S", "A1"))).isZero();
    }

    @Test
    void savingCopiesTheStateSoLaterChangesToTheMapDoNotLeakIn() {
        VersionStore store = new VersionStore(5);
        Map<CellRef, String> live = state("S!A1", "1");
        store.save("v", live);
        live.put(key("S", "A1"), "changed");
        assertThat(store.stateOf(new VersionId(1)).get(key("S", "A1"))).isEqualTo("1");
    }

    // ---- відновлення із записаних версій

    private static VersionStore.Entry full(int id, Map<CellRef, String> cells) {
        return new VersionStore.Entry(new VersionId(id), "v" + id, true, cells, List.of());
    }

    private static VersionStore.Entry delta(int id, Edit... changes) {
        return new VersionStore.Entry(new VersionId(id), "v" + id, false, Map.of(), List.of(changes));
    }

    @Test
    void aStoreRestoredFromItsEntriesBehavesLikeTheOriginal() {
        VersionStore original = new VersionStore(2);
        original.save("a", state("S!A1", "1"));
        original.save("b", state("S!A1", "2"));
        original.save("c", state("S!A1", "3", "S!A2", "x", "S!A3", "y"));
        VersionStore copy = VersionStore.restore(2, original.entries());
        assertThat(copy.list()).isEqualTo(original.list());
        for (int id = 1; id <= 3; id++) {
            assertThat(copy.stateOf(new VersionId(id))).isEqualTo(original.stateOf(new VersionId(id)));
        }
        copy.save("d", state("S!A1", "3"));
        original.save("d", state("S!A1", "3"));
        assertThat(copy.entries()).isEqualTo(original.entries());
    }

    @Test
    void restoringAnEmptyListGivesAnEmptyStore() {
        assertThat(VersionStore.restore(3, List.of()).list()).isEmpty();
    }

    @Test
    void inconsistentEntriesAreRejected() {
        Edit setA1 = new Edit(key("S", "A1"), "1", "2");
        assertThatThrownBy(() -> VersionStore.restore(3, List.of(delta(1)))).hasMessageContaining("first version");
        assertThatThrownBy(() -> VersionStore.restore(3, List.of(full(2, Map.of())))).hasMessageContaining("ids");
        assertThatThrownBy(() -> VersionStore.restore(3, List.of(full(1, Map.of()), full(3, Map.of())))).hasMessageContaining("ids");
        assertThatThrownBy(() -> VersionStore.restore(3, List.of(full(1, state("S!A1", "9")), delta(2, setA1))))
                .hasMessageContaining("did not have");
        assertThatThrownBy(() -> VersionStore.restore(3, List.of(full(1, state("S!A1", ""))))).hasMessageContaining("empty cell");
        assertThatThrownBy(() -> VersionStore.restore(3, List.of(new VersionStore.Entry(new VersionId(1), "", true, Map.of(), List.of()))))
                .hasMessageContaining("blank name");
    }

    @Test
    void theIdErrorNamesTheOffendingPosition() {
        assertThatThrownBy(() -> VersionStore.restore(3, List.of(full(1, Map.of()), full(3, Map.of()))))
                .hasMessageContaining("found v3 at position 2");
    }

    @Test
    void aRestoredStoreRemembersHowManyChangesSitInItsDeltas() {
        VersionStore store = VersionStore.restore(3, List.of(
                full(1, state("S!A1", "1")),
                delta(2, new Edit(key("S", "A1"), "1", "2"))));
        store.save("c", state("S!A1", "3", "S!A2", "x", "S!A3", "y")); // 1 + 3 > 3: новий знімок
        assertThat(store.entries().get(2).full()).isTrue();
        VersionStore fresh = VersionStore.restore(3, List.of(full(1, state("S!A1", "1"))));
        fresh.save("b", state("S!A1", "2", "S!A2", "x", "S!A3", "y")); // 0 + 3 = 3: ще дельта
        assertThat(fresh.entries().get(1).full()).isFalse();
        VersionStore afterSnapshot = VersionStore.restore(3, List.of(
                full(1, state("S!A1", "1")),
                delta(2, new Edit(key("S", "A1"), "1", "2")),
                full(3, state("S!A1", "2"))));
        afterSnapshot.save("d", state("S!A1", "3", "S!A2", "x", "S!A3", "y")); // лічильник скинуто знімком
        assertThat(afterSnapshot.entries().get(3).full()).isFalse();
    }

    @Test
    void aDeltaRightAfterAFullSnapshotHoldsOnlyWhatChangedSinceThatSnapshot() {
        VersionStore store = new VersionStore(10);
        store.save("a", state("S!A1", "1", "S!A2", "2"));
        store.save("b", state("S!A1", "1", "S!A2", "3"));
        assertThat(store.entries().get(1).full()).isFalse();
        assertThat(store.entries().get(1).changes()).as("лише A2, а не весь стан").containsExactly(new Edit(key("S", "A2"), "2", "3"));
        store.save("c", state("S!A1", "1", "S!A2", "3", "S!A3", "x"));
        assertThat(store.entries().get(2).changes()).containsExactly(new Edit(key("S", "A3"), "", "x"));
    }

    @Test
    void aDeltaMayCreateChangeAndClearCells() {
        VersionStore store = VersionStore.restore(3, List.of(
                full(1, state("S!A1", "1")),
                delta(2, new Edit(key("S", "A1"), "1", "2"), new Edit(key("S", "A2"), "", "new")),
                delta(3, new Edit(key("S", "A1"), "2", ""))));
        assertThat(store.stateOf(new VersionId(2))).isEqualTo(state("S!A1", "2", "S!A2", "new"));
        assertThat(store.stateOf(new VersionId(3))).isEqualTo(state("S!A2", "new"));
        assertThat(store.list()).extracting(VersionInfo::cellCount).containsExactly(1, 2, 1);
    }

    @Test
    void versionIdsKnowWhetherTheyAreTheCurrentState() {
        assertThat(VersionId.CURRENT.isCurrent()).isTrue();
        assertThat(new VersionId(1).isCurrent()).isFalse();
        assertThat(VersionId.CURRENT).hasToString("current");
        assertThat(new VersionId(7)).hasToString("v7");
        assertThatThrownBy(() -> new VersionId(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theSnapshotCadenceCountsEveryChangeOfADelta() {
        VersionStore store = new VersionStore(2);
        store.save("one", state("S!A1", "1"));
        store.save("two", state("S!A1", "2", "S!A2", "x"));   // 2 зміни: рівно поріг, дельта
        store.save("three", state("S!A1", "3", "S!A2", "x")); // ще 1 зміна, усього 3 > 2: знімок
        assertThat(store.entries().stream().map(VersionStore.Entry::full)).containsExactly(true, false, true);
    }
}
