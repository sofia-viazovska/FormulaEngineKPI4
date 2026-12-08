package formulaengine.ui;

import formulaengine.parser.ParseError;
import formulaengine.ref.CellAddress;
import formulaengine.ref.CellRef;
import formulaengine.ref.RangeAddress;
import formulaengine.value.EmptyValue;
import formulaengine.value.ErrorValue;
import formulaengine.value.LogicalValue;
import formulaengine.value.NumberText;
import formulaengine.value.NumberValue;
import formulaengine.value.TextValue;
import formulaengine.value.Value;
import formulaengine.version.UnknownVersionException;
import formulaengine.version.VersionId;
import formulaengine.version.VersionInfo;
import formulaengine.workbook.CellView;
import formulaengine.workbook.ChangeSet;
import formulaengine.workbook.SetCellResult;
import formulaengine.workbook.Sheet;
import formulaengine.workbook.Workbook;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Усі операції інтерфейсу: тонкий шар над {@link Workbook}. Тут немає логіки таблиць (обчислення, залежності, журнал, версії) —
 * лише переклад запитів у виклики бібліотеки й результатів у JSON. Окремо від HTTP, щоб перевіряти без сокетів.
 */
final class Api {

    private static final int RECALC_ITEMS = 40;

    private Workbook book;
    private List<String> lastChanged = List.of();
    private List<ChangeSet.Change> lastChanges = List.of();

    /** Куди зберігати книгу після кожної зміни. */
    @FunctionalInterface
    interface Saver {
        void save(Workbook book) throws IOException;
    }

    private final Saver saver;

    Api(Workbook book) {
        this(book, saved -> { });
    }

    Api(Workbook book, Saver saver) {
        this.saver = saver;
        attach(book);
    }

    /** Короткий опис книги для домашньої сторінки. */
    synchronized Map<String, Object> summary() {
        long cells = 0;
        long formulas = 0;
        for (String name : book.sheetNames()) {
            Map<CellAddress, CellView> all = book.sheet(name).cells();
            cells += all.size();
            formulas += all.values().stream().filter(CellView::formula).count();
        }
        return Json.object("sheets", book.sheetNames().size(), "cells", cells, "formulas", formulas, "versions", book.versions().list().size());
    }

    private void attach(Workbook workbook) {
        this.book = workbook;
        workbook.setListenerFailureHandler(failure -> { });
        workbook.subscribe(changes -> {
            lastChanged = names(changes);
            lastChanges = changes.changes();
        });
    }

    private static List<String> names(ChangeSet changes) {
        List<String> names = new ArrayList<>();
        changes.changes().forEach(change -> names.add(change.cell().toString()));
        return names;
    }

    /** Обробляє один запит. Помилки введення — 400, невідома версія — 404, решта відмов бібліотеки — 409. */
    synchronized Response handle(String method, String path, Map<String, String> query, byte[] body) {
        lastChanged = List.of();
        lastChanges = List.of();
        try {
            Response response = dispatch(method, path, query, body);
            if (!method.equals("GET") && response.status() == 200) {
                saver.save(book);
            }
            return response;
        } catch (UnknownVersionException e) {
            return Response.error(404, e.getMessage());
        } catch (IllegalArgumentException e) {
            return Response.error(400, e.getMessage());
        } catch (RuntimeException | IOException e) {
            return Response.error(409, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        }
    }

    private Response dispatch(String method, String path, Map<String, String> query, byte[] body) throws IOException {
        return switch (method + " " + path) {
            case "GET /api/state" -> state(query);
            case "PUT /api/cell" -> setCell(query, new String(body, java.nio.charset.StandardCharsets.UTF_8));
            case "DELETE /api/cell" -> clearCell(query);
            case "POST /api/clear" -> clearRange(query);
            case "POST /api/undo" -> mutated(book.undo());
            case "POST /api/redo" -> mutated(book.redo());
            case "POST /api/sheet" -> addSheet(query);
            case "POST /api/insert" -> structural(query, true);
            case "POST /api/delete" -> structural(query, false);
            case "POST /api/fill" -> fill(query);
            case "POST /api/version" -> saveVersion(query);
            case "GET /api/diff" -> diff(query);
            case "POST /api/restore" -> restore(query);
            case "GET /api/export" -> export();
            case "POST /api/import" -> importBook(body);
            default -> Response.error(404, "unknown endpoint: " + method + " " + path);
        };
    }

    // ---- читання

    private Response state(Map<String, String> query) {
        return Response.json(200, stateOf(query.get("sheet"), true));
    }

    private Map<String, Object> stateOf(String requested, boolean ok) {
        List<String> sheets = book.sheetNames();
        String name = requested != null && book.hasSheet(requested) ? requested : sheets.isEmpty() ? null : sheets.get(0);
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("ok", ok);
        state.put("sheets", sheets);
        state.put("sheet", name);
        state.put("cells", name == null ? List.of() : cellsOf(book.sheet(name)));
        state.put("changed", lastChanged);
        state.put("recalc", recalc());
        state.put("canUndo", book.canUndo());
        state.put("canRedo", book.canRedo());
        state.put("undoLabel", book.undoLabel().orElse(null));
        state.put("redoLabel", book.redoLabel().orElse(null));
        state.put("history", book.history());
        state.put("versions", versions());
        return state;
    }

    /** Підсумок останньої операції: які клітинки справді змінили значення й скільки формул у книзі. */
    private Map<String, Object> recalc() {
        long formulas = 0;
        for (String name : book.sheetNames()) {
            formulas += book.sheet(name).cells().values().stream().filter(CellView::formula).count();
        }
        List<Object> items = new ArrayList<>();
        for (ChangeSet.Change change : lastChanges.stream().limit(RECALC_ITEMS).toList()) {
            items.add(Json.object("ref", change.cell().toString(), "before", display(change.before()), "after", display(change.after())));
        }
        return Json.object("changed", lastChanges.size(), "formulas", formulas, "items", items);
    }

    private static List<Object> cellsOf(Sheet sheet) {
        Map<CellAddress, CellView> sorted = new TreeMap<>(java.util.Comparator.comparingInt(CellAddress::row).thenComparingInt(CellAddress::column));
        sorted.putAll(sheet.cells());
        List<Object> cells = new ArrayList<>();
        sorted.forEach((address, view) -> {
            Map<String, Object> cell = new LinkedHashMap<>();
            cell.put("a", address.toString());
            cell.put("input", view.input());
            cell.put("display", display(view.value()));
            cell.put("kind", kind(view.value()));
            cell.put("formula", view.formula());
            cells.add(cell);
        });
        return cells;
    }

    private List<Object> versions() {
        List<Object> list = new ArrayList<>();
        for (VersionInfo info : book.versions().list()) {
            list.add(Json.object("id", info.id().value(), "name", info.name(), "cells", info.cellCount()));
        }
        return list;
    }

    static String display(Value value) {
        return switch (value) {
            case NumberValue n -> NumberText.format(n.value());
            case TextValue t -> t.value();
            case LogicalValue l -> l.value() ? "TRUE" : "FALSE";
            case ErrorValue e -> e.code().literal();
            case EmptyValue e -> "";
        };
    }

    static String kind(Value value) {
        return switch (value) {
            case NumberValue n -> "number";
            case TextValue t -> "text";
            case LogicalValue l -> "logical";
            case ErrorValue e -> "error";
            case EmptyValue e -> "empty";
        };
    }

    // ---- клітинки

    private Response setCell(Map<String, String> query, String input) {
        Sheet sheet = book.sheet(required(query, "sheet"));
        SetCellResult result = sheet.setCell(CellAddress.of(required(query, "addr")), input);
        return switch (result) {
            case SetCellResult.Accepted accepted -> Response.json(200, stateOf(sheet.name(), true));
            case SetCellResult.Deferred deferred -> Response.json(200, stateOf(sheet.name(), true));
            case SetCellResult.Rejected rejected -> rejection(sheet.name(), rejected.error());
        };
    }

    private Response rejection(String sheet, ParseError error) {
        Map<String, Object> state = stateOf(sheet, false);
        state.put("rejected", Json.object("position", error.position(), "kind", error.kind().name(), "message", error.message()));
        return Response.json(200, state);
    }

    private Response clearCell(Map<String, String> query) {
        Sheet sheet = book.sheet(required(query, "sheet"));
        sheet.clear(CellAddress.of(required(query, "addr")));
        return Response.json(200, stateOf(sheet.name(), true));
    }

    private Response clearRange(Map<String, String> query) {
        Sheet sheet = book.sheet(required(query, "sheet"));
        RangeAddress range = RangeAddress.of(required(query, "range"));
        book.transaction("Clear " + range, () -> {
            for (CellAddress address : new ArrayList<>(sheet.cells().keySet())) {
                if (range.contains(address)) {
                    sheet.clear(address);
                }
            }
        });
        return Response.json(200, stateOf(sheet.name(), true));
    }

    private Response mutated(boolean changed) {
        Map<String, Object> state = stateOf(null, true);
        state.put("nothingToDo", !changed);
        return Response.json(200, state);
    }

    private Response addSheet(Map<String, String> query) {
        String name = required(query, "name");
        book.addSheet(name);
        return Response.json(200, stateOf(name, true));
    }

    // ---- структура

    private Response structural(Map<String, String> query, boolean insert) {
        Sheet sheet = book.sheet(required(query, "sheet"));
        boolean rows = required(query, "axis").equals("row");
        int at = Integer.parseInt(required(query, "at"));
        int count = Integer.parseInt(query.getOrDefault("count", "1"));
        if (insert) {
            if (rows) {
                sheet.insertRows(at, count);
            } else {
                sheet.insertColumns(at, count);
            }
        } else if (rows) {
            sheet.deleteRows(at, count);
        } else {
            sheet.deleteColumns(at, count);
        }
        return Response.json(200, stateOf(sheet.name(), true));
    }

    private Response fill(Map<String, String> query) {
        Sheet sheet = book.sheet(required(query, "sheet"));
        sheet.fill(RangeAddress.of(required(query, "source")), RangeAddress.of(required(query, "target")));
        return Response.json(200, stateOf(sheet.name(), true));
    }

    // ---- версії

    private Response saveVersion(Map<String, String> query) {
        book.versions().save(required(query, "name"));
        return Response.json(200, stateOf(query.get("sheet"), true));
    }

    private Response diff(Map<String, String> query) {
        VersionId a = new VersionId(Integer.parseInt(required(query, "a")));
        VersionId b = new VersionId(Integer.parseInt(query.getOrDefault("b", "0")));
        List<Object> edits = new ArrayList<>();
        book.versions().diff(a, b).forEach(edit -> {
            CellRef cell = edit.cell();
            edits.add(Json.object("sheet", cell.sheet(), "a", cell.address().toString(), "before", edit.before(), "after", edit.after()));
        });
        return Response.json(200, Json.object("ok", true, "edits", edits));
    }

    private Response restore(Map<String, String> query) {
        book.versions().restore(new VersionId(Integer.parseInt(required(query, "id"))));
        return Response.json(200, stateOf(query.get("sheet"), true));
    }

    // ---- файл

    private Response export() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.save(out);
        return new Response(200, "application/json; charset=utf-8", out.toByteArray(),
                Map.of("Content-Disposition", "attachment; filename=\"workbook.json\""));
    }

    private Response importBook(byte[] body) throws IOException {
        attach(Workbook.load(new ByteArrayInputStream(body)));
        return Response.json(200, stateOf(null, true));
    }

    private static String required(Map<String, String> query, String name) {
        String value = query.get(name);
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException("missing parameter: " + name);
        }
        return value;
    }
}
