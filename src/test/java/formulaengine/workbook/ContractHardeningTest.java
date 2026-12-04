package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import formulaengine.journal.Journal;
import formulaengine.parser.OpenFormulaParser;
import formulaengine.ref.CellAddress;
import formulaengine.ref.CellRef;
import formulaengine.ref.RangeAddress;
import formulaengine.value.NumberValue;
import formulaengine.version.VersionId;
import formulaengine.version.VersionStore;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Договір публічного API: порожнє значення (null) відхиляється з {@link NullPointerException}, у повідомленні якого названо
 * параметр; результати, що віддають внутрішній стан версій, незмінні; поріг знімків версій за замовчуванням — 200 змін.
 */
class ContractHardeningTest {

    private final Workbook book = new Workbook();
    private final Sheet sheet = book.addSheet("S");

    private static void refused(String parameter, org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(NullPointerException.class).hasMessage(parameter);
    }

    @Test
    void theWorkbookRefusesNullsAndNamesTheParameter() {
        refused("out", () -> book.save(null));
        refused("file", () -> book.saveToFile(null));
        refused("file", () -> Workbook.loadFromFile(null));
        refused("in", () -> Workbook.load(null));
        refused("name", () -> book.addSheet(null));
        refused("sheet", () -> book.sheet(null));
        refused("label", () -> book.transaction(null, () -> { }));
        refused("action", () -> book.transaction("x", null));
        refused("listener", () -> book.subscribe(null));
    }

    @Test
    void aSheetRefusesNullsAndNamesTheParameter() {
        refused("address", () -> sheet.setCell((CellAddress) null, "1"));
        refused("address", () -> sheet.getCell((CellAddress) null));
        refused("source", () -> sheet.fill(null, RangeAddress.of("A1")));
        refused("target", () -> sheet.fill(RangeAddress.of("A1"), null));
    }

    @Test
    void versionsRefuseNullIdentifiersAndNames() {
        refused("id", () -> book.versions().restore(null));
        refused("id", () -> book.versions().diff(null, VersionId.CURRENT));
        refused("id", () -> book.versions().diff(VersionId.CURRENT, null));
        refused("name", () -> new VersionStore(5).save(null, Map.of()));
        refused("id", () -> new VersionStore(5).stateOf(null));
    }

    @Test
    void theLowerLevelsRefuseNullsToo() {
        refused("operation", () -> new Journal().record(null));
        refused("formula", () -> new OpenFormulaParser().parse(null));
        refused("a1", () -> CellAddress.of(null));
        refused("input", () -> ParsedInput.classify(null, new OpenFormulaParser()));
    }

    private static Map<CellRef, String> state(String... pairs) {
        Map<CellRef, String> state = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            state.put(new CellRef("S", CellAddress.of(pairs[i])), pairs[i + 1]);
        }
        return state;
    }

    @Test
    void whatTheVersionStoreHandsOutCannotBeUsedToChangeIt() {
        VersionStore store = new VersionStore(2);
        VersionId one = store.save("one", state("A1", "1"));
        VersionId two = store.save("two", state("A1", "2"));
        VersionId three = store.save("three", state("A1", "3", "A2", "x", "A3", "y"));
        CellRef extra = new CellRef("S", CellAddress.of("Z9"));
        for (VersionId id : List.of(one, two, three)) {
            assertThat(store.stateOf(id)).as("stateOf " + id).isUnmodifiable();
            Map<CellRef, String> copy = store.stateOf(id);
            assertThatThrownBy(() -> copy.put(extra, "x")).isInstanceOf(UnsupportedOperationException.class);
        }
        for (VersionStore.Entry entry : store.entries()) {
            assertThatThrownBy(() -> entry.cells().put(extra, "x")).as("entry " + entry.id())
                    .isInstanceOf(UnsupportedOperationException.class);
        }
        assertThatThrownBy(() -> store.entries().clear()).isInstanceOf(UnsupportedOperationException.class);
        VersionStore restored = VersionStore.restore(2, store.entries());
        assertThatThrownBy(() -> restored.stateOf(three).put(extra, "x")).isInstanceOf(UnsupportedOperationException.class);
        assertThat(store.stateOf(one)).containsOnlyKeys(new CellRef("S", CellAddress.of("A1")));
    }

    private static List<String> kindsOfSavedVersions(Workbook book) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.save(out);
        Matcher matcher = Pattern.compile("\"kind\"\\s*:\\s*\"(\\w+)\"").matcher(out.toString(java.nio.charset.StandardCharsets.UTF_8));
        List<String> kinds = new ArrayList<>();
        while (matcher.find()) {
            kinds.add(matcher.group(1));
        }
        return kinds;
    }

    /** Поріг за замовчуванням: версія зберігається дельтою, поки змін від останнього знімка не більше 200; 201-ша дає знімок. */
    @Test
    void theDefaultSnapshotThresholdIsTwoHundredChanges() throws Exception {
        assertThat(Workbook.DEFAULT_SNAPSHOT_THRESHOLD).isEqualTo(200);
        sheet.setCell("A1", "0");
        book.versions().save("first");                         // знімок
        for (int row = 2; row <= 201; row++) {
            sheet.setCell("A" + row, "x");                     // 200 змін
        }
        book.versions().save("at the limit");                  // рівно 200: ще дельта
        sheet.setCell("A202", "x");
        book.versions().save("over the limit");                // 201-ша зміна: знімок
        assertThat(kindsOfSavedVersions(book)).containsExactly("snapshot", "delta", "snapshot");

        // той самий поріг діє після завантаження файла
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.save(out);
        Workbook loaded = Workbook.load(new java.io.ByteArrayInputStream(out.toByteArray()));
        Sheet s = loaded.sheet("S");
        for (int row = 203; row <= 402; row++) {
            s.setCell("A" + row, "y");
        }
        loaded.versions().save("after load, at the limit");    // рівно 200 змін від знімка: дельта
        s.setCell("A403", "y");
        loaded.versions().save("after load, over the limit");  // знімок
        assertThat(kindsOfSavedVersions(loaded)).containsExactly("snapshot", "delta", "snapshot", "delta", "snapshot");
    }

    /** Ціль автозаповнення рівно на одну клітинку більша за ліміт 2^22 відхиляється (DEV-73). */
    @Test
    void aFillTargetOneCellOverTheLimitIsRefused() {
        RangeAddress target = RangeAddress.of("A1:E838861"); // 5 × 838 861 = 4 194 305
        assertThat(target.cellCount()).isEqualTo((1L << 22) + 1);
        assertThatThrownBy(() -> sheet.fill(RangeAddress.of("A1"), target))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("4194305");
    }

    @Test
    void aRangeOnTheLastRowOrColumnOfTheGridIsRecalculated() {
        sheet.setCell("B1", "=SUM([.A1:.A1048576])");
        sheet.setCell("A1048576", "5");
        assertThat(sheet.getValue("B1")).isEqualTo(new NumberValue(5));
        sheet.setCell("A1048576", "7");
        assertThat(sheet.getValue("B1")).isEqualTo(new NumberValue(7));
        sheet.setCell("D1", "=SUM([.A1048576:.B1048576])");
        sheet.setCell("B1048576", "3");
        assertThat(sheet.getValue("D1")).isEqualTo(new NumberValue(10));
        sheet.setCell("A1048576", "1");
        assertThat(sheet.getValue("D1")).isEqualTo(new NumberValue(4));
        sheet.setCell("E1", "=SUM([.A1:.A1])");
        sheet.setCell("A1", "2");
        assertThat(sheet.getValue("E1")).isEqualTo(new NumberValue(2));
        sheet.setCell("F1", "=SUM([.XFD1:.XFD1048576])");
        sheet.setCell("XFD1048576", "9");
        assertThat(sheet.getValue("F1")).isEqualTo(new NumberValue(9));
        sheet.setCell("XFD1", "1");
        assertThat(sheet.getValue("F1")).isEqualTo(new NumberValue(10));
    }

    @Test
    void eachSubscriptionIsSeparateAndItsHandleIsIdempotent() {
        int[] calls = {0};
        ChangeListener listener = change -> calls[0]++;
        Runnable first = book.subscribe(listener);
        Runnable second = book.subscribe(listener);
        sheet.setCell("A1", "1");
        assertThat(calls[0]).as("те саме об'єкт підписано двічі: двічі й викликано").isEqualTo(2);
        first.run();
        first.run(); // повторний виклик того самого дескриптора нічого не робить
        sheet.setCell("A1", "2");
        assertThat(calls[0]).as("друга підписка жива").isEqualTo(3);
        second.run();
        sheet.setCell("A1", "3");
        assertThat(calls[0]).isEqualTo(3);
    }

    // DEV-06: ліміт довжини формули рахується в символах
    @Test
    void aFormulaOfSixHundredCharactersOutsideTheBmpIsAccepted() {
        SetCellResult result = sheet.setCell("A1", "=\"" + "😀".repeat(600) + "\"");
        assertThat(result).isInstanceOf(SetCellResult.Accepted.class);
        assertThat(sheet.setCell("A2", "=\"" + "😀".repeat(1022) + "\"")).isInstanceOf(SetCellResult.Rejected.class);
    }
}
