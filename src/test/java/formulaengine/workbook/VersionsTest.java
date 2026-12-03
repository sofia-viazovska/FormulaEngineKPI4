package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import formulaengine.journal.Edit;
import formulaengine.ref.CellAddress;
import formulaengine.ref.CellRef;
import formulaengine.value.NumberValue;
import formulaengine.version.UnknownVersionException;
import formulaengine.version.VersionId;
import formulaengine.version.VersionInfo;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** U/G-тести версій книги: збереження, різниця, відновлення як звичайна операція журналу. */
class VersionsTest {

    private Workbook book;
    private Sheet s;
    private Versions versions;

    @BeforeEach
    void setUp() {
        book = new Workbook();
        s = book.addSheet("S");
        versions = book.versions();
    }

    @org.junit.jupiter.api.AfterEach
    void valuesMatchRecalculationFromScratch() {
        FromScratch.assertMatches(book);
    }

    private static CellRef key(String a1) {
        return new CellRef("S", CellAddress.of(a1));
    }

    private static NumberValue num(double v) {
        return new NumberValue(v);
    }

    @Test
    void savedVersionsAreListedInOrderWithTheirNamesAndSizes() {
        s.setCell("A1", "1");
        VersionId first = versions.save("before");
        s.setCell("A2", "=[.A1]+1");
        VersionId second = versions.save("after");
        assertThat(first).isEqualTo(new VersionId(1));
        assertThat(second).isEqualTo(new VersionId(2));
        assertThat(versions.list()).containsExactly(new VersionInfo(first, "before", 1), new VersionInfo(second, "after", 2));
    }

    @Test
    void diffBetweenTwoVersionsListsTheCellsWhoseInputDiffers() {
        s.setCell("A1", "1");
        s.setCell("A3", "keep");
        VersionId a = versions.save("a");
        s.setCell("A1", "10");
        s.setCell("A2", "new");
        s.setCell("A3", "");
        VersionId b = versions.save("b");
        assertThat(versions.diff(a, b)).containsExactly(
                new Edit(key("A1"), "1", "10"), new Edit(key("A2"), "", "new"), new Edit(key("A3"), "keep", ""));
        assertThat(versions.diff(b, a)).containsExactly(
                new Edit(key("A1"), "10", "1"), new Edit(key("A2"), "new", ""), new Edit(key("A3"), "", "keep"));
        assertThat(versions.diff(a, a)).isEmpty();
    }

    @Test
    void diffAgainstTheCurrentStateSeesUnsavedEdits() {
        s.setCell("A1", "1");
        VersionId a = versions.save("a");
        assertThat(versions.diff(a, versions.current())).isEmpty();
        s.setCell("A1", "2");
        assertThat(versions.diff(a, versions.current())).containsExactly(new Edit(key("A1"), "1", "2"));
        assertThat(versions.diff(versions.current(), a)).containsExactly(new Edit(key("A1"), "2", "1"));
    }

    @Test
    void diffComparesInputTextNotValues() {
        s.setCell("A1", "=1+1");
        VersionId a = versions.save("a");
        s.setCell("A1", "2");
        assertThat(versions.diff(a, versions.current())).containsExactly(new Edit(key("A1"), "=1+1", "2"));
    }

    // DEV-33: Відновлення версії
    @Test
    void restoreBringsBackTextsAndRecalculatesEverythingThatDependsOnThem() {
        s.setCell("A1", "10");
        s.setCell("A2", "=[.A1]*2");
        s.setCell("A3", "=[.A2]+1");
        VersionId v1 = versions.save("v1");
        s.setCell("A1", "1");
        s.setCell("A4", "extra");
        s.setCell("A2", "=[.A1]*100");
        versions.restore(v1);
        assertThat(s.getCell("A1").input()).isEqualTo("10");
        assertThat(s.getValue("A2")).isEqualTo(num(20));
        assertThat(s.getValue("A3")).isEqualTo(num(21));
        assertThat(s.getCell("A4").input()).isEmpty();
        assertThat(s.cells()).hasSize(3);
    }

    @Test
    void restoreIsOneUndoableStepAndOneEventAndDoesNotRewriteTheHistory() {
        s.setCell("A1", "1");
        VersionId v1 = versions.save("v1");
        s.setCell("A1", "2");
        s.setCell("B1", "=[.A1]");
        int steps = book.history().size();
        List<ChangeSet> events = new ArrayList<>();
        book.subscribe(events::add);
        versions.restore(v1);
        assertThat(events).hasSize(1);
        assertThat(book.history()).hasSize(steps + 1);
        assertThat(book.undoLabel()).contains("Restore v1");
        assertThat(book.undo()).isTrue();
        assertThat(s.getCell("A1").input()).isEqualTo("2");
        assertThat(s.getValue("B1")).isEqualTo(num(2));
        assertThat(book.redo()).isTrue();
        assertThat(s.getCell("A1").input()).isEqualTo("1");
        assertThat(s.getCell("B1").input()).isEmpty();
    }

    @Test
    void restoringTheStateThatIsAlreadyCurrentChangesNothingAndLeavesNoStep() {
        s.setCell("A1", "1");
        VersionId v1 = versions.save("v1");
        int steps = book.history().size();
        List<ChangeSet> events = new ArrayList<>();
        book.subscribe(events::add);
        versions.restore(v1);
        assertThat(book.history()).hasSize(steps);
        assertThat(events).isEmpty();
    }

    @Test
    void restoringAnUnknownVersionFailsAndChangesNothing() {
        s.setCell("A1", "1");
        versions.save("v1");
        s.setCell("A1", "2");
        int steps = book.history().size();
        assertThatThrownBy(() -> versions.restore(new VersionId(5))).isInstanceOf(UnknownVersionException.class);
        assertThatThrownBy(() -> versions.restore(VersionId.CURRENT)).isInstanceOf(UnknownVersionException.class);
        assertThat(s.getCell("A1").input()).isEqualTo("2");
        assertThat(book.history()).hasSize(steps);
        assertThatThrownBy(() -> versions.diff(new VersionId(9), versions.current())).isInstanceOf(UnknownVersionException.class);
    }

    @Test
    void sheetsAddedAfterAVersionStayButAreEmptiedByRestore() {
        s.setCell("A1", "1");
        VersionId v1 = versions.save("v1");
        Sheet later = book.addSheet("Later");
        later.setCell("A1", "=[$S.A1]+1");
        versions.restore(v1);
        assertThat(book.hasSheet("Later")).isTrue();
        assertThat(later.cells()).isEmpty();
        assertThat(s.getCell("A1").input()).isEqualTo("1");
    }

    @Test
    void restoreWorksAcrossSheetsAndAfterStructuralEdits() {
        Sheet t = book.addSheet("T");
        s.setCell("A1", "5");
        t.setCell("A1", "=[$S.A1]*2");
        VersionId v1 = versions.save("v1");
        s.insertRows(1, 2);
        t.setCell("B1", "x");
        versions.restore(v1);
        assertThat(s.getCell("A1").input()).isEqualTo("5");
        assertThat(s.getCell("A3").input()).isEmpty();
        assertThat(t.getCell("A1").input()).isEqualTo("=[$S.A1]*2");
        assertThat(t.getValue("A1")).isEqualTo(num(10));
        assertThat(t.getCell("B1").input()).isEmpty();
    }

    @Test
    void versionsAreNotPartOfTheUndoHistory() {
        s.setCell("A1", "1");
        versions.save("v1");
        assertThat(book.history()).hasSize(1);
        book.undo();
        assertThat(versions.list()).hasSize(1);
    }

    @Test
    void savingInsideATransactionIsRefused() {
        book.transaction("t", () -> assertThatThrownBy(() -> versions.save("v")).isInstanceOf(IllegalStateException.class));
        assertThat(versions.list()).isEmpty();
    }

    @Test
    void restoreInsideATransactionJoinsIt() {
        s.setCell("A1", "1");
        VersionId v1 = versions.save("v1");
        s.setCell("A1", "2");
        int steps = book.history().size();
        book.transaction("group", () -> {
            versions.restore(v1);
            s.setCell("B1", "9");
        });
        assertThat(book.history()).hasSize(steps + 1);
        assertThat(book.undo()).isTrue();
        assertThat(s.getCell("A1").input()).isEqualTo("2");
        assertThat(s.getCell("B1").input()).isEmpty();
    }

    @Test
    void manyVersionsWithASmallThresholdAllRestoreExactly() {
        Workbook small = new Workbook(new formulaengine.eval.FormulaEvaluator(), 2);
        Sheet sheet = small.addSheet("S");
        List<VersionId> ids = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            sheet.setCell("A" + i, String.valueOf(i));
            sheet.setCell("B1", "=SUM([.A1:.A8])");
            ids.add(small.versions().save("v" + i));
        }
        for (int i = 7; i >= 0; i--) {
            small.versions().restore(ids.get(i));
            assertThat(sheet.cells()).hasSize(i + 2);
            assertThat(sheet.getValue("B1")).isEqualTo(num((i + 1) * (i + 2) / 2.0));
        }
    }
}
