package formulaengine.eval;

import formulaengine.parser.Ast;
import formulaengine.ref.CellAddress;
import formulaengine.value.Value;

/** Обчислення дерева виразу в значення. */
public interface Evaluator {

    /** Чиста функція: результат залежить лише від дерева, позиції клітинки та прочитаних даних. Без винятків на коректному дереві. */
    Value evaluate(Ast ast, CellAddress origin, CellReader cells);
}
