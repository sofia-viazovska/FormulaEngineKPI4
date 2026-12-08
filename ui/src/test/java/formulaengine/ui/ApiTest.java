package formulaengine.ui;

import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.value.EmptyValue;
import formulaengine.value.ErrorCode;
import formulaengine.value.ErrorValue;
import formulaengine.value.LogicalValue;
import formulaengine.value.NumberValue;
import formulaengine.value.TextValue;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Операції інтерфейсу без HTTP: кожен тест — один запит до {@link Api} і перевірка JSON-відповіді. */
class ApiTest {

    private Api api;

    @BeforeEach
    void setUp() {
        api = new Api(Server.demo());
    }

    private String call(String method, String path, String... params) {
        return text(api.handle(method, path, query(params), new byte[0]));
    }

    private static Map<String, String> query(String... params) {
        Map<String, String> query = new java.util.HashMap<>();
        for (int i = 0; i < params.length; i += 2) {
            query.put(params[i], params[i + 1]);
        }
        return query;
    }

    private static String text(Response response) {
        return new String(response.body(), StandardCharsets.UTF_8);
    }

    private String put(String addr, String input) {
        return text(api.handle("PUT", "/api/cell", query("sheet", "Бюджет", "addr", addr), input.getBytes(StandardCharsets.UTF_8)));
    }

    private static String cell(String addr, String input, String display) {
        return "\"a\":\"" + addr + "\",\"input\":\"" + input + "\",\"display\":\"" + display + "\"";
    }

    @Test
    void stateListsTheSheetItsCellsAndTheComputedValues() {
        String state = call("GET", "/api/state");
        assertThat(state).contains("\"ok\":true", "\"sheets\":[\"Бюджет\"]", "\"sheet\":\"Бюджет\"");
        assertThat(state).contains(cell("C2", "12000", "12000"));
        assertThat(state).contains("\"a\":\"F1\",\"input\":\"=SUM([.C2:.C6])\",\"display\":\"25050\",\"kind\":\"number\",\"formula\":true");
    }

    @Test
    void anUnknownSheetFallsBackToTheFirstOne() {
        assertThat(call("GET", "/api/state", "sheet", "нема")).contains("\"sheet\":\"Бюджет\"");
    }

    @Test
    void writingACellRecalculatesItsDependentsAndReportsWhatChanged() {
        String state = put("C3", "20000");
        assertThat(state).contains(cell("F1", "=SUM([.C2:.C6])", "36550"));
        assertThat(state).contains("\"changed\":[", "Бюджет!C3", "Бюджет!F1", "Бюджет!F2", "Бюджет!F3");
        assertThat(state).contains("\"history\":[\"Set Бюджет!C3\",\"Початкові дані\"]");
    }

    @Test
    void theRecalculationSummaryCountsChangedCellsAndFormulasAndListsBeforeAndAfter() {
        String state = put("C3", "20000");
        assertThat(state).contains("\"recalc\":{\"changed\":5,\"formulas\":");
        assertThat(state).contains("\"ref\":\"Бюджет!F1\",\"before\":\"25050\",\"after\":\"36550\"");
    }

    @Test
    void aReadWithoutMutationHasAnEmptyRecalculationSummary() {
        assertThat(call("GET", "/api/state")).contains("\"recalc\":{\"changed\":0,\"formulas\":", "\"items\":[]");
    }

    @Test
    void clearingARangeIsOneUndoableOperation() {
        String state = call("POST", "/api/clear", "sheet", "Бюджет", "range", "C2:C4");
        assertThat(state).doesNotContain("\"a\":\"C2\"", "\"a\":\"C3\"", "\"a\":\"C4\"").contains("\"a\":\"C5\"");
        assertThat(state).contains("\"history\":[\"Clear C2:C4\",\"Початкові дані\"]");
        assertThat(call("POST", "/api/undo")).contains(cell("C2", "12000", "12000"), cell("C3", "8500", "8500"));
    }

    @Test
    void aRejectedFormulaReportsItsPositionAndChangesNothing() {
        String state = put("D1", "=SUM([.C2:.C6]+");
        assertThat(state).contains("\"ok\":false", "\"rejected\":{", "\"position\":15", "\"kind\":\"SYNTAX\"");
        assertThat(state).doesNotContain("\"a\":\"D1\"").contains("\"history\":[\"Початкові дані\"]");
    }

    @Test
    void anErrorValueIsShownByItsLiteralAndKindError() {
        String state = put("D1", "=1/0");
        assertThat(state).contains(cell("D1", "=1/0", "#DIV/0!")).contains("\"kind\":\"error\"");
    }

    @Test
    void clearingACellRemovesItAndRecalculates() {
        String state = call("DELETE", "/api/cell", "sheet", "Бюджет", "addr", "C2");
        assertThat(state).doesNotContain("\"a\":\"C2\"").contains(cell("F1", "=SUM([.C2:.C6])", "13050"));
    }

    @Test
    void undoAndRedoMoveThroughTheJournalAndSayWhenThereIsNothingToDo() {
        put("C3", "20000");
        String undone = call("POST", "/api/undo");
        assertThat(undone).contains(cell("F1", "=SUM([.C2:.C6])", "25050"), "\"canRedo\":true", "\"redoLabel\":\"Set Бюджет!C3\"");
        String redone = call("POST", "/api/redo");
        assertThat(redone).contains(cell("F1", "=SUM([.C2:.C6])", "36550"), "\"canRedo\":false");
        call("POST", "/api/undo");
        call("POST", "/api/undo");
        assertThat(call("POST", "/api/undo")).contains("\"nothingToDo\":true", "\"canUndo\":false");
    }

    @Test
    void insertingARowShiftsReferencesAndDeletingItBringsThemBack() {
        String inserted = call("POST", "/api/insert", "sheet", "Бюджет", "axis", "row", "at", "3");
        assertThat(inserted).contains(cell("A4", "Продукти", "Продукти")).contains("=SUM([.C2:.C7])");
        String deleted = call("POST", "/api/delete", "sheet", "Бюджет", "axis", "row", "at", "3");
        assertThat(deleted).contains(cell("A3", "Продукти", "Продукти")).contains("=SUM([.C2:.C6])");
    }

    @Test
    void insertingAColumnShiftsTheCellsToTheRight() {
        String state = call("POST", "/api/insert", "sheet", "Бюджет", "axis", "col", "at", "1");
        assertThat(state).contains(cell("B1", "Стаття", "Стаття")).contains("=SUM([.D2:.D6])");
    }

    @Test
    void fillRepeatsTheSourceWithRelativeReferencesShifted() {
        put("D2", "=[.C2]*2");
        String state = call("POST", "/api/fill", "sheet", "Бюджет", "source", "D2", "target", "D3:D4");
        assertThat(state).contains(cell("D3", "=[.C3]*2", "17000"), cell("D4", "=[.C4]*2", "3600"));
    }

    @Test
    void aSavedVersionCanBeComparedWithTheCurrentStateAndRestored() {
        put("C3", "20000");
        String saved = call("POST", "/api/version", "name", "Після правки", "sheet", "Бюджет");
        assertThat(saved).contains("{\"id\":2,\"name\":\"Після правки\",\"cells\":26}");
        put("C3", "1");
        assertThat(call("GET", "/api/diff", "a", "2", "b", "0"))
                .contains("{\"ok\":true,\"edits\":[{", "\"a\":\"C3\"", "\"before\":\"20000\"", "\"after\":\"1\"");
        String restored = call("POST", "/api/restore", "id", "2", "sheet", "Бюджет");
        assertThat(restored).contains(cell("C3", "20000", "20000")).contains("\"history\":[\"Restore v2\"");
        assertThat(call("POST", "/api/undo")).contains(cell("C3", "1", "1"));
    }

    @Test
    void anUnknownVersionIsNotFoundAndChangesNothing() {
        Response response = api.handle("POST", "/api/restore", query("id", "99"), new byte[0]);
        assertThat(response.status()).isEqualTo(404);
        assertThat(call("GET", "/api/state")).contains(cell("C3", "8500", "8500"));
    }

    @Test
    void anAddedSheetBecomesTheCurrentOneAndDuplicatesAreRefused() {
        assertThat(call("POST", "/api/sheet", "name", "Другий")).contains("\"sheets\":[\"Бюджет\",\"Другий\"]", "\"sheet\":\"Другий\"");
        assertThat(api.handle("POST", "/api/sheet", query("name", "Другий"), new byte[0]).status()).isEqualTo(400);
    }

    @Test
    void badRequestsAreAnsweredWithAReasonNotAStackTrace() {
        assertThat(api.handle("PUT", "/api/cell", query("sheet", "Бюджет", "addr", "ZZZ0"), new byte[0]).status()).isEqualTo(400);
        assertThat(api.handle("PUT", "/api/cell", query("sheet", "Бюджет"), new byte[0]).status()).isEqualTo(400);
        assertThat(api.handle("PUT", "/api/cell", query("sheet", "Немає", "addr", "A1"), new byte[0]).status()).isEqualTo(400);
        assertThat(api.handle("POST", "/api/insert", query("sheet", "Бюджет", "axis", "row", "at", "0"), new byte[0]).status()).isEqualTo(400);
        assertThat(api.handle("GET", "/api/nothing", query(), new byte[0]).status()).isEqualTo(404);
        assertThat(text(api.handle("GET", "/api/nothing", query(), new byte[0]))).contains("\"ok\":false", "unknown endpoint");
    }

    @Test
    void anExportedBookCanBeImportedIntoAnotherSession() {
        put("C3", "20000");
        Response exported = api.handle("GET", "/api/export", query(), new byte[0]);
        assertThat(exported.headers()).containsKey("Content-Disposition");
        Api other = new Api(new formulaengine.workbook.Workbook());
        String imported = text(other.handle("POST", "/api/import", query(), exported.body()));
        assertThat(imported).contains("\"sheet\":\"Бюджет\"", cell("F1", "=SUM([.C2:.C6])", "36550"));
        assertThat(imported).contains("\"versions\":[{\"id\":1,\"name\":\"Початковий бюджет\"");
    }

    @Test
    void aBrokenFileIsRefusedAndTheCurrentBookStays() {
        Response response = api.handle("POST", "/api/import", query(), "це не книга".getBytes(StandardCharsets.UTF_8));
        assertThat(response.status()).isIn(400, 409);
        assertThat(call("GET", "/api/state")).contains(cell("C3", "8500", "8500"));
    }

    @Test
    void valuesAreShownTheWayTheSheetWouldShowThem() {
        assertThat(Api.display(new NumberValue(0.1 + 0.2))).isEqualTo("0.30000000000000004");
        assertThat(Api.display(new TextValue("т"))).isEqualTo("т");
        assertThat(Api.display(LogicalValue.TRUE)).isEqualTo("TRUE");
        assertThat(Api.display(LogicalValue.FALSE)).isEqualTo("FALSE");
        assertThat(Api.display(new ErrorValue(ErrorCode.CIRCULAR))).isEqualTo("#CIRC!");
        assertThat(Api.display(EmptyValue.INSTANCE)).isEmpty();
        assertThat(Api.kind(new NumberValue(1))).isEqualTo("number");
        assertThat(Api.kind(new TextValue(""))).isEqualTo("text");
        assertThat(Api.kind(LogicalValue.TRUE)).isEqualTo("logical");
        assertThat(Api.kind(ErrorValue.NA)).isEqualTo("error");
        assertThat(Api.kind(EmptyValue.INSTANCE)).isEqualTo("empty");
    }
}
