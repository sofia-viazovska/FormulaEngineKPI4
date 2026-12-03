package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.ref.CellAddress;
import formulaengine.ref.CellRef;
import formulaengine.ref.RangeAddress;
import formulaengine.value.Value;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;

/**
 * P-10: після будь-якої послідовності операцій (запис, вставка/видалення рядків і колонок, автозаповнення,
 * транзакція) значення збігаються з наївним перерахунком з нуля, а повний undo і повний redo повертають
 * рівно ті стани (вміст і значення), що були побачені по дорозі.
 */
class HistoryProperties {

    private static final List<String> SHEETS = List.of("S1", "S2");

    /** Операція над книгою; {@code apply} може кинути IllegalArgumentException, тоді стан має лишитись як був. */
    interface Step {
        void apply(Workbook book);
    }

    record Described(String text, Step step) {
        @Override
        public String toString() {
            return text;
        }
    }

    @Provide
    Arbitrary<List<Described>> scenarios() {
        return operation().list().ofMinSize(1).ofMaxSize(25);
    }

    /** Одна випадкова операція над книгою; з неї складаються сценарії тут і в {@link VersionProperties}. */
    static Arbitrary<Described> operation() {
        Arbitrary<String> sheet = Arbitraries.of("S1", "S1", "S2");
        Arbitrary<String> address = Arbitraries.of("A1", "A2", "A3", "B1", "B2", "B3", "C1", "C2", "C3", "D4");
        Arbitrary<Integer> index = Arbitraries.integers().between(1, 5);
        Arbitrary<Integer> count = Arbitraries.integers().between(1, 2);
        Arbitrary<String> range = Arbitraries.of("A1", "A1:A2", "B1:C1", "A1:B2", "C3", "A2:A3", "D4:D5");
        Arbitrary<String> target = Arbitraries.of("A1:A5", "B1:D1", "A3:C4", "C1:C3", "B2", "A1:D4");

        Arbitrary<Described> write = Combinators.combine(sheet, address, IncrementalProperties.inputs())
                .as((s, a, in) -> new Described("set " + s + "!" + a + " = " + in,
                        book -> book.sheet(s).setCell(a, in)));
        Arbitrary<Described> insertRows = Combinators.combine(sheet, index, count)
                .as((s, i, c) -> new Described("insertRows " + s + " " + i + " " + c, book -> book.sheet(s).insertRows(i, c)));
        Arbitrary<Described> deleteRows = Combinators.combine(sheet, index, count)
                .as((s, i, c) -> new Described("deleteRows " + s + " " + i + " " + c, book -> book.sheet(s).deleteRows(i, c)));
        Arbitrary<Described> insertColumns = Combinators.combine(sheet, index, count)
                .as((s, i, c) -> new Described("insertColumns " + s + " " + i + " " + c,
                        book -> book.sheet(s).insertColumns(i, c)));
        Arbitrary<Described> deleteColumns = Combinators.combine(sheet, index, count)
                .as((s, i, c) -> new Described("deleteColumns " + s + " " + i + " " + c,
                        book -> book.sheet(s).deleteColumns(i, c)));
        Arbitrary<Described> fill = Combinators.combine(sheet, range, target)
                .as((s, r, t) -> new Described("fill " + s + " " + r + " -> " + t,
                        book -> book.sheet(s).fill(RangeAddress.of(r), RangeAddress.of(t))));
        Arbitrary<Described> group = Combinators.combine(sheet, address, IncrementalProperties.inputs(), IncrementalProperties.inputs())
                .as((s, a, one, two) -> new Described("transaction " + s + "!" + a + " = " + one + " / " + two,
                        book -> book.transaction("group", () -> {
                            book.sheet(s).setCell(a, one);
                            book.sheet(s).insertRows(2, 1);
                            book.sheet(s).setCell(a, two);
                        })));
        // Виклики під час зміни, що триває (DEV-26, DEV-28): аркуш, доданий транзакцією, що впала; запис зі слухача
        // перерахунку; вкладена транзакція, що впала, коли зовнішня ловить виняток. Після кожної з них стан має збігатися
        // з очікуваним контрактом, а книга — з перерахунком з нуля.
        Arbitrary<Described> failedSheetTransaction = Combinators.combine(sheet, address, IncrementalProperties.inputs())
                .as((s, a, in) -> new Described("transaction adds a sheet, writes " + s + "!" + a + " and fails", book -> {
                    List<String> sheetsBefore = book.sheetNames();
                    try {
                        book.transaction("import", () -> {
                            book.addSheet("Tmp");
                            book.sheet("Tmp").setCell("A1", "1");
                            book.sheet(s).setCell(a, in);
                            throw new IllegalArgumentException("import fails");
                        });
                    } finally {
                        assertThat(book.sheetNames()).as("відкат прибирає аркуш, доданий транзакцією").isEqualTo(sheetsBefore);
                    }
                }));
        Arbitrary<Described> traceWrite = Combinators.combine(sheet, address, IncrementalProperties.inputs(), IncrementalProperties.inputs())
                .as((s, a, in, other) -> new Described("trace listener writes " + s + "!" + a + " while " + a + " = " + in, book -> {
                    book.setTrace((cell, circular) -> {
                        IllegalStateException refused = org.assertj.core.api.Assertions.catchThrowableOfType(IllegalStateException.class,
                                () -> book.sheet(s).setCell("D5", other));
                        assertThat(refused).as("запис зі слухача перерахунку відхиляється").isNotNull();
                    });
                    try {
                        book.sheet(s).setCell(a, in);
                    } finally {
                        book.setTrace(null);
                    }
                }));
        Arbitrary<Described> failedNestedTransaction = Combinators.combine(sheet, address, IncrementalProperties.inputs())
                .as((s, a, in) -> new Described("outer transaction survives a failed nested one at " + s + "!" + a, book -> {
                    Map<CellRef, CellView> before = snapshot(book);
                    try {
                        book.transaction("outer", () -> {
                            book.sheet(s).setCell(a, in);
                            try {
                                book.transaction("inner", () -> {
                                    book.sheet(s).setCell("D5", "9");
                                    throw new IllegalArgumentException("inner fails");
                                });
                            } catch (IllegalArgumentException caught) {
                                // зовнішня дія ловить збій і йде далі: транзакція все одно впаде
                            }
                        });
                        throw new AssertionError("зовнішня транзакція мала впасти");
                    } catch (IllegalStateException expected) {
                        assertThat(snapshot(book)).as("збій вкладеної транзакції відкочує й зовнішню").isEqualTo(before);
                    }
                }));
        Arbitrary<Described> oversize = sheet.map(s -> new Described("insertRows beyond grid " + s,
                book -> book.sheet(s).insertRows(1_048_577, 1)));
        return Arbitraries.frequencyOf(
                Tuple.of(10, write), Tuple.of(2, insertRows), Tuple.of(2, deleteRows), Tuple.of(2, insertColumns),
                Tuple.of(2, deleteColumns), Tuple.of(3, fill), Tuple.of(2, group), Tuple.of(1, oversize), Tuple.of(1, failedSheetTransaction),
                Tuple.of(1, traceWrite), Tuple.of(1, failedNestedTransaction));
    }

    private static final java.util.regex.Pattern WHOLE_LINE =
            java.util.regex.Pattern.compile("\\[\\.(\\$?\\d+:\\.\\$?\\d+|\\$?[A-Z]+:\\.\\$?[A-Z]+)\\]");

    static Workbook newBook() {
        Workbook book = new Workbook();
        SHEETS.forEach(book::addSheet);
        return book;
    }

    /** Вміст і значення всіх непорожніх клітинок усіх аркушів. */
    static Map<CellRef, CellView> snapshot(Workbook book) {
        Map<CellRef, CellView> state = new LinkedHashMap<>();
        for (String sheet : SHEETS) {
            book.cells(sheet).forEach((address, view) -> state.put(new CellRef(sheet, address), view));
        }
        return state;
    }

    static void assertMatchesFromScratch(Workbook book, String context) {
        NaiveBook oracle = new NaiveBook();
        SHEETS.forEach(oracle::addSheet);
        Map<CellRef, CellView> state = snapshot(book);
        state.forEach((key, view) -> assertThat(oracle.set(key.sheet(), key.address().toString(), view.input()))
                .as("вміст %s має розбиратись: %s", key, view.input()).isTrue());
        Map<CellRef, Value> expected = oracle.compute();
        assertThat(state.keySet()).as("непорожні клітинки після %s", context).isEqualTo(expected.keySet());
        state.forEach((key, view) -> assertThat(view.value()).as("%s після %s", key, context).isEqualTo(expected.get(key)));
    }

    private static boolean usesSumShape(String input) {
        return input.contains("SUMIF") || input.contains("AVERAGEIF");
    }

    /**
     * SUMIF/AVERAGEIF, чий діапазон умови — вираз: область сум приймає його форму, яка залежить від гілки IF, тож
     * вставка, що її перетинає, законно змінює результат (DEV-31; найменший приклад — {@code sumIfWhoseReshapedAreaIs...}
     * у StructuralTest).
     */
    private static boolean hasExpressionCriteria(String input) {
        return EXPRESSION_CRITERIA.matcher(input).find();
    }

    private static final java.util.regex.Pattern EXPRESSION_CRITERIA =
            java.util.regex.Pattern.compile("(SUMIF|AVERAGEIF)\\(\\s*IF\\(");

    /** Чи є у формулі виклик SUMIF/AVERAGEIF із трьома аргументами (рахуємо «;» на глибині виклику поза текстом у лапках). */
    static boolean hasExplicitSumRange(String input) {
        for (String name : new String[] {"SUMIF(", "AVERAGEIF("}) {
            int from = 0;
            while (true) {
                int start = input.indexOf(name, from);
                if (start < 0) {
                    break;
                }
                int depth = 1;
                int separators = 0;
                boolean quoted = false;
                for (int i = start + name.length(); i < input.length() && depth > 0; i++) {
                    char c = input.charAt(i);
                    if (c == '"') {
                        quoted = !quoted;
                    } else if (!quoted && c == '(') {
                        depth++;
                    } else if (!quoted && c == ')') {
                        depth--;
                    } else if (!quoted && c == ';' && depth == 1) {
                        separators++;
                    }
                }
                if (separators >= 2) {
                    return true;
                }
                from = start + name.length();
            }
        }
        return false;
    }

    /** INDEX і MATCH повертають позицію чи беруть клітинку за позицією; COUNTIF з умовою на порожнє рахує порожні клітинки. */
    private static boolean dependsOnPositionOrBlanks(String input) {
        return input.contains("INDEX") || input.contains("MATCH")
                || input.contains("COUNTIF") && (input.contains("\"<>") || input.contains("\"\"") || input.contains("\"=\""));
    }

    @Property(tries = 1000)
    void valuesMatchRecalculationFromScratchAndUndoRedoRestoreEveryState(@ForAll("scenarios") List<Described> scenario) {
        Workbook book = newBook();
        List<Map<CellRef, CellView>> states = new ArrayList<>();
        states.add(snapshot(book));
        for (Described op : scenario) {
            int steps = book.history().size();
            Map<CellRef, CellView> before = snapshot(book);
            try {
                op.step().apply(book);
            } catch (IllegalArgumentException rejected) {
                assertThat(snapshot(book)).as("відхилена операція %s нічого не змінює", op).isEqualTo(before);
                assertThat(book.history()).hasSize(steps);
            }
            assertMatchesFromScratch(book, op.text());
            assertThat(book.history().size()).isBetween(steps, steps + 1);
            if (book.history().size() == steps + 1) {
                states.add(snapshot(book));
            } else {
                assertThat(snapshot(book)).as("операція без запису в журнал %s", op).isEqualTo(before);
            }
        }
        int last = states.size() - 1;
        assertThat(snapshot(book)).isEqualTo(states.get(last));
        for (int i = last - 1; i >= 0; i--) {
            assertThat(book.undo()).isTrue();
            assertThat(snapshot(book)).as("після undo до кроку %d", i).isEqualTo(states.get(i));
            assertMatchesFromScratch(book, "undo до кроку " + i);
        }
        assertThat(book.canUndo()).isFalse();
        assertThat(book.undo()).isFalse();
        for (int i = 1; i <= last; i++) {
            assertThat(book.redo()).isTrue();
            assertThat(snapshot(book)).as("після redo до кроку %d", i).isEqualTo(states.get(i));
        }
        assertThat(book.canRedo()).isFalse();
        assertThat(book.redo()).isFalse();
    }

    /** Один крок journal-а відповідає одному запису в історії: кількість кроків дорівнює кількості станів. */
    @Property(tries = 300)
    void historyHasExactlyOneEntryPerEffectiveOperation(@ForAll("scenarios") List<Described> scenario) {
        Workbook book = newBook();
        int effective = 0;
        for (Described op : scenario) {
            Map<CellRef, CellView> before = snapshot(book);
            try {
                op.step().apply(book);
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            Map<CellRef, CellView> after = snapshot(book);
            Map<CellRef, String> inputsBefore = new LinkedHashMap<>();
            before.forEach((k, v) -> inputsBefore.put(k, v.input()));
            Map<CellRef, String> inputsAfter = new LinkedHashMap<>();
            after.forEach((k, v) -> inputsAfter.put(k, v.input()));
            if (!inputsBefore.equals(inputsAfter)) {
                effective++;
            }
        }
        assertThat(book.history()).hasSize(effective);
    }


    /**
     * DEV-31, DEV-50: винятки з цього відношення описані у відхиленнях.
     * P-11 (метаморфне): вставка рядків чи колонок не змінює значень — кожна непорожня клітинка просто опиняється
     * на зсунутому місці зі старим значенням, а порожні рядки нічого не додають.
     */
    @Property(tries = 1500)
    void insertingBlankLinesPreservesEveryValue(
            @ForAll("scenarios") List<Described> scenario,
            @ForAll @net.jqwik.api.constraints.IntRange(min = 1, max = 6) int at,
            @ForAll @net.jqwik.api.constraints.IntRange(min = 1, max = 3) int count,
            @ForAll boolean rows) {
        Workbook book = newBook();
        for (Described op : scenario) {
            try {
                op.step().apply(book);
            } catch (IllegalArgumentException ignored) {
                // відхилена операція не змінює книгу
            }
        }
        Map<CellRef, CellView> before = snapshot(book);
        // Виняток із відношення (DEV-23): область сум SUMIF має форму першого аргумента. Коли діапазони лежать на різних
        // аркушах, вставка розтягує лише один з них, тож розтягнуту область формула вже не «бачить» так само.
        net.jqwik.api.Assume.that(before.values().stream().noneMatch(
                view -> usesSumShape(view.input()) && view.input().contains("[$")));
        // Те саме для цілої стрічки чи колонки як першого аргумента: її початок (колонка A чи рядок 1) лишається на місці,
        // а область сум зсувається разом із вставкою, тож пари «умова — сума» розходяться (DEV-31).
        net.jqwik.api.Assume.that(before.values().stream().noneMatch(
                view -> usesSumShape(view.input()) && WHOLE_LINE.matcher(view.input()).find()));
        net.jqwik.api.Assume.that(before.values().stream().noneMatch(
                view -> usesSumShape(view.input()) && hasExpressionCriteria(view.input())));
        // SUMIF/AVERAGEIF із явною областю сум: ефективна область сум — це область з кута третього аргумента, але у формі
        // діапазону умови (DEV-23). Вставка всередині області умови змінює її форму, а область сум залишається на місці,
        // тож формула законно читає інші клітинки (LibreOffice робить так само). Без третього аргумента відношення діє.
        net.jqwik.api.Assume.that(before.values().stream().noneMatch(view -> hasExplicitSumRange(view.input())));
        // Функції, чий результат — позиція в діапазоні або кількість порожніх клітинок, вставка порожніх рядків змінює
        // за означенням (DEV-50).
        net.jqwik.api.Assume.that(before.values().stream().noneMatch(view -> dependsOnPositionOrBlanks(view.input())));
        Sheet target = book.sheet("S1");
        if (rows) {
            target.insertRows(at, count);
        } else {
            target.insertColumns(at, count);
        }
        Map<CellRef, CellView> after = snapshot(book);
        Map<CellRef, formulaengine.value.Value> expected = new LinkedHashMap<>();
        before.forEach((key, view) -> {
            CellAddress address = key.address();
            if (key.sheet().equals("S1")) {
                int column = address.column() + (!rows && address.column() >= at ? count : 0);
                int row = address.row() + (rows && address.row() >= at ? count : 0);
                address = new CellAddress(column, row);
            }
            expected.put(new CellRef(key.sheet(), address), view.value());
        });
        Map<CellRef, formulaengine.value.Value> actual = new LinkedHashMap<>();
        after.forEach((key, view) -> actual.put(key, view.value()));
        assertThat(actual).isEqualTo(expected);
    }
}
