package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.eval.CellReader;
import formulaengine.eval.Evaluator;
import formulaengine.eval.FormulaEvaluator;
import formulaengine.graph.Dependency;
import formulaengine.graph.DependencyExtractor;
import formulaengine.parser.Ast;
import formulaengine.ref.CellAddress;
import formulaengine.ref.CellRef;
import formulaengine.ref.RangeAddress;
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
                "[$S2.A1:.B3]", "[$S3.A1:.A2]", "[.Z1:.Z3]", "[$S2.F1:.F2]");
        Arbitrary<String> templates = Arbitraries.of(
                "=%R", "=%R+%R", "=%R*2-%R", "=SUM(%G)", "=SUM(%G;%R)", "=IF(%R>1;%R;%R)", "=IF(ISERROR(%R);0;%R)",
                "=SUMIF(%G;\">1\";%G)", "=SUMIF(%G;%R;%G)", "=VLOOKUP(%R;%G;2;FALSE())", "==%R+1", "=COUNT(%G)", "=MAX(%G;%R)",
                "=SUMIF(%G;\"<>1\";%G)", "=SUMIF(%G;\"<>x\";%R)", "=SUMIF(IF(%R>1;%G;%G);%R;%R)", "=SUMIF(%G;%R;IF(%R>1;%R;%R))",
                "=MAX(%G;%R;%R)", "=SUM(%R;2;%G)", "=MIN(%R;%R;%G)", "= %R  +  1", "=sum( %G ;%R)", "=if(%R>1;  %R;%R)", "=ISBLANK(%R)", "=LEFT(%R;2)", "=AVERAGE(%G)", "=1/0", "=AND(%G)", "=%R&%R", "=[#REF!]+1",
                "=COUNTIF(%G;\">1\")", "=COUNTIF(%G;\"<>1\")", "=AVERAGEIF(%G;\">1\";%G)", "=AVERAGEIF(%G;%R)", "=INDEX(%G;%R;%R)", "=INDEX(%G;2)",
                "=MATCH(%R;%G)", "=MATCH(%R;%G;0)", "=MATCH(%R;%G;-1)", "=RIGHT(%R;2)", "=MID(%R;2;%R)", "=UPPER(%R)", "=LOWER(%R&%R)");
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

    /** Запам'ятовує, що саме формула прочитала під час останнього обчислення. */
    private static final class RecordingEvaluator implements Evaluator {

        private final FormulaEvaluator delegate = new FormulaEvaluator();
        Ast lastAst;
        final List<Dependency> reads = new ArrayList<>();
        final List<CellRef> violations = new ArrayList<>();

        @Override
        public Value evaluate(Ast ast, CellAddress origin, CellReader cells) {
            lastAst = ast;
            reads.clear();
            return delegate.evaluate(ast, origin, new CellReader() {
                @Override
                public boolean hasSheet(String sheet) {
                    return cells.hasSheet(sheet);
                }

                @Override
                public Value read(String sheet, CellAddress address) {
                    reads.add(new Dependency(sheet == null ? "" : sheet, new RangeAddress(address, address)));
                    return cells.read(sheet, address);
                }

                @Override
                public List<Value> read(String sheet, RangeAddress range) {
                    reads.add(new Dependency(sheet == null ? "" : sheet, range));
                    return cells.read(sheet, range);
                }

                @Override
                public CellAddress extent(String sheet) {
                    return cells.extent(sheet);
                }
            });
        }

        /** Кожна прочитана клітинка має лежати в залежностях формули, інакше її зміна не викличе перерахунку. */
        void checkReadsAreDeclared(CellRef cell) {
            List<Dependency> declared = DependencyExtractor.extract(lastAst, cell.sheet());
            for (Dependency read : reads) {
                String sheet = read.sheet().isEmpty() ? cell.sheet() : read.sheet();
                for (int row = read.range().topLeft().row(); row <= read.range().bottomRight().row(); row++) {
                    for (int column = read.range().topLeft().column(); column <= read.range().bottomRight().column(); column++) {
                        CellAddress address = new CellAddress(column, row);
                        boolean covered = declared.stream()
                                .anyMatch(d -> d.sheet().equals(sheet) && d.range().contains(address));
                        if (!covered) {
                            violations.add(new CellRef(sheet, address));
                        }
                    }
                }
            }
        }
    }

    @Property(tries = 1500)
    void incrementalRecalculationEqualsRecalculationFromScratch(@ForAll("scenarios") List<Op> scenario) {
        RecordingEvaluator recording = new RecordingEvaluator();
        Workbook book = new Workbook(recording);
        NaiveBook oracle = new NaiveBook();
        for (String name : SHEETS) {
            book.addSheet(name);
            oracle.addSheet(name);
        }
        List<CellRef> trace = new ArrayList<>();
        book.setTrace((cell, circular) -> {
            trace.add(cell);
            if (!circular) {
                recording.checkReadsAreDeclared(cell);
            }
        });
        Set<CellRef> touched = new HashSet<>();
        for (Op op : scenario) {
            Map<CellRef, Value> before = snapshot(book, touched);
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
                    touched.add(new CellRef(op.sheet(), CellAddress.of(op.address())));
                }
            }
            unsubscribe.run();

            Map<CellRef, Value> expected = oracle.compute();
            Map<CellRef, Value> after = snapshot(book, touched);
            for (CellRef key : touched) {
                assertThat(after.get(key)).as("%s after %s", key, op).isEqualTo(expected.getOrDefault(key, EmptyValue.INSTANCE));
            }
            // подія: рівно ті клітинки, значення яких змінилось, з правильними «було» і «стало»
            Map<CellRef, Value[]> reported = new HashMap<>();
            events.forEach(e -> e.changes().forEach(c -> reported.put(c.cell(), new Value[] {c.before(), c.after()})));
            Set<CellRef> changed = new HashSet<>();
            for (CellRef key : after.keySet()) {
                if (!after.get(key).equals(before.getOrDefault(key, EmptyValue.INSTANCE))) {
                    changed.add(key);
                }
            }
            assertThat(reported.keySet()).as("події після %s", op).isEqualTo(changed);
            reported.forEach((key, pair) -> {
                assertThat(pair[0]).isEqualTo(before.getOrDefault(key, EmptyValue.INSTANCE));
                assertThat(pair[1]).isEqualTo(after.get(key));
            });
            assertThat(recording.violations).as("прочитано поза залежностями після %s", op).isEmpty();
            assertThat(events.size()).isLessThanOrEqualTo(1);
            assertThat(new HashSet<>(trace)).as("кожна клітинка не більше одного разу").hasSameSizeAs(trace);
        }
    }

    private static Map<CellRef, Value> snapshot(Workbook book, Set<CellRef> keys) {
        Map<CellRef, Value> values = new HashMap<>();
        for (CellRef key : keys) {
            values.put(key, book.sheet(key.sheet()).getValue(key.address()));
        }
        return values;
    }
}
