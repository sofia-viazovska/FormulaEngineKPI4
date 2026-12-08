package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import formulaengine.eval.CellReader;
import formulaengine.eval.Evaluator;
import formulaengine.eval.FormulaEvaluator;
import formulaengine.parser.Ast;
import formulaengine.ref.CellAddress;
import formulaengine.ref.CellRef;
import formulaengine.ref.RangeAddress;
import formulaengine.value.EmptyValue;
import formulaengine.value.ErrorCode;
import formulaengine.value.ErrorValue;
import formulaengine.value.LogicalValue;
import formulaengine.value.NumberValue;
import formulaengine.value.TextValue;
import formulaengine.value.Value;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** U/G-тести Workbook: введення, перерахунок, події, цикли, аркуші, відкат. */
class WorkbookTest {

    private Workbook book;
    private Sheet s;

    @BeforeEach
    void setUp() {
        book = new Workbook();
        s = book.addSheet("S");
    }

    @AfterEach
    void valuesMatchRecalculationFromScratch() {
        FromScratch.assertMatches(book);
    }

    private static NumberValue num(double v) {
        return new NumberValue(v);
    }

    private static ErrorValue error(ErrorCode code) {
        return new ErrorValue(code);
    }

    private static CellRef key(String sheet, String a1) {
        return new CellRef(sheet, CellAddress.of(a1));
    }

    // ---- введення

    @ParameterizedTest(name = "\"{0}\" -> {1}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            42        | 42
            -1.5      | -1.5
            +7        | 7
            1E3       | 1000
            `  12  `  | 12
            hello     | "hello"
            12abc     | "12abc"
            TRUE      | "TRUE"
            =1+2      | 3
            ==1+2     | 3
            ="a"&"b"  | "ab"
            =1/0      | #DIV/0!
            =NOSUCH() | #NAME?
            """)
    // DEV-24: Введення користувача
    void inputIsClassifiedAsNumberTextOrFormula(String input, String expected) {
        s.setCell("A1", input);
        assertThat(formulaengine.eval.EvalTestSupport.show(s.getValue("A1"))).isEqualTo(expected);
    }

    @Test
    void aPlainValueIsShownWithItsInputKeptVerbatimAndNoFormulaFlag() {
        s.setCell("A1", "  5 ");
        assertThat(s.getCell("A1")).isEqualTo(new CellView("  5 ", num(5), false));
    }

    @Test
    void aFormulaIsShownWithItsValueAndTheFormulaFlag() {
        s.setCell("A1", "5");
        s.setCell("A3", "=[.A1]*2");
        assertThat(s.getCell("A3")).isEqualTo(new CellView("=[.A1]*2", num(10), true));
    }

    @Test
    void anUntouchedCellIsEmptyWithoutAFormulaFlag() {
        assertThat(s.getCell("Z9")).isEqualTo(new CellView("", EmptyValue.INSTANCE, false));
    }

    @Test
    void aBareA1ReferenceIsNotAFormulaOfThisDialectAndIsRejected() {
        assertThat(s.setCell("A2", "=A1").isAccepted()).isFalse();
    }

    @Test
    void anEmptyInputClearsTheCellAndAFormulaCanBecomeAValue() {
        s.setCell("A1", "5");
        s.setCell("B1", "=[.A1]+1");
        s.setCell("A1", "");
        assertThat(s.getCell("A1")).isEqualTo(new CellView("", EmptyValue.INSTANCE, false));
        assertThat(s.getValue("B1")).isEqualTo(num(1));
        s.setCell("B1", "7");
        s.setCell("A1", "100");
        assertThat(s.getValue("B1")).isEqualTo(num(7));
        assertThat(s.getCell("B1").formula()).isFalse();
    }

    private SetCellResult rejectBrokenFormulaInB1() {
        s.setCell("A1", "5");
        s.setCell("B1", "=[.A1]*2");
        return s.setCell("B1", "=[.A1]*");
    }

    @Test
    void aSyntaxErrorIsReportedAsARejectionWithAMessage() {
        SetCellResult result = rejectBrokenFormulaInB1();
        assertThat(result).isInstanceOf(SetCellResult.Rejected.class);
        assertThat(result.isAccepted()).isFalse();
        assertThat(Results.rejected(result).error().message()).isNotBlank();
    }

    @Test
    void aRejectedInputLeavesTheCellAsItWas() {
        rejectBrokenFormulaInB1();
        assertThat(s.getCell("B1")).isEqualTo(new CellView("=[.A1]*2", num(10), true));
    }

    @Test
    void aRejectedInputKeepsTheOldDependenciesWorking() {
        rejectBrokenFormulaInB1();
        s.setCell("A1", "6");
        assertThat(s.getValue("B1")).isEqualTo(num(12));
    }

    @Test
    void aRejectedInputIsNotReportedToListeners() {
        List<ChangeSet> events = new ArrayList<>();
        s.setCell("A1", "5");
        s.setCell("B1", "=[.A1]*2");
        book.subscribe(events::add);
        s.setCell("B1", "=[.A1]*");
        assertThat(events).isEmpty();
    }

    @Test
    void aRejectedInputIntoAnEmptyCellLeavesItEmpty() {
        assertThat(s.setCell("C1", "=)").isAccepted()).isFalse();
        assertThat(s.getCell("C1").input()).isEmpty();
    }

    @Test
    void programmingErrorsThrow() {
        assertThatThrownBy(() -> s.setCell("A1", null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> book.sheet("Nope")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.setCell("A0", "1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> s.setCell((CellAddress) null, "1")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> book.addSheet("S")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> book.addSheet("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> book.addSheet(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> book.subscribe(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Workbook(null)).isInstanceOf(NullPointerException.class);
    }

    // ---- перерахунок

    @Test
    void changingAValueRecalculatesDependentsTransitively() {
        s.setCell("A1", "1");
        s.setCell("B1", "=[.A1]+1");
        s.setCell("C1", "=[.B1]*10");
        s.setCell("D1", "=SUM([.A1:.C1])");
        assertThat(s.getValue("D1")).isEqualTo(num(1 + 2 + 20));
        s.setCell("A1", "5");
        assertThat(s.getValue("B1")).isEqualTo(num(6));
        assertThat(s.getValue("C1")).isEqualTo(num(60));
        assertThat(s.getValue("D1")).isEqualTo(num(5 + 6 + 60));
    }

    @Test
    void aFormulaMayBeEnteredBeforeItsPrecedents() {
        s.setCell("B1", "=[.A1]+1");
        assertThat(s.getValue("B1")).isEqualTo(num(1));
        s.setCell("A1", "9");
        assertThat(s.getValue("B1")).isEqualTo(num(10));
    }

    @Test
    void wholeColumnAndRowSumsFollowTheData() {
        s.setCell("E1", "=SUM([.A:.A])");
        s.setCell("E4", "=COUNT([.2:.2])");
        s.setCell("A1", "1");
        s.setCell("A3", "2");
        s.setCell("B2", "x");
        s.setCell("C2", "7");
        assertThat(s.getValue("E1")).isEqualTo(num(3));
        assertThat(s.getValue("E4")).isEqualTo(num(1));
        s.setCell("A1000000", "10");
        assertThat(s.getValue("E1")).isEqualTo(num(13));
        assertThat(s.clear(CellAddress.of("A1000000")).isAccepted()).isTrue();
        assertThat(s.getValue("E1")).isEqualTo(num(3));
    }

    @Test
    void sumIfFollowsASumRangeThatIsShorterThanTheCriteriaRange() {
        s.setCell("A1", "1");
        s.setCell("A2", "2");
        s.setCell("A3", "3");
        s.setCell("C1", "10");
        s.setCell("C2", "20");
        s.setCell("C3", "30");
        s.setCell("E1", "=SUMIF([.A1:.A3];\">1\";[.C1:.C1])");
        assertThat(s.getValue("E1")).isEqualTo(num(50));
        s.setCell("C3", "300");
        assertThat(s.getValue("E1")).as("C3 лежить за написаним діапазоном сум, але реально читається").isEqualTo(num(320));
    }

    @Test
    void sheetNamesAreCaseSensitiveSoAnotherSpellingIsABrokenReference() {
        book.addSheet("Data").setCell("A1", "5");
        s.setCell("B1", "=[$data.A1]");
        assertThat(s.getValue("B1")).isEqualTo(error(ErrorCode.REF));
    }

    @Test
    void twoSheetNamesThatDifferOnlyInCaseAreDifferentSheets() {
        book.addSheet("Data");
        assertThat(book.hasSheet("data")).isFalse();
        book.addSheet("data");
        assertThat(book.sheetNames()).containsExactly("S", "Data", "data");
    }

    @Test
    void anotherSheetIsPartOfTheGraph() {
        Sheet data = book.addSheet("Data");
        s.setCell("A1", "=[$Data.A1]*2");
        data.setCell("A1", "21");
        assertThat(s.getValue("A1")).isEqualTo(num(42));
        data.setCell("A1", "1");
        assertThat(s.getValue("A1")).isEqualTo(num(2));
        s.setCell("B1", "=SUM([$Data.A1:.A3])");
        data.setCell("A3", "5");
        assertThat(s.getValue("B1")).isEqualTo(num(6));
    }

    @Test
    void sumproductReadsItsRangesFromTheSheetTheyNameNotFromTheCurrentOne() {
        Sheet data = book.addSheet("Data");
        data.setCell("A1", "2");
        data.setCell("A2", "3");
        data.setCell("B1", "10");
        data.setCell("B2", "100");
        s.setCell("A1", "7");
        s.setCell("A2", "7");
        s.setCell("B1", "7");
        s.setCell("B2", "7");
        s.setCell("C1", "=SUMPRODUCT([$Data.A1:.A2];[$Data.B1:.B2])");
        assertThat(s.getValue("C1")).isEqualTo(num(320));
    }

    // DEV-25: Відсутній аркуш
    @Test
    void referencingAMissingSheetGivesRefUntilTheSheetAppears() {
        s.setCell("A1", "=[$Later.B2]+1");
        s.setCell("A2", "=[.A1]");
        assertThat(s.getValue("A1")).isEqualTo(error(ErrorCode.REF));
        List<ChangeSet> events = new ArrayList<>();
        book.subscribe(events::add);
        Sheet later = book.addSheet("Later");
        assertThat(s.getValue("A1")).isEqualTo(num(1));
        assertThat(events).hasSize(1);
        assertThat(events.get(0).changes()).extracting(ChangeSet.Change::cell).containsExactly(key("S", "A1"), key("S", "A2"));
        later.setCell("B2", "4");
        assertThat(s.getValue("A1")).isEqualTo(num(5));
        assertThat(book.sheetNames()).containsExactly("S", "Later");
        assertThat(book.hasSheet("Later")).isTrue();
        assertThat(book.hasSheet("Other")).isFalse();
        assertThat(book.sheet("Later").name()).isEqualTo("Later");
    }

    @Test
    void addingASheetNobodyReferencesRaisesNoEvent() {
        List<ChangeSet> events = new ArrayList<>();
        book.subscribe(events::add);
        book.addSheet("Quiet");
        assertThat(events).isEmpty();
    }

    @Test
    void errorsPropagateThroughTheGraphAndRecover() {
        s.setCell("A1", "0");
        s.setCell("B1", "=1/[.A1]");
        s.setCell("C1", "=[.B1]+1");
        s.setCell("D1", "=ISERROR([.C1])");
        assertThat(s.getValue("C1")).isEqualTo(error(ErrorCode.DIV0));
        assertThat(s.getValue("D1")).isEqualTo(LogicalValue.TRUE);
        s.setCell("A1", "4");
        assertThat(s.getValue("C1")).isEqualTo(num(1.25));
        assertThat(s.getValue("D1")).isEqualTo(LogicalValue.FALSE);
    }

    // ---- події й трасування

    @Test
    void listenersGetOneEventWithOnlyTheCellsThatReallyChanged() {
        s.setCell("A1", "1");
        s.setCell("B1", "=[.A1]+1");
        s.setCell("C1", "=IF([.A1]>0;1;2)");
        List<ChangeSet> events = new ArrayList<>();
        book.subscribe(events::add);
        s.setCell("A1", "2");
        assertThat(events).hasSize(1);
        assertThat(events.get(0).changes()).containsExactly(
                new ChangeSet.Change(key("S", "A1"), num(1), num(2)),
                new ChangeSet.Change(key("S", "B1"), num(2), num(3)));
        assertThat(events.get(0).isEmpty()).isFalse();
    }

    @Test
    void aMutationThatChangesNoValueRaisesNoEvent() {
        s.setCell("A1", "1");
        s.setCell("B1", "=[.A1]*0");
        List<ChangeSet> events = new ArrayList<>();
        book.subscribe(events::add);
        s.setCell("A1", "1");
        s.setCell("A1", "  1 ");
        s.setCell("Q9", "");
        assertThat(events).isEmpty();
    }

    @Test
    void aFormulaReplacedWithTheSameValueIsNotAChange() {
        s.setCell("A1", "=1+1");
        List<ChangeSet> events = new ArrayList<>();
        book.subscribe(events::add);
        s.setCell("A1", "=2");
        s.setCell("A1", "2");
        assertThat(events).isEmpty();
        s.setCell("A1", "=3");
        assertThat(events.get(0).changes()).containsExactly(new ChangeSet.Change(key("S", "A1"), num(2), num(3)));
    }

    @Test
    void aNewCellReportsTheChangeFromEmpty() {
        List<ChangeSet> events = new ArrayList<>();
        book.subscribe(events::add);
        s.setCell("A1", "text");
        s.clear(CellAddress.of("A1"));
        assertThat(events.get(0).changes()).containsExactly(new ChangeSet.Change(key("S", "A1"), EmptyValue.INSTANCE, new TextValue("text")));
        assertThat(events.get(1).changes()).containsExactly(new ChangeSet.Change(key("S", "A1"), new TextValue("text"), EmptyValue.INSTANCE));
    }

    @Test
    void unsubscribeStopsEvents() {
        List<ChangeSet> events = new ArrayList<>();
        Runnable stop = book.subscribe(events::add);
        s.setCell("A1", "1");
        stop.run();
        s.setCell("A1", "2");
        assertThat(events).hasSize(1);
    }

    @Test
    void onlyAffectedCellsAreRecalculatedEachExactlyOnceInDependencyOrder() {
        s.setCell("A1", "1");
        s.setCell("B1", "=[.A1]+1");
        s.setCell("C1", "=[.B1]+[.A1]");
        s.setCell("D1", "=[.C1]+[.B1]");
        s.setCell("X1", "=[.Y1]");
        List<CellRef> trace = new ArrayList<>();
        book.setTrace((cell, circular) -> trace.add(cell));
        s.setCell("A1", "5");
        assertThat(trace).containsExactly(key("S", "B1"), key("S", "C1"), key("S", "D1"));
        trace.clear();
        s.setCell("C1", "=[.A1]");
        assertThat(trace).containsExactly(key("S", "C1"), key("S", "D1"));
        trace.clear();
        s.setCell("Y1", "1");
        assertThat(trace).containsExactly(key("S", "X1"));
        trace.clear();
        s.setCell("Z9", "1");
        assertThat(trace).isEmpty();
    }

    // ---- цикли

    // DEV-01: Цикли залежностей
    @Test
    void aSelfReferenceAndAMutualReferenceGiveCircularErrorsEverywhereInTheCycle() {
        s.setCell("A1", "=[.A1]");
        assertThat(s.getValue("A1")).isEqualTo(error(ErrorCode.CIRCULAR));
        s.setCell("B1", "=[.C1]");
        s.setCell("C1", "=[.B1]+1");
        assertThat(s.getValue("B1")).isEqualTo(error(ErrorCode.CIRCULAR));
        assertThat(s.getValue("C1")).isEqualTo(error(ErrorCode.CIRCULAR));
    }

    @Test
    void aCycleCreatedByADistantEditMarksAllMembersAndDependentsAndBreakingItRestoresEverything() {
        s.setCell("A1", "1");
        s.setCell("A2", "=[.A1]+1");
        s.setCell("A3", "=[.A2]+1");
        s.setCell("A4", "=[.A3]+1");
        s.setCell("B1", "=[.A4]*2");     // залежить від ланцюга, але не входить у цикл
        s.setCell("A1", "=[.A4]");       // замикає ланцюг
        for (String a : List.of("A1", "A2", "A3", "A4")) {
            assertThat(s.getValue(a)).as(a).isEqualTo(error(ErrorCode.CIRCULAR));
        }
        assertThat(s.getValue("B1")).as("залежить від циклу, тому теж помилка").isEqualTo(error(ErrorCode.CIRCULAR));
        s.setCell("A1", "10");
        assertThat(s.getValue("A2")).isEqualTo(num(11));
        assertThat(s.getValue("A4")).isEqualTo(num(13));
        assertThat(s.getValue("B1")).isEqualTo(num(26));
    }

    @Test
    void aCellThatOnlyReadsACycleThroughACatchingFunctionSeesTheCircularError() {
        s.setCell("A1", "=[.A1]");
        s.setCell("B1", "=ISERROR([.A1])");
        s.setCell("C1", "=IF(ISERROR([.A1]);\"cycle\";\"ok\")");
        assertThat(s.getValue("B1")).isEqualTo(LogicalValue.TRUE);
        assertThat(s.getValue("C1")).isEqualTo(new TextValue("cycle"));
    }

    @Test
    void aRangeThatContainsItsOwnCellIsACycleEvenWhenAnUntakenBranchIsTheOnlyReference() {
        s.setCell("A1", "1");
        s.setCell("A3", "=SUM([.A1:.A3])");
        assertThat(s.getValue("A3")).isEqualTo(error(ErrorCode.CIRCULAR));
        s.setCell("B1", "=IF(TRUE();1;[.B1])");
        assertThat(s.getValue("B1")).as("залежності статичні: цикл не залежить від значень").isEqualTo(error(ErrorCode.CIRCULAR));
        s.setCell("B1", "=IF(TRUE();1;2)");
        assertThat(s.getValue("B1")).isEqualTo(num(1));
    }

    @Test
    void circularCellsAreReportedInTheTraceAndTheChangeSet() {
        List<Boolean> flags = new ArrayList<>();
        book.setTrace((cell, circular) -> flags.add(circular));
        List<ChangeSet> events = new ArrayList<>();
        book.subscribe(events::add);
        s.setCell("A1", "=[.A1]");
        assertThat(flags).containsExactly(true);
        assertThat(events.get(0).changes()).containsExactly(
                new ChangeSet.Change(key("S", "A1"), EmptyValue.INSTANCE, error(ErrorCode.CIRCULAR)));
    }

    // ---- примусовий перерахунок

    // DEV-21: Маркер ==
    @Test
    void forcedFormulasAreRecalculatedOnEveryMutation() {
        s.setCell("A1", "==1+1");
        List<CellRef> trace = new ArrayList<>();
        book.setTrace((cell, circular) -> trace.add(cell));
        s.setCell("Z9", "1");
        assertThat(trace).containsExactly(key("S", "A1"));
        trace.clear();
        s.setCell("A1", "=1+1");
        trace.clear();
        s.setCell("Z9", "2");
        assertThat(trace).as("звичайна формула більше не перераховується").isEmpty();
    }

    // ---- відкат при внутрішньому збої

    /** Обчислювач, що кидає виняток на формулі з певним ім'ям функції. */
    private static final class Faulty implements Evaluator {
        private final FormulaEvaluator real = new FormulaEvaluator();
        boolean failing;

        @Override
        public Value evaluate(Ast ast, CellAddress origin, CellReader cells) {
            if (failing && ast instanceof Ast.Call call && call.name().equals("ABS")) {
                throw new IllegalStateException("boom");
            }
            return real.evaluate(ast, origin, cells);
        }
    }

    @Test
    void anInternalFailureRollsBackTheCellItsDependenciesAndTheValuesRecalculatedSoFar() {
        Faulty evaluator = new Faulty();
        Workbook b = new Workbook(evaluator);
        Sheet sheet = b.addSheet("S");
        sheet.setCell("A1", "1");
        sheet.setCell("B1", "=[.A1]+1");
        sheet.setCell("C1", "=ABS([.B1])");
        sheet.setCell("D1", "=[.C1]+1");
        evaluator.failing = true;
        assertThatThrownBy(() -> sheet.setCell("A1", "5")).isInstanceOf(IllegalStateException.class);
        assertThat(sheet.getCell("A1")).isEqualTo(new CellView("1", num(1), false));
        assertThat(sheet.getValue("B1")).isEqualTo(num(2));
        assertThat(sheet.getValue("C1")).isEqualTo(num(2));
        assertThat(sheet.getValue("D1")).isEqualTo(num(3));
        evaluator.failing = false;
        sheet.setCell("A1", "5");
        assertThat(sheet.getValue("D1")).isEqualTo(num(7));
    }

    @Test
    void aFailedNewFormulaLeavesNoTraceInTheGraphOrTheCells() {
        Faulty evaluator = new Faulty();
        Workbook b = new Workbook(evaluator);
        Sheet sheet = b.addSheet("S");
        sheet.setCell("A1", "1");
        evaluator.failing = true;
        assertThatThrownBy(() -> sheet.setCell("B1", "=ABS([.A1])")).isInstanceOf(IllegalStateException.class);
        assertThat(sheet.getCell("B1")).isEqualTo(new CellView("", EmptyValue.INSTANCE, false));
        evaluator.failing = false;
        List<CellRef> trace = new ArrayList<>();
        b.setTrace((cell, circular) -> trace.add(cell));
        sheet.setCell("A1", "2");
        assertThat(trace).as("ніхто не залежить від A1: граф теж відкотився").isEmpty();
    }

    @Test
    void aFailedReplacementOfAFormulaRestoresTheOldFormulaAndItsDependencies() {
        Faulty evaluator = new Faulty();
        Workbook b = new Workbook(evaluator);
        Sheet sheet = b.addSheet("S");
        sheet.setCell("A1", "1");
        sheet.setCell("B1", "==[.A1]+1");
        evaluator.failing = true;
        assertThatThrownBy(() -> sheet.setCell("B1", "=ABS([.Z1])")).isInstanceOf(IllegalStateException.class);
        evaluator.failing = false;
        assertThat(sheet.getCell("B1")).isEqualTo(new CellView("==[.A1]+1", num(2), true));
        sheet.setCell("A1", "10");
        assertThat(sheet.getValue("B1")).isEqualTo(num(11));
        List<CellRef> trace = new ArrayList<>();
        b.setTrace((cell, circular) -> trace.add(cell));
        sheet.setCell("Z1", "5");
        assertThat(trace).as("залишився лише маркер ==, залежності від Z1 немає").containsExactly(key("S", "B1"));
    }

    @Test
    void aFailedClearRestoresTheCellAndKeepsTheUsedArea() {
        Faulty evaluator = new Faulty();
        Workbook b = new Workbook(evaluator);
        Sheet sheet = b.addSheet("S");
        sheet.setCell("A1", "1");
        sheet.setCell("C1", "=ABS([.A1])");
        sheet.setCell("A9", "7");
        sheet.setCell("D1", "=SUM([.A:.A])");
        evaluator.failing = true;
        assertThatThrownBy(() -> sheet.clear(CellAddress.of("A1"))).isInstanceOf(IllegalStateException.class);
        evaluator.failing = false;
        assertThat(sheet.getValue("A1")).isEqualTo(num(1));
        assertThat(sheet.getValue("D1")).isEqualTo(num(8));
    }

    /** Обчислювач, що запам'ятовує читач даних: так видно використану область, яку бачать функції. */
    private static final class Spy implements Evaluator {
        private final FormulaEvaluator real = new FormulaEvaluator();
        CellReader reader;
        boolean failing;

        @Override
        public Value evaluate(Ast ast, CellAddress origin, CellReader cells) {
            reader = cells;
            if (failing && ast instanceof Ast.Call) {
                throw new IllegalStateException("boom");
            }
            return real.evaluate(ast, origin, cells);
        }
    }

    @Test
    void theUsedAreaFollowsEditsClearsAndPerSheetData() {
        Spy spy = new Spy();
        Workbook b = new Workbook(spy);
        Sheet sheet = b.addSheet("S");
        Sheet other = b.addSheet("Data");
        sheet.setCell("B2", "=1");
        assertThat(spy.reader.extent(null)).isEqualTo(CellAddress.of("B2"));
        sheet.setCell("D7", "x");
        other.setCell("F3", "y");
        sheet.setCell("A1", "=ABS(1)");
        assertThat(spy.reader.extent(null)).isEqualTo(CellAddress.of("D7"));
        assertThat(spy.reader.extent("Data")).isEqualTo(CellAddress.of("F3"));
        sheet.setCell("D7", "z");
        assertThat(spy.reader.extent(null)).as("перезапис не дублює клітинку").isEqualTo(CellAddress.of("D7"));
        sheet.clear(CellAddress.of("D7"));
        sheet.setCell("A1", "=ABS(2)");
        assertThat(spy.reader.extent(null)).isEqualTo(CellAddress.of("B2"));
        sheet.clear(CellAddress.of("D7")); // повторне очищення порожньої клітинки
        sheet.setCell("A1", "=ABS(3)");
        assertThat(spy.reader.extent(null)).isEqualTo(CellAddress.of("B2"));
        assertThat(spy.reader.hasSheet("Data")).isTrue();
        assertThat(spy.reader.hasSheet("Nope")).isFalse();
        assertThat(spy.reader.hasSheet(null)).isTrue();
    }

    @Test
    void aFailureRestoresTheUsedAreaToo() {
        Spy spy = new Spy();
        Workbook b = new Workbook(spy);
        Sheet sheet = b.addSheet("S");
        sheet.setCell("B2", "1");
        sheet.setCell("D7", "x");
        sheet.setCell("A5", "=ABS([.D7])");
        spy.failing = true;
        assertThatThrownBy(() -> sheet.setCell("F9", "=ABS(1)")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> sheet.clear(CellAddress.of("D7"))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> sheet.setCell("B2", "=ABS(1)")).isInstanceOf(IllegalStateException.class);
        spy.failing = false;
        sheet.setCell("A1", "=ABS(1)");
        assertThat(spy.reader.extent(null)).isEqualTo(CellAddress.of("D7"));
        assertThat(sheet.getValue("B2")).isEqualTo(num(1));
    }

    @Test
    void sumIfNotEqualCriterionMatchesEmptyCellsOutsideTheUsedArea() {
        s.setCell("B1", "10");
        s.setCell("B2", "20");
        s.setCell("B3", "30");
        s.setCell("D1", "=SUMIF([.Z1:.Z3];\"<>1\";[.B1:.B3])");
        assertThat(s.getValue("D1")).isEqualTo(num(60));
    }

    @Test
    void writingAnUnrelatedCellDoesNotChangeASumIfThatDoesNotReadIt() {
        s.setCell("B1", "10");
        s.setCell("B2", "20");
        s.setCell("B3", "30");
        s.setCell("D1", "=SUMIF([.Z1:.Z3];\"<>1\";[.B1:.B3])");
        s.setCell("Z100", "x");
        assertThat(s.getValue("D1")).isEqualTo(num(60));
    }

    @Test
    void sumIfFollowsTheReshapedSumAreaWhenTheCriteriaRangeComesFromAnExpression() {
        for (int row = 1; row <= 3; row++) {
            s.setCell("A" + row, "1");
            s.setCell("C" + row, String.valueOf(row * 10));
        }
        s.setCell("E1", "=SUMIF(IF(TRUE();[.A1:.A3];[.A1:.A3]);1;[.C1])");
        assertThat(s.getValue("E1")).isEqualTo(num(60));
        s.setCell("C3", "300");
        assertThat(s.getValue("E1")).isEqualTo(num(330));
    }

    @Test
    void sumIfSumsOnlyNumbersAmongEmptyMatchesAndStillReportsAnOverflowingSumArea() {
        s.setCell("B1", "5");
        s.setCell("D1", "=SUMIF([.Z1:.Z3];\"<>1\";[.XFD1048575])");
        assertThat(s.getValue("D1")).isEqualTo(new ErrorValue(ErrorCode.REF));
        s.setCell("D2", "=SUMIF([.Y1:.Z2];\"<>1\";[.B1])");
        assertThat(s.getValue("D2")).isEqualTo(num(5));
    }

    @Test
    void usedAreaShrinksBackAfterAnOverwrittenCellIsCleared() {
        List<Integer> seenRows = new ArrayList<>();
        Workbook probe = new Workbook((ast, origin, cells) -> {
            seenRows.add(cells.extent(null).row());
            return new NumberValue(0);
        });
        Sheet sheet = probe.addSheet("S");
        sheet.setCell("A5", "1");
        sheet.setCell("A5", "2");
        sheet.setCell("A5", "");
        sheet.setCell("B1", "=1");
        assertThat(seenRows).containsExactly(1);
    }

    @Test
    void theCellReaderRefusesARangeJustOverTheReadLimitAndServesOneExactlyAtIt() {
        List<Object> outcomes = new ArrayList<>();
        Workbook probe = new Workbook((ast, origin, cells) -> {
            for (String last : List.of("D1048576", "E838861")) {
                try {
                    outcomes.add(cells.read(null, new RangeAddress(CellAddress.of("A1"), CellAddress.of(last))).size());
                } catch (formulaengine.eval.RangeTooLargeException e) {
                    outcomes.add(e.getMessage());
                }
            }
            return new NumberValue(0);
        });
        probe.addSheet("S").setCell("A1", "=1");
        assertThat(outcomes).containsExactly(4_194_304, "range of 4194305 cells is larger than 4194304");
    }

    @Test
    void theEvaluatorIsHandedTheAddressOfTheCellBeingCalculated() {
        List<String> origins = new ArrayList<>();
        Workbook probe = new Workbook((ast, origin, cells) -> {
            origins.add(origin.toString());
            return new NumberValue(0);
        });
        Sheet sheet = probe.addSheet("S");
        sheet.setCell("C7", "=1");
        sheet.setCell("E2", "=1");
        assertThat(origins).containsExactly("C7", "E2");
    }

    @Test
    void clearingACellThatIsAlreadyEmptyDoesNothingAndDoesNotFail() {
        assertThat(s.setCell("Z9", "").isAccepted()).isTrue();
        assertThat(s.cells()).isEmpty();
        assertThat(book.canUndo()).isFalse();
    }

    @Test
    void aFormulaWhoseTextWouldOutgrowAnyStringIsAnErrorValueNotAnOutOfMemoryError() {
        // 32767 символів «a» → кожен стає сотнею → кожен з них стає тисячею: 3,3 мільярда символів, більше, ніж вміщує рядок Java
        String formula = "=LEN(SUBSTITUTE(SUBSTITUTE(REPT(\"a\";32767);\"a\";REPT(\"a\";100));\"a\";REPT(\"a\";1000)))";
        // catchThrowable тримає OutOfMemoryError усередині тесту: JUnit зупиняє весь прогін, якщо він вилітає назовні
        assertThat(catchThrowable(() -> s.setCell("A1", formula))).isNull();
        assertThat(s.getValue("A1")).isEqualTo(ErrorValue.VALUE);
    }

    @Test
    void sumIfWhoseCriteriaRangeIsAnExpressionReadsOnlyItsOwnSumArea() {
        s.setCell("B1", "1");
        s.setCell("A1", "5");
        // the sum area is A1:A2 (the shape of B1:B2 placed at A1); A3, the formula itself, is outside it
        s.setCell("A3", "=SUMIF(IF(TRUE();[.B1:.B2];[.B1:.B2]);1;[.A1])");
        assertThat(s.getValue("A3")).isEqualTo(new NumberValue(5));
    }

    // DEV-14: діапазон усієї сітки не вичерпує пам'ять, а дає #VALUE! у виклику функції; ISERROR його перехоплює
    @Test
    void aRangeOverTheWholeGridIsAValueErrorInsteadOfRunningOutOfMemory() {
        Workbook book = new Workbook();
        Sheet data = book.addSheet("Data");
        data.setCell("XFD1048576", "1");
        Sheet s = book.addSheet("S");
        s.setCell("A1", "=SUM([$Data.A1:.XFD1048576])");
        s.setCell("A2", "=ISERROR(SUM([$Data.A1:.XFD1048576]))");
        s.setCell("A3", "=COUNTA([$Data.A1:.XFD1048576])+1");
        s.setCell("A4", "=SUM([$Data.A1:.C1000])+1");
        assertThat(s.getValue("A1")).isEqualTo(new formulaengine.value.ErrorValue(formulaengine.value.ErrorCode.VALUE));
        assertThat(s.getValue("A2")).isEqualTo(formulaengine.value.LogicalValue.TRUE);
        assertThat(s.getValue("A3")).isEqualTo(new formulaengine.value.ErrorValue(formulaengine.value.ErrorCode.VALUE));
        assertThat(s.getValue("A4")).isEqualTo(new formulaengine.value.NumberValue(1)); // обмеження не зачіпає звичайних діапазонів
        FromScratch.assertMatches(book);
    }

    // DEV-14: межа читання діапазону — 2^22 клітинок: діапазон рівно такого розміру читається, більший дає #VALUE!
    @Test
    void aRangeOfExactlyTheReadLimitIsReadAndOneOfMoreCellsIsAValueError() {
        Workbook exact = new Workbook();
        Sheet data = exact.addSheet("Data");
        data.setCell("D1048576", "1"); // використана область A1:D1048576 = 4 × 2^20 = 2^22 клітинок
        Sheet s1 = exact.addSheet("S");
        s1.setCell("A1", "=SUM([$Data.A1:.XFD1048576])");
        assertThat(s1.getValue("A1")).isEqualTo(new formulaengine.value.NumberValue(1));

        Workbook over = new Workbook();
        Sheet wide = over.addSheet("Data");
        wide.setCell("E1048576", "1"); // A1:E1048576 = 5 × 2^20 клітинок, понад межу
        Sheet s2 = over.addSheet("S");
        s2.setCell("A1", "=SUM([$Data.A1:.XFD1048576])");
        assertThat(s2.getValue("A1")).isEqualTo(new formulaengine.value.ErrorValue(formulaengine.value.ErrorCode.VALUE));
    }

    // DEV-14: використана область рахується за непорожніми клітинками: перезапис клітинки не лічиться двічі
    @Test
    void overwritingAConstantOrAFormulaDoesNotKeepTheCellInTheUsedAreaAfterItIsCleared() {
        Workbook book = new Workbook();
        Sheet data = book.addSheet("Data");
        data.setCell("A1", "1");
        data.setCell("E1048576", "1");
        data.setCell("E1048576", "2"); // стала замість сталої
        data.setCell("E1048575", "=1");
        data.setCell("E1048575", "=2"); // формула замість формули
        Sheet s = book.addSheet("S");
        s.setCell("A1", "=SUM([$Data.A1:.XFD1048576])");
        assertThat(s.getValue("A1")).as("використана область A1:E1048576 завелика для читання")
                .isEqualTo(new formulaengine.value.ErrorValue(formulaengine.value.ErrorCode.VALUE));
        data.setCell("E1048576", "");
        data.setCell("E1048575", "");
        assertThat(s.getValue("A1")).as("після очищення область знову A1:A1").isEqualTo(new formulaengine.value.NumberValue(1));
        FromScratch.assertMatches(book);
    }

    @Test
    void formulasOverDifferentRangesAreRecalculatedInAFixedOrderThatDoesNotDependOnAddressHashes() {
        Workbook book = new Workbook();
        Sheet s = book.addSheet("S");
        s.setCell("A1", "1");
        java.util.List<String> entered = new java.util.ArrayList<>();
        for (int k = 20; k >= 2; k--) { // діапазони різні, тож кожен має власний запис в індексі
            String cell = "C" + k;
            s.setCell(cell, "=SUM([.A1:.A" + k + "])");
            entered.add(cell);
        }
        java.util.List<String> recalculated = new java.util.ArrayList<>();
        book.setTrace((cell, circular) -> recalculated.add(cell.address().toString()));
        s.setCell("A1", "2");
        java.util.Collections.reverse(entered); // порядок плану — обернений до порядку введення: DFS Тар'яна віддає кінець першим
        assertThat(recalculated).as("порядок перерахунку визначається порядком введення, а не хешами адрес").isEqualTo(entered);
    }

    // DEV-59: введений текст не обмежений довжиною, а текст, побудований обчисленням, обмежений
    @Test
    void aTypedTextLongerThanTheLimitIsKeptButNothingDerivedFromItIsBuilt() {
        Sheet sheet = book.addSheet("Long");
        sheet.setCell("A1", "a".repeat(40_000));
        sheet.setCell("B1", "=LEN([.A1])");
        sheet.setCell("B2", "=[.A1]&\"\"");
        sheet.setCell("B3", "=UPPER([.A1])");
        assertThat(sheet.getValue("B1")).isEqualTo(new NumberValue(40_000));
        assertThat(sheet.getValue("B2")).isEqualTo(new ErrorValue(ErrorCode.VALUE));
        assertThat(sheet.getValue("B3")).isEqualTo(new ErrorValue(ErrorCode.VALUE));
    }

    // DEV-32: SUMIF і використана область
    @Test
    void sumifWithAnEmptyCriterionOverARangeThatLeavesTheGridInTheSumsIsARefError() {
        for (String setup : new String[] {null, "=1/0"}) {
            Workbook book = new Workbook();
            Sheet c = book.addSheet("C");
            if (setup != null) {
                c.setCell("A1", setup);
            }
            c.setCell("D5", "=SUMIF([.A1:.B1];\"\";[.XFD1])");
            c.setCell("D6", "=SUMIF([.A1:.A2];\"\";[.A1048576])");
            c.setCell("D7", "=SUMIF([.A1:.B1];\"\";[.XFC1])");
            c.setCell("D8", "=SUMIF([.A1:.A2];\"\";[.A1048575])");
            assertThat(c.getValue("D5")).as("ширина виходить за сітку").isEqualTo(formulaengine.value.ErrorValue.REF);
            assertThat(c.getValue("D6")).as("висота виходить за сітку").isEqualTo(formulaengine.value.ErrorValue.REF);
            assertThat(c.getValue("D7")).as("ширина вміщується точно").isNotEqualTo(formulaengine.value.ErrorValue.REF);
            assertThat(c.getValue("D8")).as("висота вміщується точно").isNotEqualTo(formulaengine.value.ErrorValue.REF);
        }
    }

    // DEV-32: SUMIF і використана область
    @Test
    void sumifOverAnEmptySheetWithAnEmptyCriterionIsARefErrorWhenTheSumsStandAtTheEdgeOfTheGrid() {
        Workbook book = new Workbook();
        book.addSheet("C"); // порожній аркуш: діапазон умови лежить поза використаною областю
        Sheet s = book.addSheet("S");
        s.setCell("XFD1", "=1/0");
        s.setCell("A1048576", "=1/0");
        s.setCell("D1", "=SUMIF([C.A1:.B1];\"\";[.XFD1])");
        s.setCell("D2", "=SUMIF([C.A1:.A2];\"\";[.A1048576])");
        assertThat(s.getValue("D1")).as("діапазон умови ширший, ніж лишилося місця для сум").isEqualTo(formulaengine.value.ErrorValue.REF);
        assertThat(s.getValue("D2")).as("діапазон умови вищий, ніж лишилося місця для сум").isEqualTo(formulaengine.value.ErrorValue.REF);
        s.setCell("D3", "=SUMIF([C.A1:.A1];\"\";[.XFD1])");
        assertThat(s.getValue("D3")).as("одна клітинка вміщується: помилка сум доходить до результату").isEqualTo(formulaengine.value.ErrorValue.DIV0);
    }
}
