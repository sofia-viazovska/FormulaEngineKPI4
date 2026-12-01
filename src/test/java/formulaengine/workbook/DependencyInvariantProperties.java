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
import formulaengine.value.Value;
import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * P-15: інваріант графа залежностей. Під час кожного обчислення, яке вже роблять сценарії P-10, кожна прочитана
 * область лежить усередині однієї із залежностей, зареєстрованих для формули. Якщо функція читає більше, ніж
 * оголошено (як SUMIF із виразом замість діапазону умови), формула лишилась би без перерахунку.
 */
class DependencyInvariantProperties {

    /** Обчислювач, що записує, що саме прочитала формула, і звіряє це із залежностями після кожного обчислення. */
    private static final class Checker implements Evaluator, TraceListener {
        private final Evaluator real = new FormulaEvaluator();
        private final List<String> violations = new ArrayList<>();
        private final List<Read> reads = new ArrayList<>();
        private Ast current;

        private record Read(String sheet, RangeAddress range) {
        }

        @Override
        public Value evaluate(Ast ast, CellAddress origin, CellReader cells) {
            current = ast;
            reads.clear();
            return real.evaluate(ast, origin, new Recording(cells));
        }

        @Override
        public void evaluated(CellRef cell, boolean circular) {
            if (!circular) {
                List<Dependency> declared = DependencyExtractor.extract(current, cell.sheet());
                for (Read read : reads) {
                    String sheet = read.sheet() == null ? cell.sheet() : read.sheet();
                    boolean covered = declared.stream().anyMatch(d -> d.sheet().equals(sheet)
                            && d.range().contains(read.range().topLeft()) && d.range().contains(read.range().bottomRight()));
                    if (!covered) {
                        violations.add(cell + " прочитала " + sheet + "!" + read.range() + ", а залежності: " + declared);
                    }
                }
            }
            reads.clear();
        }

        private final class Recording implements CellReader {
            private final CellReader inner;

            Recording(CellReader inner) {
                this.inner = inner;
            }

            @Override
            public boolean hasSheet(String sheet) {
                return inner.hasSheet(sheet);
            }

            @Override
            public Value read(String sheet, CellAddress address) {
                reads.add(new Read(sheet, new RangeAddress(address, address)));
                return inner.read(sheet, address);
            }

            @Override
            public List<Value> read(String sheet, RangeAddress range) {
                reads.add(new Read(sheet, range));
                return inner.read(sheet, range);
            }

            @Override
            public CellAddress extent(String sheet) {
                return inner.extent(sheet);
            }
        }
    }

    @Provide
    Arbitrary<List<HistoryProperties.Described>> scenarios() {
        return HistoryProperties.operation().list().ofMinSize(1).ofMaxSize(25);
    }

    @Property(tries = 1000)
    void everyEvaluationReadsOnlyWhatTheGraphKnowsAbout(@ForAll("scenarios") List<HistoryProperties.Described> scenario) {
        Checker checker = new Checker();
        Workbook book = new Workbook(checker);
        book.setTrace(checker);
        book.addSheet("S1");
        book.addSheet("S2");
        for (HistoryProperties.Described op : scenario) {
            try {
                op.step().apply(book);
            } catch (IllegalArgumentException rejected) {
                // відхилена операція нічого не змінює
            }
        }
        while (book.undo()) {
            // undo теж перераховує
        }
        assertThat(checker.violations).isEmpty();
    }
}
