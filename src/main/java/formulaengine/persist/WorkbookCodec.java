package formulaengine.persist;

import formulaengine.journal.Edit;
import formulaengine.persist.SnapshotFormatException.Kind;
import formulaengine.ref.CellAddress;
import formulaengine.ref.CellRef;
import formulaengine.version.VersionId;
import formulaengine.version.VersionStore;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Формат файлу книги (JSON, {@code formatVersion} 1): список аркушів із непорожніми клітинками (адреса і введений
 * текст) та збережені версії. Значення й дерева формул не зберігаються: вони виводяться з тексту заново. Кожна
 * помилка читання — {@link SnapshotFormatException}; книга або будується цілком, або не будується взагалі.
 */
public final class WorkbookCodec {

    public static final long FORMAT_VERSION = 1;

    /** Прочитаний файл: аркуші за порядком, введений текст клітинок і сховище версій. */
    public record Data(List<String> sheets, Map<CellRef, String> cells, VersionStore versions) {
    }

    private WorkbookCodec() {
    }

    // ---- запис

    public static String encode(List<String> sheets, Map<CellRef, String> cells, List<VersionStore.Entry> versions) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("formatVersion", FORMAT_VERSION);
        Map<CellRef, String> sortedCells = new TreeMap<>(VersionStore.ORDER);
        sortedCells.putAll(cells);
        List<Object> sheetNodes = new ArrayList<>();
        for (String sheet : sheets) {
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("name", sheet);
            List<Object> cellNodes = new ArrayList<>();
            sortedCells.forEach((key, text) -> {
                if (key.sheet().equals(sheet)) {
                    cellNodes.add(Map.of("a", key.address().toString(), "input", text));
                }
            });
            node.put("cells", cellNodes);
            sheetNodes.add(node);
        }
        root.put("sheets", sheetNodes);
        List<Object> versionNodes = new ArrayList<>();
        for (VersionStore.Entry entry : versions) {
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("id", (long) entry.id().value());
            node.put("name", entry.name());
            if (entry.full()) {
                node.put("kind", "snapshot");
                List<Object> cellNodes = new ArrayList<>();
                entry.cells().forEach((key, text) -> cellNodes.add(Map.of("sheet", key.sheet(), "a", key.address().toString(), "input", text)));
                node.put("cells", cellNodes);
            } else {
                node.put("kind", "delta");
                List<Object> changeNodes = new ArrayList<>();
                for (Edit change : entry.changes()) {
                    changeNodes.add(Map.of("sheet", change.cell().sheet(), "a", change.cell().address().toString(),
                            "before", change.before(), "after", change.after()));
                }
                node.put("changes", changeNodes);
            }
            versionNodes.add(node);
        }
        root.put("versions", versionNodes);
        return Json.write(root);
    }

    // ---- читання

    /** @param threshold поріг знімків для відновленого сховища версій */
    public static Data decode(String text, int threshold) {
        Object parsed = Json.parse(text);
        if (!(parsed instanceof Map<?, ?> top)) {
            throw invalid("the file must be an object");
        }
        if (!(top.get("formatVersion") instanceof Long number)) {
            throw invalid("formatVersion must be an integer");
        }
        if (number != FORMAT_VERSION) {
            throw new SnapshotFormatException(Kind.UNSUPPORTED_VERSION, -1, "unsupported formatVersion " + number);
        }
        Map<String, Object> root = object(parsed, "the file", "formatVersion", "sheets", "versions");
        List<String> sheets = new ArrayList<>();
        Map<CellRef, String> cells = new TreeMap<>(VersionStore.ORDER);
        for (Object sheetNode : list(root.get("sheets"), "sheets")) {
            Map<String, Object> sheet = object(sheetNode, "a sheet", "name", "cells");
            String name = string(sheet.get("name"), "sheet name");
            if (name.isEmpty() || sheets.contains(name)) {
                throw invalid("empty or duplicate sheet name '" + name + "'");
            }
            sheets.add(name);
            for (Object cellNode : list(sheet.get("cells"), "cells")) {
                Map<String, Object> cell = object(cellNode, "a cell", "a", "input");
                CellRef key = new CellRef(name, address(cell.get("a")));
                if (cells.put(key, nonEmpty(cell.get("input"), "cell input")) != null) {
                    throw invalid("duplicate cell " + key);
                }
            }
        }
        Set<String> known = new HashSet<>(sheets);
        List<VersionStore.Entry> entries = new ArrayList<>();
        for (Object versionNode : list(root.get("versions"), "versions")) {
            entries.add(entry(versionNode, known));
        }
        try {
            return new Data(List.copyOf(sheets), cells, VersionStore.restore(threshold, entries));
        } catch (IllegalArgumentException inconsistent) {
            throw invalid(inconsistent.getMessage());
        }
    }

    private static VersionStore.Entry entry(Object node, Set<String> sheets) {
        Map<String, Object> map = node instanceof Map<?, ?> m && "snapshot".equals(m.get("kind"))
                ? object(node, "a version", "id", "name", "kind", "cells")
                : object(node, "a version", "id", "name", "kind", "changes");
        Object id = map.get("id");
        if (!(id instanceof Long number) || number < 1 || number > Integer.MAX_VALUE) {
            throw invalid("a version id must be a positive integer");
        }
        String name = string(map.get("name"), "version name");
        Object kind = map.get("kind");
        if ("snapshot".equals(kind)) {
            Map<CellRef, String> cells = new TreeMap<>(VersionStore.ORDER);
            for (Object cellNode : list(map.get("cells"), "cells")) {
                Map<String, Object> cell = object(cellNode, "a version cell", "sheet", "a", "input");
                CellRef key = key(cell, sheets);
                if (cells.put(key, nonEmpty(cell.get("input"), "cell input")) != null) {
                    throw invalid("duplicate cell " + key + " in version " + number);
                }
            }
            return new VersionStore.Entry(new VersionId(number.intValue()), name, true, cells, List.of());
        }
        if (!"delta".equals(kind)) {
            throw invalid("a version kind must be \"snapshot\" or \"delta\"");
        }
        List<Edit> changes = new ArrayList<>();
        Set<CellRef> seen = new HashSet<>();
        for (Object changeNode : list(map.get("changes"), "changes")) {
            Map<String, Object> change = object(changeNode, "a change", "sheet", "a", "before", "after");
            CellRef key = key(change, sheets);
            if (!seen.add(key)) {
                throw invalid("duplicate change of " + key + " in version " + number);
            }
            changes.add(new Edit(key, string(change.get("before"), "before"), string(change.get("after"), "after")));
        }
        return new VersionStore.Entry(new VersionId(number.intValue()), name, false, Map.of(), changes);
    }

    private static CellRef key(Map<String, Object> node, Set<String> sheets) {
        String sheet = string(node.get("sheet"), "sheet");
        if (!sheets.contains(sheet)) {
            throw invalid("a version refers to an unknown sheet '" + sheet + "'");
        }
        return new CellRef(sheet, address(node.get("a")));
    }

    private static CellAddress address(Object value) {
        String text = string(value, "cell address");
        try {
            return CellAddress.of(text);
        } catch (IllegalArgumentException bad) {
            throw invalid("bad cell address '" + text + "'");
        }
    }

    // ---- перевірка форми

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(Object node, String what, String... keys) {
        if (!(node instanceof Map<?, ?> map)) {
            throw invalid(what + " must be an object");
        }
        if (map.size() != keys.length) {
            throw invalid(what + " must have exactly the members " + String.join(", ", keys));
        }
        for (String key : keys) {
            if (!map.containsKey(key)) {
                throw invalid(what + " lacks the member '" + key + "'");
            }
        }
        return (Map<String, Object>) map;
    }

    private static List<?> list(Object node, String what) {
        if (!(node instanceof List<?> list)) {
            throw invalid(what + " must be an array");
        }
        return list;
    }

    private static String string(Object node, String what) {
        if (!(node instanceof String text)) {
            throw invalid(what + " must be a string");
        }
        return text;
    }

    private static String nonEmpty(Object node, String what) {
        String text = string(node, what);
        if (text.isEmpty()) {
            throw invalid(what + " must not be empty: empty cells are not stored");
        }
        return text;
    }

    private static SnapshotFormatException invalid(String message) {
        return new SnapshotFormatException(Kind.INVALID_CONTENT, -1, message);
    }
}
