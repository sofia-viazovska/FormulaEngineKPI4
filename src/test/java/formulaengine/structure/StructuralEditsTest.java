package formulaengine.structure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import formulaengine.journal.Edit;
import formulaengine.ref.CellAddress;
import formulaengine.ref.CellRef;
import formulaengine.ref.RangeAddress;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Модульні тести пакета structure без участі Workbook: вхід — мапа «клітинка → введений текст», вихід — список змін.
 * Кожен тест перевіряє одне правило зсуву посилань.
 */
class StructuralEditsTest {

    private static CellRef s(String address) {
        return new CellRef("S", CellAddress.of(address));
    }

    private static CellRef d(String address) {
        return new CellRef("D", CellAddress.of(address));
    }

    private static Map<CellRef, String> book(Object... cellsAndInputs) {
        Map<CellRef, String> inputs = new LinkedHashMap<>();
        for (int i = 0; i < cellsAndInputs.length; i += 2) {
            inputs.put((CellRef) cellsAndInputs[i], (String) cellsAndInputs[i + 1]);
        }
        return inputs;
    }

    /** Застосовує зміни до копії входу: так видно підсумковий стан, а не порядок записів. */
    private static Map<CellRef, String> apply(Map<CellRef, String> inputs, List<Edit> edits) {
        Map<CellRef, String> result = new LinkedHashMap<>(inputs);
        for (Edit edit : edits) {
            if (edit.after().isEmpty()) {
                result.remove(edit.cell());
            } else {
                result.put(edit.cell(), edit.after());
            }
        }
        return result;
    }

    /** Єдина клітинка книги: сама вона може зсунутись, тож шукаємо її за вмістом, а не за адресою. */
    private static String theOnlyInput(Map<CellRef, String> inputs) {
        assertThat(inputs).hasSize(1);
        return inputs.values().iterator().next();
    }

    private static String formulaAfterInsertRows(String formula, int at, int count) {
        Map<CellRef, String> inputs = book(s("Z1000"), formula);
        return theOnlyInput(apply(inputs, StructuralEdits.insert(Axis.ROW, "S", at, count, inputs)));
    }

    private static String formulaAfterDeleteRows(String formula, int at, int count) {
        Map<CellRef, String> inputs = book(s("Z1000"), formula);
        return theOnlyInput(apply(inputs, StructuralEdits.delete(Axis.ROW, "S", at, count, inputs)));
    }

    // ---- вставка

    @Test
    void referencesInsideEveryKindOfExpressionNodeAreShifted() {
        assertThat(formulaAfterInsertRows("=-[.A5]", 2, 1)).isEqualTo("=-[.A6]");
        assertThat(formulaAfterInsertRows("=[.A5]%", 2, 1)).isEqualTo("=[.A6]%");
        assertThat(formulaAfterInsertRows("=-[.A5]%", 2, 1)).isEqualTo("=-[.A6]%");
        assertThat(formulaAfterInsertRows("=[.A5]*[.A6]", 2, 1)).isEqualTo("=[.A6]*[.A7]");
        assertThat(formulaAfterInsertRows("=-SUM([.A5];[.A6])", 2, 1)).isEqualTo("=-SUM([.A6];[.A7])");
        assertThat(formulaAfterDeleteRows("=-[.A5]", 2, 1)).isEqualTo("=-[.A4]");
        assertThat(formulaAfterDeleteRows("=[.A5]%", 2, 1)).isEqualTo("=[.A4]%");
    }

    @Test
    void insertingRowsMovesReferencesAtAndBelowThePointAndLeavesThoseAbove() {
        assertThat(formulaAfterInsertRows("=[.A1]+[.A2]+[.A3]", 2, 1)).isEqualTo("=[.A1]+[.A3]+[.A4]");
    }

    @Test
    void insertingRowsMovesByTheWholeCount() {
        assertThat(formulaAfterInsertRows("=[.A5]", 2, 3)).isEqualTo("=[.A8]");
    }

    @Test
    void insertingInsideARangeStretchesIt() {
        assertThat(formulaAfterInsertRows("=SUM([.A1:.A3])", 2, 1)).isEqualTo("=SUM([.A1:.A4])");
    }

    @Test
    void insertingAtTheFirstRowOfARangeMovesTheWholeRange() {
        assertThat(formulaAfterInsertRows("=SUM([.A2:.A3])", 2, 1)).isEqualTo("=SUM([.A3:.A4])");
    }

    @Test
    void insertingRightAfterARangeLeavesItAlone() {
        assertThat(formulaAfterInsertRows("=SUM([.A1:.A3])", 4, 1)).isEqualTo("=SUM([.A1:.A3])");
    }

    @Test
    void aReversedRangeKeepsItsOrientationWhenItStretches() {
        assertThat(formulaAfterInsertRows("=SUM([.A3:.A1])", 2, 1)).isEqualTo("=SUM([.A4:.A1])");
    }

    @Test
    void absoluteMarkersSurviveAShift() {
        assertThat(formulaAfterInsertRows("=[.$A$2]+[.A$2]", 2, 1)).isEqualTo("=[.$A$3]+[.A$3]");
    }

    @Test
    void insertingRowsDoesNotTouchAWholeColumnButMovesAWholeRow() {
        assertThat(formulaAfterInsertRows("=SUM([.A:.A])", 2, 1)).isEqualTo("=SUM([.A:.A])");
        assertThat(formulaAfterInsertRows("=SUM([.3:.3])", 2, 1)).isEqualTo("=SUM([.4:.4])");
    }

    @Test
    void insertingColumnsMovesColumnsAndLeavesRowsAlone() {
        Map<CellRef, String> inputs = book(s("A1000"), "=[.B1]+[.B2]");
        List<Edit> edits = StructuralEdits.insert(Axis.COLUMN, "S", 2, 1, inputs);
        assertThat(apply(inputs, edits).get(s("A1000"))).isEqualTo("=[.C1]+[.C2]");
    }

    @Test
    void aDeletionBelowARangeLeavesItsEndsWhereTheyWere() {
        assertThat(formulaAfterDeleteRows("=SUM([.A1:.A3])", 10, 1)).isEqualTo("=SUM([.A1:.A3])");
        assertThat(formulaAfterDeleteRows("=SUM([.A1:.A3])", 4, 2)).isEqualTo("=SUM([.A1:.A3])");
        assertThat(formulaAfterDeleteRows("=SUM([.A12:.A14])", 10, 2)).isEqualTo("=SUM([.A10:.A12])");
        assertThat(formulaAfterDeleteRows("=SUM([.A1:.A14])", 10, 2)).isEqualTo("=SUM([.A1:.A12])");
    }

    @Test
    void absoluteMarksSurviveAShiftAlongEitherAxis() {
        Map<CellRef, String> inputs = book(s("A1000"), "=[.$B$5]+[.$B6]+[.C$7]");
        assertThat(apply(inputs, StructuralEdits.insert(Axis.COLUMN, "S", 2, 1, inputs)).get(s("A1000")))
                .isEqualTo("=[.$C$5]+[.$C6]+[.D$7]");
        assertThat(formulaAfterInsertRows("=[.$B$5]+[.$B6]+[.C$7]", 2, 1)).isEqualTo("=[.$B$6]+[.$B7]+[.C$8]");
    }

    @Test
    void insertingRowsMovesTheCellsThemselvesAndLeavesTheirOldPlaceEmpty() {
        Map<CellRef, String> inputs = book(s("A1"), "a", s("A2"), "b");
        Map<CellRef, String> after = apply(inputs, StructuralEdits.insert(Axis.ROW, "S", 2, 1, inputs));
        assertThat(after).containsOnlyKeys(s("A1"), s("A3")).containsEntry(s("A3"), "b");
    }

    @Test
    void aReferenceIntoAnotherSheetMovesOnlyForTheSheetThatChanged() {
        Map<CellRef, String> inputs = book(d("A1"), "=[$S.A2]+[.A2]", s("A1"), "=[$D.A2]+[.A2]");
        Map<CellRef, String> after = apply(inputs, StructuralEdits.insert(Axis.ROW, "S", 2, 1, inputs));
        assertThat(after.get(d("A1"))).isEqualTo("=[$S.A3]+[.A2]");
        assertThat(after.get(s("A1"))).isEqualTo("=[$D.A2]+[.A3]");
    }

    @Test
    void aFormulaWithNothingToShiftKeepsItsInputTextUnchanged() {
        Map<CellRef, String> inputs = book(s("A1"), "= [.A1]  +  1", s("B1"), "text");
        assertThat(StructuralEdits.insert(Axis.ROW, "S", 5, 1, inputs)).isEmpty();
    }

    @Test
    void insertingPushingACellOffTheGridIsRefused() {
        Map<CellRef, String> inputs = book(new CellRef("S", new CellAddress(1, CellAddress.MAX_ROW)), "x");
        assertThatThrownBy(() -> StructuralEdits.insert(Axis.ROW, "S", 1, 1, inputs)).isInstanceOf(GridFullException.class);
    }

    @Test
    void aFullLastRowOnAnotherSheetDoesNotBlockTheInsertion() {
        Map<CellRef, String> inputs = book(new CellRef("D", new CellAddress(1, CellAddress.MAX_ROW)), "x");
        assertThat(StructuralEdits.insert(Axis.ROW, "S", 1, 1, inputs)).isEmpty();
    }

    @Test
    void insertingRejectsNonsensePositionsAndCounts() {
        Map<CellRef, String> inputs = book();
        assertThatThrownBy(() -> StructuralEdits.insert(Axis.ROW, "S", 0, 1, inputs)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StructuralEdits.insert(Axis.ROW, "S", 1, 0, inputs)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StructuralEdits.insert(Axis.COLUMN, "S", CellAddress.MAX_COLUMN + 1, 1, inputs))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---- видалення

    @Test
    void deletingRowsMovesReferencesBelowTheDeletedBlockUp() {
        assertThat(formulaAfterDeleteRows("=[.A1]+[.A5]", 2, 2)).isEqualTo("=[.A1]+[.A3]");
    }

    @Test
    void aReferenceToADeletedCellBecomesABrokenReference() {
        assertThat(formulaAfterDeleteRows("=[.A2]+1", 2, 1)).isEqualTo("=[#REF!]+1");
        assertThat(formulaAfterDeleteRows("=[.A3]+1", 2, 2)).isEqualTo("=[#REF!]+1");
    }

    @Test
    void aRangeLosesTheDeletedRowsFromItsEnd() {
        assertThat(formulaAfterDeleteRows("=SUM([.A1:.A3])", 3, 1)).isEqualTo("=SUM([.A1:.A2])");
    }

    @Test
    void aRangeWhoseStartWasDeletedStartsAtTheFirstSurvivingRow() {
        assertThat(formulaAfterDeleteRows("=SUM([.A2:.A5])", 1, 3)).isEqualTo("=SUM([.A1:.A2])");
    }

    @Test
    void aRangeShrinksWhenTheDeletedBlockIsInsideIt() {
        assertThat(formulaAfterDeleteRows("=SUM([.A1:.A5])", 2, 2)).isEqualTo("=SUM([.A1:.A3])");
    }

    @Test
    void aRangeThatCoversTheDeletedBlockOnItsEdgesKeepsTheSurvivors() {
        assertThat(formulaAfterDeleteRows("=SUM([.A2:.A4])", 2, 2)).isEqualTo("=SUM([.A2:.A2])");
    }

    @Test
    void aRangeDeletedCompletelyBecomesABrokenReference() {
        assertThat(formulaAfterDeleteRows("=SUM([.A2:.A3])", 2, 2)).isEqualTo("=SUM([#REF!])");
        assertThat(formulaAfterDeleteRows("=SUM([.A3:.A3])", 1, 5)).isEqualTo("=SUM([#REF!])");
    }

    @Test
    void aRangeBelowTheDeletedBlockMovesUpAsAWhole() {
        assertThat(formulaAfterDeleteRows("=SUM([.A5:.A7])", 2, 2)).isEqualTo("=SUM([.A3:.A5])");
    }

    @Test
    void aRangeAboveTheDeletedBlockIsUntouched() {
        assertThat(formulaAfterDeleteRows("=SUM([.A1:.A2])", 3, 2)).isEqualTo("=SUM([.A1:.A2])");
    }

    @Test
    void aReversedRangeKeepsItsOrientationWhenItShrinks() {
        assertThat(formulaAfterDeleteRows("=SUM([.A5:.A1])", 2, 2)).isEqualTo("=SUM([.A3:.A1])");
    }

    @Test
    void deletedCellsDisappearAndLowerCellsMoveUp() {
        Map<CellRef, String> inputs = book(s("A1"), "a", s("A2"), "b", s("A3"), "c");
        Map<CellRef, String> after = apply(inputs, StructuralEdits.delete(Axis.ROW, "S", 2, 1, inputs));
        assertThat(after).containsOnlyKeys(s("A1"), s("A2")).containsEntry(s("A2"), "c");
    }

    @Test
    void deletingRejectsRangesThatLeaveTheGrid() {
        Map<CellRef, String> inputs = book();
        assertThatThrownBy(() -> StructuralEdits.delete(Axis.ROW, "S", CellAddress.MAX_ROW, 2, inputs))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StructuralEdits.delete(Axis.ROW, "S", 0, 1, inputs)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---- автозаповнення

    private static String filled(String sourceInput, String sourceAddress, String targetRange, String targetCell) {
        Map<CellRef, String> inputs = book(s(sourceAddress), sourceInput);
        List<Edit> edits = StructuralEdits.fill("S", RangeAddress.of(sourceAddress + ":" + sourceAddress), RangeAddress.of(targetRange), inputs);
        return apply(inputs, edits).get(s(targetCell));
    }

    @Test
    void fillingDownShiftsRelativeRowsAndKeepsAbsoluteOnes() {
        assertThat(filled("=[.B1]+[.$B$1]+[.B$1]+[.$B1]", "A1", "A1:A3", "A3")).isEqualTo("=[.B3]+[.$B$1]+[.B$1]+[.$B3]");
    }

    @Test
    void fillingRightShiftsRelativeColumnsAndKeepsAbsoluteOnes() {
        assertThat(filled("=[.A2]+[.$A2]+[.A$2]", "A1", "A1:C1", "C1")).isEqualTo("=[.C2]+[.$A2]+[.C$2]");
    }

    @Test
    void fillingShiftsBothEndsOfARange() {
        assertThat(filled("=SUM([.B1:.C2])", "A1", "A1:A2", "A2")).isEqualTo("=SUM([.B2:.C3])");
    }

    @Test
    void fillingToTheLeftOffTheGridBreaksTheReference() {
        assertThat(filled("=[.A1]", "B1", "A1:B1", "A1")).isEqualTo("=[#REF!]");
    }

    @Test
    void fillingALongerTargetRepeatsTheSourceAsATile() {
        Map<CellRef, String> inputs = book(s("A1"), "1", s("A2"), "2");
        List<Edit> edits = StructuralEdits.fill("S", RangeAddress.of("A1:A2"), RangeAddress.of("A1:A5"), inputs);
        Map<CellRef, String> after = apply(inputs, edits);
        assertThat(after).containsEntry(s("A3"), "1").containsEntry(s("A4"), "2").containsEntry(s("A5"), "1");
    }

    @Test
    void fillingFromAnEmptySourceClearsTheTarget() {
        Map<CellRef, String> inputs = book(s("B1"), "old");
        List<Edit> edits = StructuralEdits.fill("S", RangeAddress.of("A1:A1"), RangeAddress.of("B1:B1"), inputs);
        assertThat(apply(inputs, edits)).doesNotContainKey(s("B1"));
    }

    @Test
    void fillingTextCopiesItVerbatim() {
        assertThat(filled("hello", "A1", "A1:A2", "A2")).isEqualTo("hello");
    }

    @Test
    void fillingWithTheSameContentProducesNoEdits() {
        Map<CellRef, String> inputs = book(s("A1"), "1", s("A2"), "1");
        assertThat(StructuralEdits.fill("S", RangeAddress.of("A1:A1"), RangeAddress.of("A2:A2"), inputs)).isEmpty();
    }

    // ---- вісь

    @Test
    void anAxisReadsAndWritesItsOwnCoordinateOnly() {
        CellAddress c3 = CellAddress.of("C3");
        assertThat(Axis.ROW.of(CellAddress.of("B4"))).isEqualTo(4);
        assertThat(Axis.COLUMN.of(CellAddress.of("B4"))).isEqualTo(2);
        assertThat(Axis.ROW.with(c3, 7)).isEqualTo(CellAddress.of("C7"));
        assertThat(Axis.COLUMN.with(c3, 7)).isEqualTo(CellAddress.of("G3"));
        assertThat(Axis.ROW.max()).isEqualTo(CellAddress.MAX_ROW);
        assertThat(Axis.COLUMN.max()).isEqualTo(CellAddress.MAX_COLUMN);
    }

    @Test
    void fillingLeftOrUpFromAWideSourceRepeatsTheSourceTilesFromTheNearestEdge() {
        Map<CellRef, String> inputs = book(s("C1"), "c", s("D1"), "d", s("A3"), "x", s("A4"), "y");
        Map<CellRef, String> left = apply(inputs, StructuralEdits.fill("S", RangeAddress.of("C1:D1"), RangeAddress.of("A1:B1"), inputs));
        assertThat(left.get(s("A1"))).isEqualTo("c");
        assertThat(left.get(s("B1"))).isEqualTo("d");
        Map<CellRef, String> up = apply(inputs, StructuralEdits.fill("S", RangeAddress.of("A3:A4"), RangeAddress.of("A1:A2"), inputs));
        assertThat(up.get(s("A1"))).isEqualTo("x");
        assertThat(up.get(s("A2"))).isEqualTo("y");
    }

    // DEV-73: найбільша ціль автозаповнення — 2^22 клітинок
    @Test
    void fillingAnEmptySourceOverAnEmptyTargetChangesNothingAtTheLimit() {
        RangeAddress atTheLimit = RangeAddress.of("A1:XFD256"); // 16384 * 256 = 2^22 клітинок
        assertThat(StructuralEdits.fill("S", RangeAddress.of("A300:A300"), atTheLimit, Map.of())).isEmpty();
    }

    // DEV-73
    @Test
    void fillingMoreCellsThanTheLimitIsRefusedBeforeAnythingIsBuilt() {
        RangeAddress tooLarge = RangeAddress.of("A1:XFD257");
        assertThatThrownBy(() -> StructuralEdits.fill("S", RangeAddress.of("A300:A300"), tooLarge, Map.of()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("larger than");
        assertThatThrownBy(() -> StructuralEdits.fill("S", RangeAddress.of("A1:A1"), RangeAddress.of("A1:ZZ50000"), Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
