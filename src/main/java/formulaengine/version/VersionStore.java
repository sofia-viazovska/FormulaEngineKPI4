package formulaengine.version;

import formulaengine.journal.Edit;
import formulaengine.ref.CellRef;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Збережені версії книги: повний знімок введеного тексту або дельта від попередньої версії. Новий знімок
 * робиться, коли дельти від останнього знімка накопичили понад {@code threshold} змін, тож відновлення будь-якої
 * версії — це найближчий знімок плюс не більше ніж кілька дельт. Сховище знає лише про введені тексти;
 * поточний стан книги йому передає викликач.
 */
public final class VersionStore {

    /** Порядок клітинок скрізь однаковий: аркуш, рядок, колонка. Від нього залежить стабільність виводу. */
    public static final Comparator<CellRef> ORDER = Comparator.comparing(CellRef::sheet)
            .thenComparingInt((CellRef key) -> key.address().row())
            .thenComparingInt(key -> key.address().column());

    /**
     * Запис про версію у вигляді, в якому вона зберігається й записується у файл: або повний знімок
     * ({@code full}, непорожні клітинки), або дельта від попередньої версії.
     */
    public record Entry(VersionId id, String name, boolean full, Map<CellRef, String> cells, List<Edit> changes) {

        public Entry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            cells = ordered(cells);
            changes = List.copyOf(changes);
        }
    }

    private final int threshold;
    private final List<Entry> entries = new ArrayList<>();
    private final List<Integer> cellCounts = new ArrayList<>();
    private Map<CellRef, String> latest = Map.of();
    private int changesSinceFull;

    /** @param threshold скільки змін у дельтах допустимо після знімка, перш ніж робити новий (щонайменше 1) */
    public VersionStore(int threshold) {
        if (threshold < 1) {
            throw new IllegalArgumentException("threshold must be positive: " + threshold);
        }
        this.threshold = threshold;
    }

    /**
     * Зберігає стан під назвою.
     *
     * @param state введений текст усіх непорожніх клітинок
     */
    public VersionId save(String name, Map<CellRef, String> state) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("version name cannot be blank");
        }
        Map<CellRef, String> copy = sorted(state);
        VersionId id = new VersionId(entries.size() + 1);
        List<Edit> delta = diff(latest, copy);
        boolean full = entries.isEmpty() || changesSinceFull + delta.size() > threshold;
        if (full) {
            entries.add(new Entry(id, name, true, copy, List.of()));
            changesSinceFull = 0;
        } else {
            entries.add(new Entry(id, name, false, Map.of(), delta));
            changesSinceFull += delta.size();
        }
        cellCounts.add(copy.size());
        latest = copy;
        return id;
    }

    public List<VersionInfo> list() {
        List<VersionInfo> infos = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            infos.add(new VersionInfo(entries.get(i).id(), entries.get(i).name(), cellCounts.get(i)));
        }
        return infos;
    }

    /** Введений текст усіх непорожніх клітинок у версії: найближчий знімок плюс дельти після нього. */
    public Map<CellRef, String> stateOf(VersionId id) {
        Objects.requireNonNull(id, "id");
        if (id.isCurrent() || id.value() > entries.size()) {
            throw new UnknownVersionException(id);
        }
        int index = id.value() - 1;
        int start = index;
        while (!entries.get(start).full()) {
            start--;
        }
        Map<CellRef, String> state = new TreeMap<>(ORDER);
        state.putAll(entries.get(start).cells());
        for (int i = start + 1; i <= index; i++) {
            for (Edit change : entries.get(i).changes()) {
                if (change.after().isEmpty()) {
                    state.remove(change.cell());
                } else {
                    state.put(change.cell(), change.after());
                }
            }
        }
        return Collections.unmodifiableMap(state);
    }

    /** Що треба змінити, щоб із стану {@code from} отримати {@code to}: клітинки, чий текст різний, у порядку {@link #ORDER}. */
    public static List<Edit> diff(Map<CellRef, String> from, Map<CellRef, String> to) {
        TreeMap<CellRef, Boolean> keys = new TreeMap<>(ORDER);
        from.keySet().forEach(key -> keys.put(key, true));
        to.keySet().forEach(key -> keys.put(key, true));
        List<Edit> edits = new ArrayList<>();
        for (CellRef key : keys.keySet()) {
            Edit edit = new Edit(key, from.getOrDefault(key, ""), to.getOrDefault(key, ""));
            if (!edit.isNoop()) {
                edits.add(edit);
            }
        }
        return edits;
    }

    /** Усе, що треба, щоб записати сховище у файл. */
    public List<Entry> entries() {
        return List.copyOf(entries);
    }

    /**
     * Відтворює сховище із записаних версій і перевіряє їх: ідентифікатори 1, 2, 3…, перша версія — знімок,
     * дельта починається з того стану, який справді був у попередній версії.
     *
     * @throws IllegalArgumentException запис суперечить сам собі
     */
    public static VersionStore restore(int threshold, List<Entry> stored) {
        VersionStore store = new VersionStore(threshold);
        for (int i = 0; i < stored.size(); i++) {
            Entry entry = stored.get(i);
            if (entry.id().value() != i + 1) {
                throw new IllegalArgumentException("version ids must be 1, 2, 3...: found " + entry.id() + " at position " + (i + 1));
            }
            if (entry.name().isBlank()) { // та сама умова, що й у save
                throw new IllegalArgumentException("version " + entry.id() + " has a blank name");
            }
            if (i == 0 && !entry.full()) {
                throw new IllegalArgumentException("the first version must be a full snapshot");
            }
            if (entry.cells().containsValue("")) {
                throw new IllegalArgumentException("version " + entry.id() + " lists an empty cell");
            }
            Map<CellRef, String> state = entry.full() ? entry.cells() : store.apply(entry);
            store.entries.add(entry);
            store.cellCounts.add(state.size());
            store.changesSinceFull = entry.full() ? 0 : store.changesSinceFull + entry.changes().size();
            store.latest = state;
        }
        return store;
    }

    private Map<CellRef, String> apply(Entry delta) {
        Map<CellRef, String> state = new TreeMap<>(ORDER);
        state.putAll(latest);
        for (Edit change : delta.changes()) {
            if (!state.getOrDefault(change.cell(), "").equals(change.before())) {
                throw new IllegalArgumentException("version " + delta.id() + " changes " + change.cell() + " from a text it did not have");
            }
            if (change.after().isEmpty()) {
                state.remove(change.cell());
            } else {
                state.put(change.cell(), change.after());
            }
        }
        return Collections.unmodifiableMap(state);
    }

    private static Map<CellRef, String> ordered(Map<CellRef, String> state) {
        Map<CellRef, String> copy = new TreeMap<>(ORDER);
        copy.putAll(state);
        return Collections.unmodifiableMap(copy);
    }

    private static Map<CellRef, String> sorted(Map<CellRef, String> state) {
        Map<CellRef, String> copy = new TreeMap<>(ORDER);
        state.forEach((key, text) -> {
            if (!text.isEmpty()) {
                copy.put(key, text);
            }
        });
        return Collections.unmodifiableMap(copy);
    }
}
