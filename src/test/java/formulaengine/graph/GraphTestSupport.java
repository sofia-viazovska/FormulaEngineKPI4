package formulaengine.graph;

import formulaengine.parser.OpenFormulaParser;
import formulaengine.parser.ParseResult;
import formulaengine.ref.CellAddress;
import formulaengine.ref.CellRef;
import formulaengine.ref.RangeAddress;
import java.util.List;

final class GraphTestSupport {

    private GraphTestSupport() {
    }

    static CellRef key(String sheet, String a1) {
        return new CellRef(sheet, CellAddress.of(a1));
    }

    static CellRef key(String a1) {
        return key("S", a1);
    }

    static Dependency dep(String sheet, String range) {
        return new Dependency(sheet, range.contains(":") ? RangeAddress.of(range) : RangeAddress.of(range + ":" + range));
    }

    static Dependency dep(String range) {
        return dep("S", range);
    }

    static List<Dependency> deps(String formula) {
        ParseResult parsed = new OpenFormulaParser().parse(formula);
        return DependencyExtractor.extract(((ParseResult.Success) parsed).ast(), "S");
    }

    static List<CellRef> order(RecalcPlan plan) {
        return plan.steps().stream().map(RecalcPlan.Step::cell).toList();
    }

    static List<CellRef> cyclic(RecalcPlan plan) {
        return plan.steps().stream().filter(RecalcPlan.Step::cyclic).map(RecalcPlan.Step::cell).toList();
    }

    /** Формула в клітинці {@code cell} читає перелічені діапазони. */
    static void formula(DependencyGraph graph, String cell, String... ranges) {
        graph.setFormula(key(cell), java.util.Arrays.stream(ranges).map(GraphTestSupport::dep).toList(), false);
    }
}
