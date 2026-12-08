package formulaengine.workbook;

import formulaengine.eval.CellReader;
import formulaengine.eval.Evaluator;
import formulaengine.eval.FormulaEvaluator;
import formulaengine.graph.DependencyExtractor;
import formulaengine.graph.DependencyGraph;
import formulaengine.graph.RecalcPlan;
import formulaengine.journal.Edit;
import formulaengine.journal.Journal;
import formulaengine.journal.Operation;
import formulaengine.parser.FormulaLimits;
import formulaengine.parser.OpenFormulaParser;
import formulaengine.persist.AtomicFile;
import formulaengine.persist.SnapshotFormatException;
import formulaengine.persist.WorkbookCodec;
import formulaengine.ref.CellAddress;
import formulaengine.ref.CellRef;
import formulaengine.ref.RangeAddress;
import formulaengine.structure.Axis;
import formulaengine.structure.FormulaTooLongException;
import formulaengine.structure.StructuralEdits;
import formulaengine.value.EmptyValue;
import formulaengine.value.ErrorCode;
import formulaengine.value.ErrorValue;
import formulaengine.value.Value;
import formulaengine.version.VersionStore;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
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
    /** Покоління кожного аркуша: дескриптор {@link Sheet} працює, лише поки його маркер — поточний для імені (DEV-26). */
    private final Map<String, Object> sheetTokens = new HashMap<>();
    private final Map<String, UsedArea> areas = new HashMap<>();
    private final DependencyGraph graph = new DependencyGraph();
    private final OpenFormulaParser parser = new OpenFormulaParser();
    private final Evaluator evaluator;
    private final Journal journal = new Journal();
    private final List<ChangeListener> listeners = new ArrayList<>();
    private final Reader reader = new Reader();
    private TraceListener trace;
    private static final System.Logger LOG = System.getLogger(Workbook.class.getName());
    private Consumer<RuntimeException> listenerFailures = failure -> LOG.log(System.Logger.Level.WARNING,
            "a change listener threw an exception (set a handler with setListenerFailureHandler to receive it)", failure);
    private Transaction tx;
    private final ArrayDeque<ChangeSet> outbox = new ArrayDeque<>();
    private boolean recalculating;
    private boolean notifying;
    private final Versions versions;

    /** Скільки змін у дельтах версій допустимо після повного знімка, перш ніж зробити новий. */
    public static final int DEFAULT_SNAPSHOT_THRESHOLD = 200;

    public Workbook() {
        this(new FormulaEvaluator());
    }

    /** Окремий обчислювач потрібен тестам: підставити збійний і перевірити відкат. Не частина публічного API. */
    Workbook(Evaluator evaluator) {
        this(evaluator, DEFAULT_SNAPSHOT_THRESHOLD);
    }

    /** @param snapshotThreshold поріг для сховища версій; тести беруть малий, щоб ланцюги дельт були довгими й короткими */
    Workbook(Evaluator evaluator, int snapshotThreshold) {
        this.evaluator = Objects.requireNonNull(evaluator, "evaluator");
        this.versions = new Versions(this, new VersionStore(snapshotThreshold));
    }

    public Versions versions() {
        return versions;
    }

    /** Застосовує зміни, обчислені як різниця до версії, однією операцією журналу. */
    void applyRestore(String label, List<Edit> edits) {
        mutate(label, Commit.RECORD, () -> applyAll(edits));
    }

    // ---- збереження й завантаження

    /**
     * Записує книгу (аркуші, введений текст клітинок, версії) у потік як JSON у UTF-8. Журнал скасування не зберігається.
     * Потік не закривається.
     *
     * @throws IllegalStateException викликано всередині транзакції
     */
    public void save(OutputStream out) throws IOException {
        Objects.requireNonNull(out, "out");
        requireNoTransaction("save");
        String json = WorkbookCodec.encode(sheetNames(), inputs(), versions.store().entries());
        out.write(json.getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    /**
     * Записує книгу у файл атомарно: спершу у тимчасовий файл поруч, потім підміна цілі. Збій у будь-який момент
     * лишає попередній вміст файлу цілим.
     *
     * @throws IllegalStateException викликано всередині транзакції
     */
    public void saveToFile(Path file) throws IOException {
        Objects.requireNonNull(file, "file");
        requireNoTransaction("save");
        AtomicFile.write(file, out -> save(out));
    }

    /** Читає книгу з файлу, записаного {@link #saveToFile(Path)}; див. {@link #load(InputStream)}. */
    public static Workbook loadFromFile(Path file) throws IOException {
        Objects.requireNonNull(file, "file");
        try (InputStream in = Files.newInputStream(file)) {
            return load(in);
        }
    }

    /**
     * Читає книгу, записану {@link #save}: значення обчислюються заново, журнал скасування порожній, версії відновлені.
     * Потік не закривається.
     *
     * @throws SnapshotFormatException файл зіпсований; частково завантаженої книги не буває
     */
    public static Workbook load(InputStream in) throws IOException {
        Objects.requireNonNull(in, "in");
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(in.readAllBytes())).toString();
        } catch (CharacterCodingException bad) {
            throw new SnapshotFormatException(SnapshotFormatException.Kind.MALFORMED_JSON, -1, "the file is not valid UTF-8");
        }
        WorkbookCodec.Data data = WorkbookCodec.decode(text, DEFAULT_SNAPSHOT_THRESHOLD);
        OpenFormulaParser checker = new OpenFormulaParser();
        for (String input : data.cells().values()) {
            requireParsable(input, checker);
        }
        for (VersionStore.Entry entry : data.versions().entries()) {
            entry.cells().values().forEach(input -> requireParsable(input, checker));
            for (Edit change : entry.changes()) {
                // before дорівнює тексту з попередньої версії, який уже перевірено; перевіряємо лише after
                requireParsable(change.after(), checker);
            }
        }
        Workbook book = new Workbook();
        data.sheets().forEach(book::addSheet);
        List<Edit> edits = new ArrayList<>();
        data.cells().forEach((key, input) -> edits.add(new Edit(key, "", input)));
        book.mutate("Load", Commit.NONE, () -> book.applyAll(edits));
        book.versions.adopt(data.versions());
        return book;
    }

    private static void requireParsable(String input, OpenFormulaParser checker) {
        if (ParsedInput.classify(input, checker) instanceof ParsedInput.Invalid invalid) {
            throw new SnapshotFormatException(SnapshotFormatException.Kind.INVALID_CONTENT, -1,
                    "a stored formula does not parse: " + input + " (" + invalid.error().message() + ")");
        }
    }

    /** Стан поточної мутації: що змінено, які значення були до неї і що ще треба перерахувати. */
    private static final class Transaction {
        final List<Edit> edits = new ArrayList<>();
        final Map<CellRef, Value> before = new LinkedHashMap<>();
        final Set<CellRef> pending = new LinkedHashSet<>();
        final List<String> addedSheets = new ArrayList<>();
        boolean failed;
    }

    /**
     * Фаза книги. {@code IDLE}: нічого не триває. {@code MUTATING}: триває транзакція. {@code RECALCULATING}: у зміні
     * йде перерахунок, під час якого працює {@link TraceListener}. {@code NOTIFYING}: транзакцію закрито, слухачі
     * отримують події; їхні виклики — звичайні самостійні зміни.
     */
    private enum Phase { IDLE, MUTATING, RECALCULATING, NOTIFYING }

    /** Види викликів, для яких таблиця {@link #policy} каже, що робити в кожній фазі. */
    private enum Call { WRITE, HISTORY }

    /** Що робить виклик у фазі: виконується сам, приєднується до зміни, що триває, або відхиляється. */
    private enum Policy { RUN, JOIN, REFUSE }

    private Phase phase() {
        if (recalculating) {
            return Phase.RECALCULATING;
        }
        if (tx != null) {
            return Phase.MUTATING;
        }
        return notifying ? Phase.NOTIFYING : Phase.IDLE;
    }

    /**
     * Єдина таблиця дозволів (DEV-26, DEV-28). Запис (клітинка, структурна правка, транзакція, аркуш, відновлення версії):
     * сам виконується у фазах IDLE і NOTIFYING, приєднується до транзакції у MUTATING і відхиляється під час
     * перерахунку. Історія й збереження (undo, redo, save, збереження версії): виконуються у IDLE і NOTIFYING і
     * відхиляються всередині зміни. Читання дозволене завжди; під час перерахунку воно бачить ще не перераховані значення.
     */
    private Policy policy(Call call) {
        return switch (phase()) {
            case IDLE, NOTIFYING -> Policy.RUN;
            case MUTATING -> call == Call.WRITE ? Policy.JOIN : Policy.REFUSE;
            case RECALCULATING -> Policy.REFUSE;
        };
    }

    private void refuse(String what) {
        throw new IllegalStateException(what + " is not allowed " + (phase() == Phase.RECALCULATING
                ? "while the workbook is recalculating (a trace listener may only read)" : "inside a transaction"));
    }

    /** Що робити з журналом, коли мутація вдалась. */
    private enum Commit { RECORD, UNDO, REDO, NONE }

    // ---- аркуші

    /**
     * Додає аркуш. Формули, що посилались на цю назву, до цього давали {@code #REF!} і тепер перераховуються.
     * Додавання аркуша не входить у журнал: скасувати його не можна. Якщо транзакцію, що додала аркуш, відкочено,
     * аркуш зникає разом з її змінами (DEV-26).
     *
     * Дескриптор {@link Sheet} аркуша, що зник після відкоту, лишається об'єктом, але кожен його виклик (крім
     * {@link Sheet#name()}) кидає {@link IllegalArgumentException} («no such sheet»), так само як {@link #sheet(String)}
     * для невідомого імені, і після того, як те саме ім'я отримав інший аркуш: дескриптор прив'язаний до аркуша, а не до імені.
     *
     * @throws IllegalArgumentException порожнє або вже зайняте ім'я
     */
    public Sheet addSheet(String name) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty() || sheets.containsKey(name)) {
            throw new IllegalArgumentException("invalid or duplicate sheet name: '" + name + "'");
        }
        Object token = new Object();
        mutate("Add sheet " + name, Commit.NONE, () -> {
            sheets.put(name, new HashMap<>());
            sheetTokens.put(name, token);
            areas.put(name, new UsedArea());
            tx.addedSheets.add(name);
            tx.pending.addAll(graph.formulasReferencingSheet(name));
        });
        return new Sheet(this, name, token);
    }

    public Sheet sheet(String name) {
        requireSheet(name);
        return new Sheet(this, name, sheetTokens.get(name));
    }

    /** Єдина перевірка наявності аркуша для операцій через {@link Sheet}: дескриптор указує на аркуш, що існує зараз: ім'я, яке після відкоту зайняв інший аркуш, його не оживляє. */
    void requireCurrent(String name, Object token) {
        if (sheetTokens.get(name) != token) {
            throw new IllegalArgumentException("no such sheet: '" + name + "'");
        }
    }

    public boolean hasSheet(String name) {
        return sheets.containsKey(name);
    }

    public List<String> sheetNames() {
        return List.copyOf(sheets.keySet());
    }

    // ---- підписка

    /**
     * Підписує слухача змін. Виняток слухача не зупиняє мутацію й інших слухачів: його отримує обробник із
     * {@link #setListenerFailureHandler}, а за його відсутності — журнал (WARNING).
     *
     * Кожен виклик створює окрему підписку, навіть для того самого об'єкта слухача: його буде викликано стільки разів, скільки
     * разів його підписано.
     *
     * @return дія, що скасовує саме цю підписку; повторний виклик нічого не робить і не зачіпає інших підписок
     */
    public Runnable subscribe(ChangeListener listener) {
        Objects.requireNonNull(listener, "listener");
        ChangeListener subscription = listener::changed; // власний запис на кожну підписку: рівність слухачів не береться до уваги
        listeners.add(subscription);
        return () -> listeners.remove(subscription);
    }

    /** Підключає діагностику порядку обчислення (або {@code null}, щоб вимкнути). Див. {@link TraceListener}. */
    public void setTrace(TraceListener trace) {
        this.trace = trace;
    }

    /**
     * Куди передати виняток, що його кинув слухач. Мутація вже виконана, тому він не повертається викликачу. Без
     * обробника виняток не губиться: його записує {@link System.Logger} книги з рівнем WARNING.
     */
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
     *
     * @return зафіксовані зміни; для вкладеної транзакції порожні — їх зафіксує зовнішня
     */
    public ChangeSet transaction(String label, Runnable action) {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(action, "action");
        return mutate(label, Commit.RECORD, action::run);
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
        return mutate(label, Commit.RECORD, () -> applyAll(requireStorable(plan.get())));
    }

    /**
     * Переписана формула має лишатися в межах розбору: інакше її не можна було б ні перечитати, ні завантажити (DEV-06).
     * Ліміт стосується лише формул (текст, що починається з «=», як у {@code ParsedInput}); простий текст довільної довжини
     * структурна правка лише переносить, не переписуючи.
     */
    private static List<Edit> requireStorable(List<Edit> edits) {
        for (Edit edit : edits) {
            if (edit.after().startsWith("=") && FormulaLimits.length(edit.after()) > FormulaLimits.MAX_FORMULA_LENGTH) {
                throw new FormulaTooLongException("the edit would rewrite " + edit.cell() + " to " + FormulaLimits.length(edit.after())
                        + " characters, over the limit of " + FormulaLimits.MAX_FORMULA_LENGTH);
            }
        }
        return edits;
    }

    /** Введений текст усіх непорожніх клітинок: те, з чого планують структурні зміни. */
    Map<CellRef, String> inputs() {
        Map<CellRef, String> all = new LinkedHashMap<>();
        sheets.forEach((name, cells) -> cells.forEach((address, cell) -> all.put(new CellRef(name, address), cell.input)));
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
        CellRef key = new CellRef(sheet, address);
        boolean inside = tx != null;
        ChangeSet changes = mutate("Set " + key, Commit.RECORD, () -> apply(new Edit(key, inputOf(key), input)));
        return inside ? new SetCellResult.Deferred() : new SetCellResult.Accepted(changes);
    }

    // ---- ядро: транзакція, застосування змін, перерахунок, відкат

    /**
     * Виконує мутацію й повертає зафіксовані зміни (порожні для вкладеної: їх зафіксує зовнішня).
     * Життєвий цикл явний: стан {@code tx != null} — це лише «мутація триває»; слухачі отримують подію вже після
     * того, як транзакцію закрито, тож їхні виклики {@code setCell}, {@code undo} тощо — звичайні самостійні мутації.
     * Відкат виконується, доки коміт не завершено, — для будь-якого збою, не лише для {@link RuntimeException}.
     */
    private ChangeSet mutate(String label, Commit commit, Runnable body) {
        if (policy(Call.WRITE) == Policy.REFUSE) {
            refuse(label);
        }
        if (tx != null) {
            try {
                body.run();
            } catch (RuntimeException | Error failure) {
                tx.failed = true; // збій вкладеної частини валить зовнішню транзакцію: вона відкотиться й кине виняток (DEV-26)
                throw failure;
            }
            return new ChangeSet(List.of());
        }
        tx = new Transaction();
        ChangeSet changes;
        boolean committed = false;
        try {
            body.run();
            changes = finish(label, commit);
            committed = true;
        } finally {
            try {
                if (!committed) {
                    rollback();
                }
            } finally {
                tx = null;
            }
        }
        deliver(changes);
        return changes;
    }

    private ChangeSet finish(String label, Commit commit) {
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
        return changes;
    }

    private void applyAll(List<Edit> edits) {
        for (Edit edit : edits) {
            apply(edit);
        }
    }

    private void apply(Edit edit) {
        tx.before.putIfAbsent(edit.cell(), valueOf(edit.cell()));
        tx.edits.add(edit);
        tx.pending.add(edit.cell());
        install(edit.cell(), edit.after());
    }

    /** Кладе вміст у клітинку й оновлює граф та використану область; значення лишається старим до перерахунку. */
    private void install(CellRef key, String input) {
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
                cells.put(key.address(), new Cell(input, formula.formula().ast(), keep));
                graph.setFormula(key, DependencyExtractor.extract(formula.formula().ast(), key.sheet()), formula.formula().forceRecalc());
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
        List<CellRef> seeds = new ArrayList<>(tx.pending);
        tx.pending.clear();
        try {
            recalculate(graph.plan(seeds));
        } catch (RuntimeException | Error failure) {
            tx.failed = true;
            throw failure;
        }
    }

    private void recalculate(RecalcPlan plan) {
        recalculating = true;
        try {
            evaluate(plan);
        } finally {
            recalculating = false;
        }
    }

    private void evaluate(RecalcPlan plan) {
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
        for (int i = tx.addedSheets.size() - 1; i >= 0; i--) {
            sheets.remove(tx.addedSheets.get(i));
            sheetTokens.remove(tx.addedSheets.get(i));
            areas.remove(tx.addedSheets.get(i));
        }
    }

    /**
     * Роздає подію слухачам. Мутація слухача породжує нову подію: вона стає в чергу й іде після поточної, тож кожен
     * слухач бачить події в порядку фіксації, а рекурсії вглиб немає.
     */
    private void deliver(ChangeSet changes) {
        if (changes.isEmpty()) {
            return;
        }
        outbox.add(changes);
        if (notifying) {
            return;
        }
        notifying = true;
        try {
            while (!outbox.isEmpty()) {
                ChangeSet next = outbox.poll();
                RuntimeException handlerFailure = null;
                for (ChangeListener listener : List.copyOf(listeners)) {
                    try {
                        listener.changed(next);
                    } catch (RuntimeException failure) {
                        try {
                            listenerFailures.accept(failure);
                        } catch (RuntimeException fromHandler) {
                            // обробник збоїв теж кинув: решта слухачів усе одно отримує цю подію (DEV-28), виняток іде викликачу після неї
                            if (handlerFailure == null) {
                                handlerFailure = fromHandler;
                            } else if (fromHandler != handlerFailure) { // той самий екземпляр не можна придушити самим собою
                                handlerFailure.addSuppressed(fromHandler);
                            }
                        }
                    }
                }
                if (handlerFailure != null) {
                    throw handlerFailure; // події, що стоять у черзі, відкидаються (finally)
                }
            }
        } finally {
            notifying = false;
            outbox.clear();
        }
    }

    private String inputOf(CellRef key) {
        Cell cell = sheets.get(key.sheet()).get(key.address());
        return cell == null ? "" : cell.input;
    }

    private Value valueOf(CellRef key) {
        Cell cell = sheets.get(key.sheet()).get(key.address());
        return cell == null ? EmptyValue.INSTANCE : cell.value;
    }

    private void requireSheet(String name) {
        if (!sheets.containsKey(Objects.requireNonNull(name, "sheet"))) {
            throw new IllegalArgumentException("no such sheet: '" + name + "'");
        }
    }

    /** Виклики історії й збереження: дозволені лише поза зміною, що триває (таблиця {@link #policy}). */
    void requireNoTransaction(String what) {
        if (policy(Call.HISTORY) == Policy.REFUSE) {
            refuse(what);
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
            if (range.cellCount() > CellReader.MAX_RANGE_CELLS) {
                throw new formulaengine.eval.RangeTooLargeException(range.cellCount());
            }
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
