package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import formulaengine.graph.CellKey;
import formulaengine.ref.CellAddress;
import formulaengine.ref.RangeAddress;
import formulaengine.value.EmptyValue;
import formulaengine.value.ErrorCode;
import formulaengine.value.ErrorValue;
import formulaengine.value.NumberValue;
import java.util.ArrayList;
import java.util.List;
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
        assertThatThrownBy(() -> s.insertRows(1, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.insertColumns(1, 16384)).isInstanceOf(IllegalArgumentException.class);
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
        List<CellKey> trace = new ArrayList<>();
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
        assertThatThrownBy(() -> s.insertRows(1048576, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.insertRows(1, 1)).isInstanceOf(IllegalArgumentException.class);
        s.setCell("A1048576", "");
        s.insertRows(1048576, 1);                 // нічого не лежить у зоні зсуву
        s.insertColumns(16384, 1);
        assertThatThrownBy(() -> s.insertColumns(1, 16384)).isInstanceOf(IllegalArgumentException.class);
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

    @Test
    void operationResultsDescribeWhatChanged() {
        s.setCell("B1", "=SUM([.A1:.A3])");
        s.setCell("C1", "=SUM([.A1:.B1])");
        CellKey b1 = new CellKey("S", CellAddress.of("B1"));
        SetCellResult.Accepted set = (SetCellResult.Accepted) s.setCell("A1", "10");
        assertThat(set.changes().changes()).extracting(ChangeSet.Change::cell).contains(b1);
        ChangeSet insert = s.insertRows(1, 1);
        ChangeSet delete = s.deleteRows(1, 1);
        ChangeSet insertColumns = s.insertColumns(1, 1);
        ChangeSet deleteColumns = s.deleteColumns(1, 1);
        assertThat(insert).isNotNull();
        assertThat(delete).isNotNull();
        assertThat(insertColumns).isNotNull();
        assertThat(deleteColumns).isNotNull();
        s.setCell("D1", "=SUM([.A1:.A3])");
        s.setCell("A2", "5");
        ChangeSet removal = s.deleteRows(1, 1);
        assertThat(removal.isEmpty()).isFalse();
        ChangeSet columns = s.deleteColumns(1, 1);
        assertThat(columns.isEmpty()).isFalse();
        assertThat(s.insertColumns(1, 1).isEmpty()).isTrue(); // формул зсув не міняє значень
        book.transaction("t", () -> {
            SetCellResult.Accepted inside = (SetCellResult.Accepted) s.setCell("A1", "1");
            assertThat(inside.changes().isEmpty()).isTrue();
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

    @Test
    void fillKeepsReferencesInsideTheGridAndBreaksThoseThatLeaveIt() {
        s.setCell("B1", "=[.A1]");              // ліворуч до колонки A
        s.fill(RangeAddress.of("B1"), RangeAddress.of("A1"));
        assertThat(in(s, "A1")).isEqualTo("=[#REF!]");
        s.setCell("B5", "=[.B5]+[.A6]");
        s.fill(RangeAddress.of("B5"), RangeAddress.of("A5"));
        assertThat(in(s, "A5")).isEqualTo("=[.A5]+[#REF!]");

        s.setCell("B7", "=[.B8]");              // вгору до рядка 1 допустимо
        s.setCell("B2", "=[.B1]");
        s.fill(RangeAddress.of("B2"), RangeAddress.of("B1"));
        assertThat(in(s, "B1")).isEqualTo("=[#REF!]");
        s.setCell("C3", "=[.A2]");
        s.fill(RangeAddress.of("C3"), RangeAddress.of("C2"));
        assertThat(in(s, "C2")).isEqualTo("=[.A1]");
        s.setCell("D3", "=[.B3]");
        s.fill(RangeAddress.of("D3"), RangeAddress.of("C3"));
        assertThat(in(s, "C3")).isEqualTo("=[.A3]");

        s.setCell("XFC1", "=[.XFD1]");          // праворуч: до останньої колонки
        s.fill(RangeAddress.of("XFC1"), RangeAddress.of("XFD1"));
        assertThat(in(s, "XFD1")).isEqualTo("=[#REF!]");
        s.setCell("XFB2", "=[.XFC2]");
        s.fill(RangeAddress.of("XFB2"), RangeAddress.of("XFC2"));
        assertThat(in(s, "XFC2")).isEqualTo("=[.XFD2]");

        s.setCell("E1048574", "=[.E1048575]");  // вниз: до останнього рядка
        s.fill(RangeAddress.of("E1048574"), RangeAddress.of("E1048575"));
        assertThat(in(s, "E1048575")).isEqualTo("=[.E1048576]");
        s.fill(RangeAddress.of("E1048575"), RangeAddress.of("E1048576"));
        assertThat(in(s, "E1048576")).isEqualTo("=[#REF!]");
    }
}
