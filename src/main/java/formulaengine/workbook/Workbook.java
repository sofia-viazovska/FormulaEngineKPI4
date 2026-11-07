package formulaengine.workbook;

import formulaengine.eval.CellReader;
import formulaengine.eval.Evaluator;
import formulaengine.eval.FormulaEvaluator;
import formulaengine.graph.CellKey;
import formulaengine.graph.DependencyExtractor;
import formulaengine.graph.DependencyGraph;
import formulaengine.graph.RecalcPlan;
import formulaengine.journal.Edit;
import formulaengine.journal.Journal;
import formulaengine.journal.Operation;
import formulaengine.parser.OpenFormulaParser;
import formulaengine.ref.CellAddress;
import formulaengine.ref.RangeAddress;
import formulaengine.structure.Axis;
import formulaengine.structure.StructuralEdits;
import formulaengine.value.EmptyValue;
import formulaengine.value.ErrorCode;
import formulaengine.value.ErrorValue;
import formulaengine.value.Value;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Єдина точка входу: аркуші, клітинки, граф залежностей, перерахунок, журнал операцій і скасування.
 * Кожна мутація — одна транзакція: зміни вводу застосовуються, що залежить від них перераховується рівно раз,
 * операція потрапляє в журнал (один крок скасування), а слухачі отримують одну подію зі справді зміненими клітинками.
 * Якщо щось усередині кидає виняток, усі зміни відкочуються. Не потокобезпечний; помилки у формулах — це значення
 * клітинок, а не винятки.
 */
public final class Workbook {

    private final Map<String, Map<CellAddress, Cell>> sheets = new LinkedHashMap<>();
    private final Map<String, UsedArea> areas = new HashMap<>();
    private final DependencyGraph graph = new DependencyGraph();
    private final OpenFormulaParser parser = new OpenFormulaParser();
    private final Evaluator evaluator;
    private final Journal journal = new Journal();
    private final List<ChangeListener> listeners = new ArrayList<>();
    private final Reader reader = new Reader();
    private TraceListener trace;
    private Consumer<RuntimeException> listenerFailures = failure -> { };
    private Transaction tx;
    private ChangeSet lastCommitted = new ChangeSet(List.of());

    public Workbook() {
        this(new FormulaEvaluator());
    }

    /** Окремий обчислювач потрібен тестам: підставити збійний і перевірити відкат. */
    public Workbook(Evaluator evaluator) {
        this.evaluator = Objects.requireNonNull(evaluator, "evaluator");
    }

    /** Стан поточної мутації: що змінено, які значення були до неї і що ще треба перерахувати. */
    private static final class Transaction {
        final List<Edit> edits = new ArrayList<>();
        final Map<CellKey, Value> before = new LinkedHashMap<>();
        final Set<CellKey> pending = new LinkedHashSet<>();
        boolean failed;
    }

    /** Що робити з журналом, коли мутація вдалась. */
    private enum Commit { RECORD, UNDO, REDO, NONE }

    // ---- аркуші

    /**
     * Додає аркуш. Формули, що посилались на цю назву, до цього давали {@code #REF!} і тепер перераховуються.
     * Додавання аркуша не входить у журнал: скасувати його не можна.
     *
     * @throws IllegalArgumentException порожнє або вже зайняте ім'я
     */
    public Sheet addSheet(String name) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty() || sheets.containsKey(name)) {
            throw new IllegalArgumentException("invalid or duplicate sheet name: '" + name + "'");
        }
        sheets.put(name, new HashMap<>());
        areas.put(name, new UsedArea());
        try {
            mutate("Add sheet " + name, Commit.NONE, () -> tx.pending.addAll(graph.formulasReferencingSheet(name)));
        } catch (RuntimeException failure) {
            sheets.remove(name);
            areas.remove(name);
            throw failure;
        }
        return new Sheet(this, name);
    }

    public Sheet sheet(String name) {
        requireSheet(name);
        return new Sheet(this, name);
    }

    public boolean hasSheet(String name) {
        return sheets.containsKey(name);
    }

    public List<String> sheetNames() {
        return List.copyOf(sheets.keySet());
    }

    // ---- підписка

    /** @return дія, що скасовує підписку */
    public Runnable subscribe(ChangeListener listener) {
        Objects.requireNonNull(listener, "listener");
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    public void setTrace(TraceListener trace) {
        this.trace = trace;
    }

    /** Куди передати виняток, що його кинув слухач. Мутація вже виконана, тому він не повертається викликачу. */
    public void setListenerFailureHandler(Consumer<RuntimeException> handler) {
        this.listenerFailures = Objects.requireNonNull(handler, "handler");
    }

    // ---- скасування й транзакції

    public boolean canUndo() {
        return journal.canUndo();
    }

    public boolean canRedo() {
        return journal.canRedo();
    }

    /** Мітка операції, яку скасує {@link #undo()}. */
    public Optional<String> undoLabel() {
        return journal.canUndo() ? Optional.of(journal.peekUndo().label()) : Optional.empty();
    }

    public Optional<String> redoLabel() {
        return journal.canRedo() ? Optional.of(journal.peekRedo().label()) : Optional.empty();
    }

    /** Мітки виконаних операцій, від найновішої. */
    public List<String> history() {
        return journal.undoLabels();
    }

    /**
     * Скасовує останню операцію як одну мутацію: один перерахунок, одна подія.
     *
     * @return {@code false}, якщо скасовувати нічого
     * @throws IllegalStateException викликано всередині транзакції
     */
    public boolean undo() {
        requireNoTransaction("undo");
        if (!journal.canUndo()) {
            return false;
        }
        Operation operation = journal.peekUndo();
        mutate("Undo " + operation.label(), Commit.UNDO, () -> applyAll(operation.inverse().edits()));
        return true;
    }

    /** Повторює останню скасовану операцію. Нова мутація робить повторення неможливим. */
    public boolean redo() {
        requireNoTransaction("redo");
        if (!journal.canRedo()) {
            return false;
        }
        Operation operation = journal.peekRedo();
        mutate("Redo " + operation.label(), Commit.REDO, () -> applyAll(operation.edits()));
        return true;
    }

    /**
     * Об'єднує все, що робить {@code action}, в одну операцію: один крок скасування, одна подія, значення
     * перераховуються разом (або раніше, якщо їх прочитати всередині). Виняток у {@code action} відкочує все.
     * Вкладена транзакція приєднується до зовнішньої.
     */
    public void transaction(String label, Runnable action) {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(action, "action");
        mutate(label, Commit.RECORD, action::run);
    }

    // ---- структурні операції (їх викликає Sheet)

    ChangeSet insert(Axis axis, String sheet, int at, int count) {
        return structural("Insert " + count + (axis == Axis.ROW ? " row(s) at " : " column(s) at ") + at,
                () -> StructuralEdits.insert(axis, sheet, at, count, inputs()), sheet);
    }

    ChangeSet delete(Axis axis, String sheet, int at, int count) {
        return structural("Delete " + count + (axis == Axis.ROW ? " row(s) at " : " column(s) at ") + at,
                () -> StructuralEdits.delete(axis, sheet, at, count, inputs()), sheet);
    }

    ChangeSet fill(String sheet, RangeAddress source, RangeAddress target) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(target, "target");
        return structural("Fill " + target, () -> StructuralEdits.fill(sheet, source, target, inputs()), sheet);
    }

    private ChangeSet structural(String label, Supplier<List<Edit>> plan, String sheet) {
        boolean top = tx == null;
        mutate(label, Commit.RECORD, () -> applyAll(plan.get()));
        return top ? lastCommitted : new ChangeSet(List.of());
    }

    /** Введений текст усіх непорожніх клітинок: те, з чого планують структурні зміни. */
    private Map<CellKey, String> inputs() {
        Map<CellKey, String> all = new LinkedHashMap<>();
        sheets.forEach((name, cells) -> cells.forEach((address, cell) -> all.put(new CellKey(name, address), cell.input)));
        return all;
    }

    // ---- читання

    CellView view(String sheet, CellAddress address) {
        if (tx != null) {
            flush(); // усередині транзакції значення можуть бути ще не перераховані
        }
        Cell cell = sheets.get(sheet).get(address);
        return cell == null ? new CellView("", EmptyValue.INSTANCE, false) : new CellView(cell.input, cell.value, cell.isFormula());
    }

    /** Усі непорожні клітинки аркуша, рядок за рядком. */
    Map<CellAddress, CellView> cells(String sheet) {
        if (tx != null) {
            flush();
        }
        List<CellAddress> addresses = new ArrayList<>(sheets.get(sheet).keySet());
        addresses.sort(Comparator.comparingInt(CellAddress::row).thenComparingInt(CellAddress::column));
        Map<CellAddress, CellView> result = new LinkedHashMap<>();
        for (CellAddress address : addresses) {
            Cell cell = sheets.get(sheet).get(address);
            result.put(address, new CellView(cell.input, cell.value, cell.isFormula()));
        }
        return result;
    }

    // ---- запис клітинки

    SetCellResult setCell(String sheet, CellAddress address, String input) {
        ParsedInput parsed = ParsedInput.classify(input, parser);
        if (parsed instanceof ParsedInput.Invalid invalid) {
            return new SetCellResult.Rejected(invalid.error());
        }
        CellKey key = new CellKey(sheet, address);
        boolean top = tx == null;
        mutate("Set " + key, Commit.RECORD, () -> apply(new Edit(key, inputOf(key), input)));
        return new SetCellResult.Accepted(top ? lastCommitted : new ChangeSet(List.of()));
    }

    // ---- ядро: транзакція, застосування змін, перерахунок, відкат

    private void mutate(String label, Commit commit, Runnable body) {
        boolean outermost = tx == null;
        if (outermost) {
            tx = new Transaction();
        }
        try {
            body.run();
            if (outermost) {
                finish(label, commit);
            }
        } catch (RuntimeException failure) {
            if (outermost) {
                rollback();
            }
            throw failure;
        } finally {
            if (outermost) {
                tx = null;
            }
        }
    }

    private void finish(String label, Commit commit) {
        flush();
        if (tx.failed) {
            throw new IllegalStateException("a failure inside the transaction was swallowed; changes are rolled back");
        }
        ChangeSet changes = coalesce();
        switch (commit) {
            case RECORD -> {
                Operation operation = Operation.of(label, tx.edits);
                if (!operation.isEmpty()) {
                    journal.record(operation);
                }
            }
            case UNDO -> journal.markUndone();
            case REDO -> journal.markRedone();
            case NONE -> { }
        }
        lastCommitted = changes;
        notifyListeners(changes);
    }

    private void applyAll(List<Edit> edits) {
        for (Edit edit : edits) {
            apply(edit);
        }
    }

    private void apply(Edit edit) {
        if (edit.isNoop()) {
            return;
        }
        tx.before.putIfAbsent(edit.cell(), valueOf(edit.cell()));
        tx.edits.add(edit);
        tx.pending.add(edit.cell());
        install(edit.cell(), edit.after());
    }

    /** Кладе вміст у клітинку й оновлює граф та використану область; значення лишається старим до перерахунку. */
    private void install(CellKey key, String input) {
        ParsedInput parsed = ParsedInput.classify(input, parser);
        Map<CellAddress, Cell> cells = sheets.get(key.sheet());
        UsedArea area = areas.get(key.sheet());
        Cell old = cells.get(key.address());
        switch (parsed) {
            case ParsedInput.Blank blank -> {
                if (old != null) {
                    cells.remove(key.address());
                    area.remove(key.address());
                }
                graph.removeFormula(key);
            }
            case ParsedInput.Constant constant -> {
                cells.put(key.address(), new Cell(input, null, constant.value()));
                graph.removeFormula(key);
                if (old == null) {
                    area.add(key.address());
                }
            }
            case ParsedInput.Formula formula -> {
                Value keep = old == null ? EmptyValue.INSTANCE : old.value;
                cells.put(key.address(), new Cell(input, formula.parsed().ast(), keep));
                graph.setFormula(key, DependencyExtractor.extract(formula.parsed().ast(), key.sheet()), formula.parsed().forceRecalc());
                if (old == null) {
                    area.add(key.address());
                }
            }
            case ParsedInput.Invalid invalid -> throw new IllegalStateException("stored input does not parse: " + input);
        }
    }

    private void flush() {
        if (tx.pending.isEmpty()) {
            return;
        }
        List<CellKey> seeds = new ArrayList<>(tx.pending);
        tx.pending.clear();
        try {
            recalculate(graph.plan(seeds));
        } catch (RuntimeException failure) {
            tx.failed = true;
            throw failure;
        }
    }

    private void recalculate(RecalcPlan plan) {
        for (RecalcPlan.Step step : plan.steps()) {
            Cell cell = sheets.get(step.cell().sheet()).get(step.cell().address());
            tx.before.putIfAbsent(step.cell(), cell.value);
            cell.value = step.cyclic()
                    ? new ErrorValue(ErrorCode.CIRCULAR)
                    : evaluator.evaluate(cell.formula, step.cell().address(), readerFor(step.cell().sheet()));
            if (trace != null) {
                trace.evaluated(step.cell(), step.cyclic());
            }
        }
    }

    /** Клітинки, значення яких після всієї мутації відрізняється від значення до неї, у порядку першого дотику. */
    private ChangeSet coalesce() {
        List<ChangeSet.Change> changes = new ArrayList<>();
        tx.before.forEach((key, before) -> {
            Value now = valueOf(key);
            if (!now.equals(before)) {
                changes.add(new ChangeSet.Change(key, before, now));
            }
        });
        return new ChangeSet(changes);
    }

    /** Повертає книгу до стану до мутації: вміст клітинок, граф, використану область і значення. */
    private void rollback() {
        for (int i = tx.edits.size() - 1; i >= 0; i--) {
            install(tx.edits.get(i).cell(), tx.edits.get(i).before());
        }
        tx.before.forEach((key, value) -> {
            Cell cell = sheets.get(key.sheet()).get(key.address());
            if (cell != null) {
                cell.value = value;
            }
        });
    }

    private void notifyListeners(ChangeSet changes) {
        if (changes.isEmpty()) {
            return;
        }
        for (ChangeListener listener : List.copyOf(listeners)) {
            try {
                listener.changed(changes);
            } catch (RuntimeException failure) {
                listenerFailures.accept(failure);
            }
        }
    }

    private String inputOf(CellKey key) {
        Cell cell = sheets.get(key.sheet()).get(key.address());
        return cell == null ? "" : cell.input;
    }

    private Value valueOf(CellKey key) {
        Cell cell = sheets.get(key.sheet()).get(key.address());
        return cell == null ? EmptyValue.INSTANCE : cell.value;
    }

    private void requireSheet(String name) {
        if (!sheets.containsKey(Objects.requireNonNull(name, "sheet"))) {
            throw new IllegalArgumentException("no such sheet: '" + name + "'");
        }
    }

    private void requireNoTransaction(String what) {
        if (tx != null) {
            throw new IllegalStateException(what + " is not allowed inside a transaction");
        }
    }

    // ---- доступ до даних для обчислювача

    private CellReader readerFor(String currentSheet) {
        reader.current = currentSheet;
        return reader;
    }

    /** Читає обчислені значення; аркуш {@code null} — поточний аркуш формули. */
    private final class Reader implements CellReader {

        String current;

        private String resolve(String sheet) {
            return sheet == null ? current : sheet;
        }

        @Override
        public boolean hasSheet(String sheet) {
            return sheet == null || sheets.containsKey(sheet);
        }

        @Override
        public Value read(String sheet, CellAddress address) {
            Cell cell = sheets.get(resolve(sheet)).get(address);
            return cell == null ? EmptyValue.INSTANCE : cell.value;
        }

        @Override
        public List<Value> read(String sheet, RangeAddress range) {
            Map<CellAddress, Cell> cells = sheets.get(resolve(sheet));
            List<Value> values = new ArrayList<>((int) Math.min(range.cellCount(), 1 << 16));
            for (int row = range.topLeft().row(); row <= range.bottomRight().row(); row++) {
                for (int column = range.topLeft().column(); column <= range.bottomRight().column(); column++) {
                    Cell cell = cells.get(new CellAddress(column, row));
                    values.add(cell == null ? EmptyValue.INSTANCE : cell.value);
                }
            }
            return values;
        }

        @Override
        public CellAddress extent(String sheet) {
            return areas.get(resolve(sheet)).extent();
        }
    }
}
