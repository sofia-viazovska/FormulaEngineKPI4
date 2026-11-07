package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.graph.CellKey;
import formulaengine.ref.CellAddress;
import formulaengine.value.EmptyValue;
import formulaengine.value.Value;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * P-07…P-09: після будь-якої послідовності мутацій інкрементний перерахунок збігається з наївним повним
 * перерахунком з нуля (оракул {@link NaiveBook}); набір змін у події — рівно клітинки, що змінили значення;
 * кожна клітинка перераховується не більше одного разу за мутацію.
 */
class IncrementalProperties {

    private static final List<String> SHEETS = List.of("S1", "S2");
    private static final List<String> LATE_SHEET = List.of("S3");

    /** Одна мутація: запис клітинки або додавання аркуша. */
    record Op(String sheet, String address, String input) {
        boolean addsSheet() {
            return address == null;
        }
    }

    @Provide
    Arbitrary<List<Op>> scenarios() {
        Arbitrary<String> sheet = Arbitraries.of("S1", "S1", "S2");
        Arbitrary<String> address = Arbitraries.of("A1", "A2", "A3", "B1", "B2", "B3", "C1", "C2", "C3", "D4");
        Arbitrary<Op> write = Combinators.combine(sheet, address, inputs()).as(Op::new);
        Arbitrary<Op> addSheet = Arbitraries.just(new Op("S3", null, ""));
        return Arbitraries.frequencyOf(
                net.jqwik.api.Tuple.of(24, write), net.jqwik.api.Tuple.of(1, addSheet)).list().ofMinSize(1).ofMaxSize(30);
    }

    static Arbitrary<String> inputs() {
        Arbitrary<String> refs = Arbitraries.of("[.A1]", "[.A2]", "[.B1]", "[.B2]", "[.C3]", "[.D4]", "[$S2.A1]", "[$S2.B2]",
                "[$S1.C1]", "[$S3.A1]");
        Arbitrary<String> ranges = Arbitraries.of("[.A1:.A3]", "[.A1:.C1]", "[.B1:.C3]", "[.A:.A]", "[.2:.2]", "[.A1:.D4]",
                "[$S2.A1:.B3]", "[$S3.A1:.A2]");
        Arbitrary<String> templates = Arbitraries.of(
                "=%R", "=%R+%R", "=%R*2-%R", "=SUM(%G)", "=SUM(%G;%R)", "=IF(%R>1;%R;%R)", "=IF(ISERROR(%R);0;%R)",
                "=SUMIF(%G;\">1\";%G)", "=SUMIF(%G;%R;%G)", "=VLOOKUP(%R;%G;2;FALSE())", "==%R+1", "=COUNT(%G)", "=MAX(%G;%R)",
                "=ISBLANK(%R)", "=LEFT(%R;2)", "=AVERAGE(%G)", "=1/0", "=AND(%G)", "=%R&%R", "=[#REF!]+1");
        Arbitrary<String> formulas = Combinators.combine(templates, refs.list().ofSize(3), ranges.list().ofSize(2))
                .as(IncrementalProperties::fill);
        Arbitrary<String> values = Arbitraries.of("1", "2", "3", "-4", "0", "text", "Apple", "apple", "10", "2.5", "");
        return Arbitraries.frequencyOf(net.jqwik.api.Tuple.of(3, formulas), net.jqwik.api.Tuple.of(2, values));
    }

    private static String fill(String template, List<String> refs, List<String> ranges) {
        StringBuilder out = new StringBuilder();
        int r = 0;
        int g = 0;
        for (int i = 0; i < template.length(); i++) {
            char c = template.charAt(i);
            if (c == '%' && i + 1 < template.length()) {
                char kind = template.charAt(++i);
                out.append(kind == 'R' ? refs.get(r++ % refs.size()) : ranges.get(g++ % ranges.size()));
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    @Property(tries = 1500)
    void incrementalRecalculationEqualsRecalculationFromScratch(@ForAll("scenarios") List<Op> scenario) {
        Workbook book = new Workbook();
        NaiveBook oracle = new NaiveBook();
        for (String name : SHEETS) {
            book.addSheet(name);
            oracle.addSheet(name);
        }
        List<CellKey> trace = new ArrayList<>();
        book.setTrace((cell, circular) -> trace.add(cell));
        Set<CellKey> touched = new HashSet<>();
        for (Op op : scenario) {
            Map<CellKey, Value> before = snapshot(book, touched);
            List<ChangeSet> events = new ArrayList<>();
            Runnable unsubscribe = book.subscribe(events::add);
            trace.clear();
            if (op.addsSheet()) {
                if (!book.hasSheet(op.sheet())) {
                    book.addSheet(op.sheet());
                    oracle.addSheet(op.sheet());
                }
            } else {
                SetCellResult result = book.sheet(op.sheet()).setCell(op.address(), op.input());
                assertThat(result.isAccepted()).isEqualTo(oracle.set(op.sheet(), op.address(), op.input()));
                if (result.isAccepted()) {
                    touched.add(new CellKey(op.sheet(), CellAddress.of(op.address())));
                }
            }
            unsubscribe.run();

            Map<CellKey, Value> expected = oracle.compute();
            Map<CellKey, Value> after = snapshot(book, touched);
            for (CellKey key : touched) {
                assertThat(after.get(key)).as("%s after %s", key, op).isEqualTo(expected.getOrDefault(key, EmptyValue.INSTANCE));
            }
            // подія: рівно ті клітинки, значення яких змінилось, з правильними «було» і «стало»
            Map<CellKey, Value[]> reported = new HashMap<>();
            events.forEach(e -> e.changes().forEach(c -> reported.put(c.cell(), new Value[] {c.before(), c.after()})));
            Set<CellKey> changed = new HashSet<>();
            for (CellKey key : after.keySet()) {
                if (!after.get(key).equals(before.getOrDefault(key, EmptyValue.INSTANCE))) {
                    changed.add(key);
                }
            }
            assertThat(reported.keySet()).as("події після %s", op).isEqualTo(changed);
            reported.forEach((key, pair) -> {
                assertThat(pair[0]).isEqualTo(before.getOrDefault(key, EmptyValue.INSTANCE));
                assertThat(pair[1]).isEqualTo(after.get(key));
            });
            assertThat(events.size()).isLessThanOrEqualTo(1);
            assertThat(new HashSet<>(trace)).as("кожна клітинка не більше одного разу").hasSameSizeAs(trace);
        }
    }

    private static Map<CellKey, Value> snapshot(Workbook book, Set<CellKey> keys) {
        Map<CellKey, Value> values = new HashMap<>();
        for (CellKey key : keys) {
            values.put(key, book.sheet(key.sheet()).getValue(key.address()));
        }
        return values;
    }
}
