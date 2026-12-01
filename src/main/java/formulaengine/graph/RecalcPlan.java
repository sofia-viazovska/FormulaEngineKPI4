package formulaengine.graph;

import formulaengine.ref.CellRef;
import java.util.List;

/**
 * Порядок перерахунку: кожна клітинка після всіх своїх попередників. Клітинки циклу відмічені {@code cyclic} —
 * їх не обчислюють, а позначають {@code #CIRC!}; клітинки, що залежать від циклу, йдуть далі й читають цю помилку.
 */
public record RecalcPlan(List<Step> steps) {

    public RecalcPlan {
        steps = List.copyOf(steps);
    }

    public record Step(CellRef cell, boolean cyclic) {
    }
}
