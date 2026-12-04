package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import formulaengine.ref.CellAddress;
import formulaengine.ref.CellRef;
import formulaengine.ref.RangeAddress;
import formulaengine.value.EmptyValue;
import formulaengine.value.ErrorCode;
import formulaengine.value.ErrorValue;
import formulaengine.value.NumberValue;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** U/G-тести вставки й видалення рядків і колонок та автозаповнення. */
class StructuralTest {

    private Workbook book;
    private Sheet s;

    @BeforeEach
    void setUp() {
        book = new Workbook();
        s = book.addSheet("S");
        s.setCell("A1", "1");
        s.setCell("A2", "2");
        s.setCell("A3", "3");
    }

    @AfterEach
    void valuesMatchRecalculationFromScratch() {
        FromScratch.assertMatches(book);
    }

    private String in(Sheet sheet, String a1) {
        return sheet.getCell(a1).input();
    }

    private static NumberValue num(double v) {
        return new NumberValue(v);
    }

    private static ErrorValue ref() {
        return new ErrorValue(ErrorCode.REF);
    }

    // ---- вставка рядків

    // DEV-29: Вставка й видалення рядків і колонок
    @Test
    void insertingRowsMovesCellsAndExpandsRangesThatSpanTheInsertion() {
        s.setCell("B1", "=SUM([.A1:.A3])");
        s.setCell("B2", "=[.A3]");
        s.insertRows(2, 1);
        assertThat(in(s, "A1")).isEqualTo("1");
        assertThat(in(s, "A2")).isEmpty();
        assertThat(in(s, "A3")).isEqualTo("2");
        assertThat(in(s, "A4")).isEqualTo("3");
        assertThat(in(s, "B1")).isEqualTo("=SUM([.A1:.A4])");
        assertThat(in(s, "B2")).isEmpty();
        assertThat(in(s, "B3")).isEqualTo("=[.A4]");
        assertThat(s.getValue("B1")).isEqualTo(num(6));
        assertThat(s.getValue("B3")).isEqualTo(num(3));
    }

    @Test
    void insertionAtTheStartOfARangeShiftsTheWholeRangeAndAfterItLeavesItAlone() {
        s.setCell("B1", "=SUM([.A2:.A3])");
        s.setCell("C1", "=SUM([.A1:.A3])");
        s.insertRows(2, 2);
        assertThat(in(s, "B1")).isEqualTo("=SUM([.A4:.A5])");
        assertThat(in(s, "C1")).isEqualTo("=SUM([.A1:.A5])");
        s.insertRows(6, 3);
        assertThat(in(s, "B1")).isEqualTo("=SUM([.A4:.A5])");
        assertThat(s.getValue("B1")).isEqualTo(num(5));
    }

    @Test
    void insertionBeyondEverythingChangesNothingAndNoJournalEntryIsMade() {
        s.setCell("B1", "=[.A3]");
        int steps = book.history().size();
        ChangeSet changes = s.insertRows(100, 5);
        assertThat(changes.isEmpty()).isTrue();
        assertThat(in(s, "B1")).isEqualTo("=[.A3]");
        assertThat(book.history()).hasSize(steps);
    }

    @Test
    void wholeColumnReferencesAreUntouchedByRowsAndRowRangesShift() {
        s.setCell("C1", "=SUM([.A:.A])");
        s.setCell("D1", "=SUM([.2:.3])");
        s.setCell("E1", "=SUM([.4:.5])");
        s.insertRows(3, 1);
        assertThat(in(s, "C1")).isEqualTo("=SUM([.A:.A])");
        assertThat(in(s, "D1")).isEqualTo("=SUM([.2:.4])");
        assertThat(in(s, "E1")).isEqualTo("=SUM([.5:.6])");
    }

    @Test
    void absoluteReferencesShiftToo() {
        s.setCell("B1", "=[.$A$3]+[.A$2]");
        s.insertRows(1, 1);
        assertThat(in(s, "B2")).isEqualTo("=[.$A$4]+[.A$3]");
    }

    @Test
    void referencesToAnotherSheetAreRewrittenOnlyWhenThatSheetChanges() {
        Sheet data = book.addSheet("Data");
        data.setCell("A1", "=[$S.A3]");
        data.setCell("A2", "=[.A1]");
        s.setCell("B1", "=[$Data.A2]");
        s.insertRows(1, 1);
        assertThat(in(data, "A1")).isEqualTo("=[$S.A4]");
        assertThat(in(data, "A2")).isEqualTo("=[.A1]");
        assertThat(in(s, "B2")).isEqualTo("=[$Data.A2]");
        assertThat(data.getValue("A1")).isEqualTo(num(3));
        data.insertRows(1, 1);
        assertThat(in(s, "B2")).isEqualTo("=[$Data.A3]");
        assertThat(in(data, "A2")).isEqualTo("=[$S.A4]");
        assertThat(in(data, "A3")).isEqualTo("=[.A2]");
    }

    @Test
    void insertingColumnsWorksTheSameWayAlongTheOtherAxis() {
        s.setCell("B1", "=SUM([.A1:.B1])");
        s.setCell("C1", "=[.B1]");
        s.setCell("D1", "=SUM([.A:.B])");
        s.insertColumns(2, 1);
        assertThat(in(s, "B1")).isEmpty();
        assertThat(in(s, "C1")).isEqualTo("=SUM([.A1:.C1])");
        assertThat(in(s, "D1")).isEqualTo("=[.C1]");
        assertThat(in(s, "E1")).isEqualTo("=SUM([.A:.C])");
        assertThat(s.getValue("D1")).isEqualTo(s.getValue("C1"));
    }

    @Test
    void insertionThatPushesACellOffTheGridIsRejectedAndChangesNothing() {
        s.setCell("A1048576", "last");
        assertThatThrownBy(() -> s.insertRows(1, 1)).isInstanceOf(formulaengine.structure.GridFullException.class);
        assertThatThrownBy(() -> s.insertColumns(1, 16384)).isInstanceOf(formulaengine.structure.GridFullException.class);
        assertThat(in(s, "A1048576")).isEqualTo("last");
        assertThat(in(s, "A1")).isEqualTo("1");
        assertThat(book.history()).hasSize(4);
    }

    @Test
    void aReferenceThatIsPushedOffTheGridBecomesRefAndARangeEndIsClamped() {
        s.setCell("B1", "=[.A1048576]");
        s.setCell("B2", "=SUM([.A1048570:.A1048576])");
        s.insertRows(1, 1);
        assertThat(in(s, "B2")).isEqualTo("=[#REF!]");
        assertThat(in(s, "B3")).isEqualTo("=SUM([.A1048571:.A1048576])");
        assertThat(s.getValue("B2")).isEqualTo(ref());
    }

    // ---- видалення рядків

    @Test
    void deletingRowsRemovesTheirCellsMovesTheRestAndShrinksRanges() {
        s.setCell("B1", "=SUM([.A1:.A3])");
        s.setCell("B2", "x");
        s.deleteRows(2, 1);
        assertThat(in(s, "A1")).isEqualTo("1");
        assertThat(in(s, "A2")).isEqualTo("3");
        assertThat(in(s, "A3")).isEmpty();
        assertThat(in(s, "B1")).isEqualTo("=SUM([.A1:.A2])");
        assertThat(in(s, "B2")).isEmpty();
        assertThat(s.getValue("B1")).isEqualTo(num(4));
    }

    @Test
    void aReferenceToADeletedCellBecomesRefAndUndoBringsItBack() {
        s.setCell("C1", "=[.A2]*10");
        s.setCell("C2", "=SUM([.A2:.A3])");
        s.setCell("C3", "=C1");
        s.deleteRows(2, 2);
        assertThat(in(s, "C1")).isEqualTo("=[#REF!]*10");
        assertThat(s.getValue("C1")).isEqualTo(ref());
        assertThat(s.cells().keySet()).containsExactlyInAnyOrder(CellAddress.of("A1"), CellAddress.of("C1"));
        book.undo();
        assertThat(in(s, "C1")).isEqualTo("=[.A2]*10");
        assertThat(in(s, "C2")).isEqualTo("=SUM([.A2:.A3])");
        assertThat(s.getValue("C1")).isEqualTo(num(20));
        assertThat(s.getValue("C2")).isEqualTo(num(5));
        assertThat(in(s, "A3")).isEqualTo("3");
    }

    @Test
    void rangesAreCutAtTheDeletedPart() {
        Sheet f = book.addSheet("F");
        f.setCell("A1", "=SUM([$S.A1:.A3])");  // кінець у видаленому
        f.setCell("A2", "=SUM([$S.A2:.A5])");  // початок у видаленому
        f.setCell("A3", "=SUM([$S.A1:.A5])");  // видалене всередині
        f.setCell("A4", "=SUM([$S.A3:.A5])");  // видалений лише початок
        f.setCell("A5", "=SUM([$S.A1:.A2])");  // повністю перед
        f.setCell("A6", "=SUM([$S.A4:.A5])");  // повністю після
        s.deleteRows(3, 1);
        assertThat(in(f, "A1")).isEqualTo("=SUM([$S.A1:.A2])");
        assertThat(in(f, "A2")).isEqualTo("=SUM([$S.A2:.A4])");
        assertThat(in(f, "A3")).isEqualTo("=SUM([$S.A1:.A4])");
        assertThat(in(f, "A4")).isEqualTo("=SUM([$S.A3:.A4])");
        assertThat(in(f, "A5")).isEqualTo("=SUM([$S.A1:.A2])");
        assertThat(in(f, "A6")).isEqualTo("=SUM([$S.A3:.A4])");
        f.setCell("B1", "=SUM([$S.A1:.A4])");
        s.deleteRows(1, 2);
        assertThat(in(f, "B1")).isEqualTo("=SUM([$S.A1:.A2])");
        f.setCell("B2", "=SUM([$S.A2:.A3])");
        s.deleteRows(1, 3);
        assertThat(in(f, "B2")).isEqualTo("=SUM([#REF!])");
        assertThat(f.getValue("B2")).isEqualTo(ref());
    }

    @Test
    void deletingColumnsAndReversedRanges() {
        s.setCell("C1", "5");
        s.setCell("B2", "=SUM([.D1:.B1])");
        s.deleteColumns(1, 1);
        assertThat(in(s, "A2")).isEqualTo("=SUM([.C1:.A1])");
        assertThat(s.getValue("A2")).isEqualTo(num(5));
        s.insertColumns(1, 2);
        assertThat(in(s, "C2")).isEqualTo("=SUM([.E1:.C1])");
    }

    @Test
    void deletionMovesFormulasAndTheirDependentsAreRecalculatedOnce() {
        s.setCell("B3", "=[.A3]+1");
        s.setCell("C3", "=[.B3]+1");
        List<CellRef> trace = new ArrayList<>();
        book.setTrace((cell, circular) -> trace.add(cell));
        s.deleteRows(1, 1);
        assertThat(in(s, "B2")).isEqualTo("=[.A2]+1");
        assertThat(in(s, "C2")).isEqualTo("=[.B2]+1");
        assertThat(s.getValue("C2")).isEqualTo(num(5));
        assertThat(trace).doesNotHaveDuplicates();
    }

    @Test
    void invalidStructuralArgumentsThrowAndChangeNothing() {
        assertThatThrownBy(() -> s.insertRows(0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.insertRows(1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.insertRows(1048577, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.deleteRows(1048576, 2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.deleteColumns(16384, 2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.deleteRows(-1, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.fill(null, RangeAddress.of("A1"))).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> s.fill(RangeAddress.of("A1"), null)).isInstanceOf(NullPointerException.class);
        assertThat(book.history()).hasSize(3);
    }

    @Test
    void aStructuralOperationIsOneStepOneEvent() {
        s.setCell("B1", "=SUM([.A1:.A3])");
        List<ChangeSet> events = new ArrayList<>();
        book.subscribe(events::add);
        int before = book.history().size();
        s.deleteRows(1, 1);
        assertThat(book.history()).hasSize(before + 1);
        assertThat(book.undoLabel()).contains("Delete 1 row(s) at 1");
        assertThat(events).hasSize(1);
        book.undo();
        assertThat(events).hasSize(2);
        assertThat(s.getValue("B1")).isEqualTo(num(6));
        assertThat(in(s, "A1")).isEqualTo("1");
    }

    @Test
    void structuralOperationsInsideATransactionAreMergedWithTheOtherSteps() {
        book.transaction("restructure", () -> {
            s.insertRows(1, 1);
            s.setCell("A1", "header");
            assertThat(s.getValue("A2")).isEqualTo(num(1));
        });
        assertThat(book.history()).containsExactly("restructure", "Set S!A3", "Set S!A2", "Set S!A1");
        book.undo();
        assertThat(in(s, "A1")).isEqualTo("1");
        assertThat(in(s, "A4")).isEmpty();
    }

    // ---- автозаповнення

    // DEV-30: Автозаповнення
    @Test
    void fillCopiesFormulasShiftingRelativePartsAndKeepingAbsoluteOnes() {
        s.setCell("B1", "=[.A1]*[.$C$1]+[.A$2]");
        ChangeSet changes = s.fill(RangeAddress.of("B1"), RangeAddress.of("B2:B3"));
        assertThat(in(s, "B2")).isEqualTo("=[.A2]*[.$C$1]+[.A$2]");
        assertThat(in(s, "B3")).isEqualTo("=[.A3]*[.$C$1]+[.A$2]");
        assertThat(changes.isEmpty()).isFalse();
        assertThat(book.history()).hasSize(5);
        s.fill(RangeAddress.of("B1"), RangeAddress.of("C1"));
        assertThat(in(s, "C1")).isEqualTo("=[.B1]*[.$C$1]+[.B$2]");
    }

    @Test
    void fillRepeatsTheSourceAsTilesAndCopiesConstants() {
        s.fill(RangeAddress.of("A1:A2"), RangeAddress.of("A1:A6"));
        assertThat(in(s, "A3")).isEqualTo("1");
        assertThat(in(s, "A4")).isEqualTo("2");
        assertThat(in(s, "A5")).isEqualTo("1");
        assertThat(in(s, "A6")).isEqualTo("2");
        s.setCell("D1", "a");
        s.setCell("E1", "b");
        s.fill(RangeAddress.of("D1:E1"), RangeAddress.of("D3:G4"));
        assertThat(in(s, "F3")).isEqualTo("a");
        assertThat(in(s, "G4")).isEqualTo("b");
    }

    @Test
    void fillWithAnEmptySourceClearsTheTargetAndTilingIsAlignedToTheSource() {
        s.fill(RangeAddress.of("C1"), RangeAddress.of("A1:A3"));
        assertThat(s.cells()).isEmpty();
        book.undo();
        s.fill(RangeAddress.of("A2:A3"), RangeAddress.of("A1"));
        assertThat(in(s, "A1")).isEqualTo("3");
    }

    @Test
    void fillShiftsReferencesToOtherSheetsAndBreaksThoseThatLeaveTheGrid() {
        book.addSheet("Data");
        s.setCell("B1", "=[$Data.A1]+[.A1048576]");
        s.fill(RangeAddress.of("B1"), RangeAddress.of("B2"));
        assertThat(in(s, "B2")).isEqualTo("=[$Data.A2]+[#REF!]");
        s.setCell("C1", "==SUM([.A1:.A3])");
        s.fill(RangeAddress.of("C1"), RangeAddress.of("D1"));
        assertThat(in(s, "D1")).isEqualTo("==SUM([.B1:.B3])");
    }

    @Test
    void fillOfWholeColumnReferencesShiftsOnlyTheColumnPart() {
        s.setCell("C1", "=SUM([.A:.A])");
        s.fill(RangeAddress.of("C1"), RangeAddress.of("D1"));
        assertThat(in(s, "D1")).isEqualTo("=SUM([.B:.B])");
        s.setCell("E1", "=SUM([.2:.3])");
        s.fill(RangeAddress.of("E1"), RangeAddress.of("E5"));
        assertThat(in(s, "E5")).isEqualTo("=SUM([.6:.7])");
    }

    @Test
    void fillOverItsOwnSourceDoesNothing() {
        s.setCell("B1", "=[.A1]");
        int steps = book.history().size();
        assertThat(s.fill(RangeAddress.of("B1"), RangeAddress.of("B1")).isEmpty()).isTrue();
        assertThat(book.history()).hasSize(steps);
    }

    @Test
    void cellsListsEverythingRowByRow() {
        s.setCell("C1", "c");
        s.setCell("B2", "=[.A2]");
        assertThat(s.cells().keySet()).containsExactly(
                CellAddress.of("A1"), CellAddress.of("C1"), CellAddress.of("A2"), CellAddress.of("B2"), CellAddress.of("A3"));
        assertThat(s.cells().get(CellAddress.of("B2"))).isEqualTo(new CellView("=[.A2]", num(2), true));
        assertThat(s.getValue("Z9")).isEqualTo(EmptyValue.INSTANCE);
    }

    // ---- межі сітки та результати операцій (добивання мутантів)

    @Test
    void referencesLandingExactlyOnTheLastRowAreKeptAndOnesBeyondItAreBroken() {
        Sheet f = book.addSheet("F");
        f.setCell("A1", "=[$S.A1048575]");
        f.setCell("A2", "=SUM([$S.A1048575:.A1048576])");
        f.setCell("A3", "=SUM([$S.A1048576:.A1048576])");
        s.insertRows(1, 1);
        assertThat(in(f, "A1")).isEqualTo("=[$S.A1048576]");
        assertThat(in(f, "A2")).isEqualTo("=SUM([$S.A1048576:.A1048576])");
        assertThat(in(f, "A3")).isEqualTo("=[#REF!]".replace("=[#REF!]", "=SUM([#REF!])"));
    }

    @Test
    void insertionAtTheEdgeOfTheGridIsCheckedPrecisely() {
        s.setCell("A1048575", "x");
        s.insertRows(1, 1);                       // клітинка потрапляє рівно в останній рядок
        assertThat(in(s, "A1048576")).isEqualTo("x");
        assertThatThrownBy(() -> s.insertRows(1048576, 1)).isInstanceOf(formulaengine.structure.GridFullException.class);
        assertThatThrownBy(() -> s.insertRows(1, 1)).isInstanceOf(formulaengine.structure.GridFullException.class);
        s.setCell("A1048576", "");
        s.insertRows(1048576, 1);                 // нічого не лежить у зоні зсуву
        s.insertColumns(16384, 1);
        assertThatThrownBy(() -> s.insertColumns(1, 16384)).isInstanceOf(formulaengine.structure.GridFullException.class);
    }

    @Test
    void aFullGridIsNotAProgrammerError() {
        s.setCell("A1048576", "x");
        assertThatThrownBy(() -> s.insertRows(1, 1)).isNotInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void deletionAtTheEdgeOfTheGridIsCheckedPrecisely() {
        s.deleteRows(1048576, 1);
        s.deleteRows(1048575, 2);
        s.deleteColumns(16384, 1);
        s.deleteColumns(16383, 2);
        assertThatThrownBy(() -> s.deleteRows(1048576, 2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.deleteRows(1048575, 3)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.deleteRows(1048577, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.deleteRows(1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.deleteColumns(1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.deleteRows(0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.insertColumns(16385, 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aRangeStartingInTheLastDeletedRowCollapsesOntoTheDeletionPoint() {
        Sheet f = book.addSheet("F");
        f.setCell("A1", "=SUM([$S.A3:.A5])");
        f.setCell("A2", "=SUM([$S.A1:.A2])");
        s.deleteRows(2, 2);
        assertThat(in(f, "A1")).isEqualTo("=SUM([$S.A2:.A3])");
        assertThat(in(f, "A2")).isEqualTo("=SUM([$S.A1:.A1])");
    }

    @Test
    void reversedRangesKeepTheirOrderAfterInsertionAndDeletion() {
        Sheet f = book.addSheet("F");
        f.setCell("A1", "=SUM([$S.A3:.A1])");
        s.insertRows(2, 1);
        assertThat(in(f, "A1")).isEqualTo("=SUM([$S.A4:.A1])");
        s.deleteRows(1, 1);
        assertThat(in(f, "A1")).isEqualTo("=SUM([$S.A3:.A1])");
    }

    @Test
    void readingInsideATransactionSeesRecalculatedValues() {
        s.setCell("B1", "=[.A1]+1");
        book.transaction("t", () -> {
            s.setCell("A1", "10");
            assertThat(s.cells().get(CellAddress.of("B1")).value()).isEqualTo(num(11));
            s.setCell("A1", "20");
            assertThat(s.getValue("B1")).isEqualTo(num(21));
        });
    }

    private static CellRef ref(String address) {
        return new CellRef("S", CellAddress.of(address));
    }

    @Test
    void setCellReportsTheCellsWhoseValueChanged() {
        s.setCell("B1", "=SUM([.A1:.A3])");
        SetCellResult.Accepted set = Results.accepted(s.setCell("A1", "10"));
        assertThat(set.changes().changes()).extracting(ChangeSet.Change::cell).contains(ref("B1"));
    }

    @Test
    void deletingARowThatHeldASummedValueReportsTheChangedSums() {
        s.setCell("D1", "=SUM([.A1:.A3])");
        s.setCell("A2", "5");
        ChangeSet removal = s.deleteRows(2, 1);
        assertThat(removal.changes()).extracting(ChangeSet.Change::cell).contains(ref("D1"));
    }

    @Test
    void deletingAColumnThatHeldASummedValueReportsTheChangedSums() {
        s.setCell("D1", "=SUM([.A1:.B1])");
        s.setCell("B1", "5");
        ChangeSet removal = s.deleteColumns(2, 1);
        assertThat(removal.changes()).extracting(ChangeSet.Change::cell).contains(ref("D1"));
    }

    @Test
    void insertingBlankRowsOrColumnsBeyondTheDataChangesNoValuesSoTheirChangeSetsAreEmpty() {
        s.setCell("B1", "=SUM([.A1:.A3])");
        assertThat(s.insertRows(100, 1).changes()).isEmpty();
        assertThat(s.insertColumns(100, 1).changes()).isEmpty();
    }

    @Test
    void structuralOperationsInsideATransactionReportNothingUntilItCommits() {
        s.setCell("B1", "=SUM([.A1:.A3])");
        book.transaction("t", () -> {
            assertThat(s.setCell("A1", "1")).isEqualTo(new SetCellResult.Deferred());
            assertThat(s.insertRows(1, 1).isEmpty()).isTrue();
            assertThat(s.deleteRows(1, 1).isEmpty()).isTrue();
        });
    }

    @Test
    void historyLabelsNameTheAxisAndTheKindOfOperation() {
        s.setCell("E5", "x");
        s.insertRows(2, 3);
        assertThat(book.undoLabel()).contains("Insert 3 row(s) at 2");
        s.insertColumns(2, 1);
        assertThat(book.undoLabel()).contains("Insert 1 column(s) at 2");
        s.deleteColumns(2, 1);
        assertThat(book.undoLabel()).contains("Delete 1 column(s) at 2");
        s.deleteRows(2, 3);
        assertThat(book.undoLabel()).contains("Delete 3 row(s) at 2");
        s.fill(RangeAddress.of("A1"), RangeAddress.of("B1:B2"));
        assertThat(book.undoLabel()).contains("Fill B1:B2");
    }

    @Test
    void fillTilesAlignToTheSourceCornerNotToTheOrigin() {
        s.setCell("B1", "p");
        s.setCell("C1", "q");
        s.setCell("D1", "r");
        s.fill(RangeAddress.of("B1:D1"), RangeAddress.of("E1:J1"));
        assertThat(java.util.stream.Stream.of("E1", "F1", "G1", "H1", "I1", "J1").map(a -> in(s, a)))
                .containsExactly("p", "q", "r", "p", "q", "r");
        s.setCell("L2", "u");
        s.setCell("L3", "v");
        s.setCell("L4", "w");
        s.fill(RangeAddress.of("L2:L4"), RangeAddress.of("L5:L10"));
        assertThat(java.util.stream.Stream.of("L5", "L6", "L7", "L8", "L9", "L10").map(a -> in(s, a)))
                .containsExactly("u", "v", "w", "u", "v", "w");
    }

    /** Заповнює {@code target} формулою з {@code source} і повертає введений текст у {@code target}. */
    private String filled(String source, String sourceInput, String target) {
        s.setCell(source, sourceInput);
        s.fill(RangeAddress.of(source), RangeAddress.of(target));
        return in(s, target);
    }

    @Test
    void fillingLeftOffTheGridBreaksAReferenceToTheMissingColumn() {
        assertThat(filled("B1", "=[.A1]", "A1")).isEqualTo("=[#REF!]");
    }

    @Test
    void fillingLeftBreaksOnlyTheReferenceThatLeavesTheGrid() {
        assertThat(filled("B5", "=[.B5]+[.A6]", "A5")).isEqualTo("=[.A5]+[#REF!]");
    }

    @Test
    void fillingUpOffTheGridBreaksAReferenceAboveRowOne() {
        assertThat(filled("B2", "=[.B1]", "B1")).isEqualTo("=[#REF!]");
    }

    @Test
    void fillingUpKeepsAReferenceThatStillLandsOnRowOne() {
        assertThat(filled("C3", "=[.A2]", "C2")).isEqualTo("=[.A1]");
    }

    @Test
    void fillingLeftKeepsAReferenceThatStillLandsOnColumnA() {
        assertThat(filled("D3", "=[.B3]", "C3")).isEqualTo("=[.A3]");
    }

    @Test
    void fillingRightOffTheLastColumnBreaksTheReference() {
        assertThat(filled("XFC1", "=[.XFD1]", "XFD1")).isEqualTo("=[#REF!]");
    }

    @Test
    void fillingRightKeepsAReferenceThatStillLandsOnTheLastColumn() {
        assertThat(filled("XFB2", "=[.XFC2]", "XFC2")).isEqualTo("=[.XFD2]");
    }

    @Test
    void fillingDownKeepsAReferenceThatStillLandsOnTheLastRow() {
        assertThat(filled("E1048574", "=[.E1048575]", "E1048575")).isEqualTo("=[.E1048576]");
    }

    @Test
    void fillingDownOffTheLastRowBreaksTheReference() {
        s.setCell("E1048575", "=[.E1048576]");
        s.fill(RangeAddress.of("E1048575"), RangeAddress.of("E1048576"));
        assertThat(in(s, "E1048576")).isEqualTo("=[#REF!]");
    }

    @Test
    void aCellInTheLastRowOfAnotherSheetDoesNotBlockInsertion() {
        Sheet other = book.addSheet("F");
        other.setCell("A1048576", "x");
        other.setCell("XFD1", "y");
        s.insertRows(1, 1);
        s.insertColumns(1, 1);
        assertThat(in(other, "A1048576")).isEqualTo("x");
        assertThat(in(other, "XFD1")).isEqualTo("y");
    }

    @Test
    void formulasThatAreNotAffectedKeepTheirOriginalText() {
        s.setCell("B1", "=  [.A1]  +  1");
        s.setCell("B2", "=[.A3]");
        s.insertRows(3, 1);
        assertThat(in(s, "B1")).isEqualTo(s.getCell("B1").input()).contains("  +  ");
        assertThat(in(s, "B2")).isEqualTo("=[.A4]");
    }

    @Test
    void anOperationThatChangesNothingLeavesNoUndoStep() {
        Workbook empty = new Workbook();
        Sheet blank = empty.addSheet("S");
        assertThat(blank.insertRows(1, 1).isEmpty()).isTrue();
        assertThat(blank.deleteColumns(2, 3).isEmpty()).isTrue();
        assertThat(empty.canUndo()).isFalse();
        assertThat(empty.history()).isEmpty();
    }

    @Test
    void insideATransactionEveryOperationIsDeferredAndTheEventComesAtTheEnd() {
        s.setCell("B1", "=[.A1]+1");
        java.util.List<ChangeSet> events = new java.util.ArrayList<>();
        book.subscribe(events::add);
        book.transaction("t", () -> {
            assertThat(s.setCell("A1", "10")).isEqualTo(new SetCellResult.Deferred());
            assertThat(s.insertRows(1, 1).isEmpty()).isTrue();
            assertThat(s.deleteRows(1, 1).isEmpty()).isTrue();
            assertThat(events).isEmpty();
        });
        assertThat(events).hasSize(1);
        assertThat(events.get(0).isEmpty()).isFalse();
    }

    @Test
    void fillBreaksARangeWhenOnlyItsEndLeavesTheGrid() {
        s.setCell("C1", "=SUM([.A1:.A1048576])");
        s.setCell("D1", "=SUM([.A1:.A3])");
        s.fill(RangeAddress.of("C1:D1"), RangeAddress.of("C2:D2"));
        assertThat(in(s, "C2")).isEqualTo("=SUM([#REF!])");
        assertThat(in(s, "D2")).isEqualTo("=SUM([.A2:.A4])");
    }

    @Test
    void insertingAtTheLastRowDoesNotCountCellsBeforeThePosition() {
        s.setCell("A1048575", "x");
        s.insertRows(1048576, 3);                 // клітинка вище місця вставки не рухається
        assertThat(in(s, "A1048575")).isEqualTo("x");
        s.setCell("XFC1", "y");
        s.insertColumns(16384, 5);
        assertThat(in(s, "XFC1")).isEqualTo("y");
    }

    @Test
    void thePlannersNeverListAnEditThatChangesNothing() {
        java.util.Map<CellRef, String> inputs = new java.util.LinkedHashMap<>();
        inputs.put(new CellRef("S", CellAddress.of("A1")), "1");
        inputs.put(new CellRef("S", CellAddress.of("B1")), "=[.A1]");
        inputs.put(new CellRef("S", CellAddress.of("C1")), "x");
        assertThat(formulaengine.structure.StructuralEdits.insert(formulaengine.structure.Axis.ROW, "S", 5, 1, inputs)).isEmpty();
        assertThat(formulaengine.structure.StructuralEdits.delete(formulaengine.structure.Axis.COLUMN, "S", 9, 1, inputs)).isEmpty();
        assertThat(formulaengine.structure.StructuralEdits.fill("S", RangeAddress.of("A1:A1"), RangeAddress.of("A1:A1"), inputs)).isEmpty();
        assertThat(formulaengine.structure.StructuralEdits.insert(formulaengine.structure.Axis.ROW, "S", 1, 1, inputs))
                .allSatisfy(edit -> assertThat(edit.isNoop()).isFalse()).isNotEmpty();
    }

    @Test
    void anInputThatDoesNotParseAnymoreIsAnInternalErrorNotASilentChange() {
        java.util.Map<CellRef, String> inputs = new java.util.LinkedHashMap<>();
        inputs.put(new CellRef("S", CellAddress.of("A1")), "=1+");
        assertThatThrownBy(() -> formulaengine.structure.StructuralEdits.insert(formulaengine.structure.Axis.ROW, "S", 1, 1, inputs))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void insertingRowsThatWouldPushAFormulaOverTheLengthLimitIsRefusedAndChangesNothing() {
        String text = "x".repeat(1015);
        String formula = "=\"" + text + "\"&[.A9]"; // 1024 символи: найдовша формула, яку приймає розбір
        s.setCell("C1", formula);
        java.util.List<String> historyBefore = book.history();
        assertThatThrownBy(() -> s.insertRows(1, 1)).isInstanceOf(formulaengine.structure.FormulaTooLongException.class);
        assertThat(in(s, "C1")).isEqualTo(formula);
        assertThat(in(s, "C2")).isEmpty();
        assertThat(book.history()).as("відмова нічого не записала в журнал").isEqualTo(historyBefore);
    }

    @Test
    void insertingRowsKeepsAFormulaAtTheLengthLimitWhenTheRewriteDoesNotGrowIt() {
        String text = "x".repeat(1014);
        s.setCell("C1", "=\"" + text + "\"&[.A8]"); // 1023 символи; A8 -> A9 довжини не змінює
        s.insertRows(1, 1);
        assertThat(in(s, "C2")).isEqualTo("=\"" + text + "\"&[.A9]");
    }

    /** Ліміт 1024 стосується формул (DEV-06): простий текст довільної довжини структурна правка лише переносить. */
    @Test
    void aLongPlainTextCellDoesNotStopAStructuralEdit() {
        String text = "x".repeat(5000);
        s.setCell("B6", text);
        s.insertRows(1, 1);
        assertThat(in(s, "B7")).isEqualTo(text);
        s.deleteRows(1, 1);
        assertThat(in(s, "B6")).isEqualTo(text);
        s.insertColumns(1, 1);
        assertThat(in(s, "C6")).isEqualTo(text);
    }

    @Test
    void fillingALongPlainTextCellCopiesItWithoutRefusal() {
        String text = "y".repeat(5000);
        s.setCell("B5", text);
        s.fill(RangeAddress.of("B5"), RangeAddress.of("B5:B7"));
        assertThat(in(s, "B6")).isEqualTo(text);
        assertThat(in(s, "B7")).isEqualTo(text);
    }

    /** Текст, що лише схожий на довгу формулу, але не починається з «=», — це текст, а формула без «=» не існує. */
    @Test
    void onlyATextThatStartsWithEqualsCountsAsAFormulaForTheLengthLimit() {
        String text = " =" + "z".repeat(2000);
        s.setCell("B6", text);
        s.insertRows(1, 1);
        assertThat(in(s, "B7")).isEqualTo(text);
    }

    @Test
    void insertingRowsAcceptsAFormulaWhoseRewriteReachesTheLengthLimitExactly() {
        String text = "x".repeat(1014);
        s.setCell("C1", "=\"" + text + "\"&[.A9]"); // 1023 символи; A9 -> A10 додає один символ: рівно 1024
        s.insertRows(1, 1);
        assertThat(in(s, "C2")).isEqualTo("=\"" + text + "\"&[.A10]");
    }

    /** Найменший приклад, який знайшла властивість P-11: форма області сум береться з умови й не зсувається вставкою (DEV-31). */
    @Test
    void sumIfWhoseReshapedAreaContainsItsOwnFormulaStopsBeingCircularWhenAColumnIsInsertedBeforeIt() {
        s.setCell("D4", "=SUMIF(IF([.A1]>1;[.A1:.A3];[.B1:.C3]);[.A1];[.C3])");
        assertThat(s.getValue("D4")).isEqualTo(new formulaengine.value.ErrorValue(formulaengine.value.ErrorCode.CIRCULAR));
        s.insertColumns(4, 1);
        assertThat(s.getValue("E4")).isEqualTo(new formulaengine.value.NumberValue(0));
    }

    /**
     * SUMIF із явною областю сум (DEV-31): вона має форму діапазону умови, а вставка всередині діапазону умови змінює
     * його форму, не зсуваючи області сум, тож формула законно читає інші клітинки.
     */
    @Test
    void sumIfWithAnExplicitSumRangeReadsDifferentCellsWhenAColumnIsInsertedInsideTheCriteriaRange() {
        s.setCell("A2", "=[.A1]");
        s.clear(formulaengine.ref.CellAddress.of("A3"));
        s.setCell("B1", "=[.A1]");
        s.setCell("D4", "=SUMIF([.B1:.C3];\"<>1\";[.A1:.A3])");
        // умова B1:C3 відповідає всім клітинкам, крім B1; відповідні клітинки суми з A1:B3: A2 (=1) і B1 (=1), решта порожні
        assertThat(s.getValue("D4")).isEqualTo(new formulaengine.value.NumberValue(2));
        s.insertColumns(2, 2);
        // умова тепер D1:E3, а область сум лишилась A1:B3 і вже не містить колишнього B1 (він став D1): лишається A2
        assertThat(s.getValue("F4")).isEqualTo(new formulaengine.value.NumberValue(1));
    }

    /** Операнд оператора «%» — посилання, яке переписується структурною правкою, як і будь-яке інше. */
    @Test
    void aPercentOperandFollowsAStructuralEdit() {
        s.setCell("B1", "=[.A1]%");
        s.insertRows(1, 1);
        assertThat(in(s, "B2")).isEqualTo("=[.A2]%");
        assertThat(s.getValue("B2")).isEqualTo(new formulaengine.value.NumberValue(0.01));
    }

    @Test
    void insertingAnEnormousNumberOfRowsPushesReferencesOffTheGridInsteadOfOverflowing() {
        Sheet data = book.addSheet("Data");
        data.setCell("A1", "=[$S.A5]");
        data.setCell("A2", "=SUM([$S.A3:.A5])");
        data.setCell("A3", "=SUM([$S.A5:.A6])");
        s.insertRows(4, Integer.MAX_VALUE);
        assertThat(data.getValue("A3")).as("діапазон, цілком виштовханий за сітку").isEqualTo(new ErrorValue(ErrorCode.REF));
        assertThat(in(data, "A1")).isEqualTo("=[#REF!]");
        assertThat(data.getValue("A1")).isEqualTo(new ErrorValue(ErrorCode.REF));
        assertThat(in(data, "A2")).as("діапазон, що починається до вставки, розширюється до краю сітки").isEqualTo("=SUM([$S.A3:.A1048576])");
        assertThat(data.getValue("A2")).isEqualTo(new NumberValue(3));
    }

    // DEV-06: перепис, що доводить формулу рівно до 1024 символів (кодових точок), приймається, навіть якщо в одиницях UTF-16 вона довша
    @Test
    void theRewriteLimitCountsCodePointsNotUtf16Units() {
        String text = "😀".repeat(1014);
        s.setCell("C1", "=\"" + text + "\"&[.A9]"); // 1023 символи (2037 одиниць UTF-16); A9 -> A10 додає один: рівно 1024
        s.insertRows(1, 1);
        assertThat(in(s, "C2")).isEqualTo("=\"" + text + "\"&[.A10]");
        String longer = "😀".repeat(1015);
        s.setCell("D1", "=\"" + longer + "\"&[.A9]"); // 1024 символи; A9 -> A10 дає 1025
        assertThatThrownBy(() -> s.insertRows(1, 1)).isInstanceOf(formulaengine.structure.FormulaTooLongException.class)
                .hasMessageContaining("the edit would rewrite S!D2 to 1025 characters, over the limit of 1024");
    }
}
