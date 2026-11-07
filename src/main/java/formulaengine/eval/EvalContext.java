package formulaengine.eval;

import formulaengine.eval.Arg.RangeArg;
import formulaengine.parser.Ast;
import formulaengine.ref.CellAddress;
import formulaengine.value.Value;

/** Що функція бачить під час обчислення: позиція клітинки з формулою й вміння обчислити аргумент. */
public interface EvalContext {

    CellAddress origin();

    /** Обчислює вузол; посилання повертаються як {@link RangeArg}, порожній аргумент — як {@link Arg.Missing}. */
    Arg eval(Ast node);

    /**
     * Зводить аргумент до скаляра. Для діапазону діє неявний перетин (6.3.3): колонка діапазону з одним рядком
     * береться з колонки клітинки з формулою, рядок діапазону з однією колонкою — з її рядка, двовимірний діапазон
     * має містити клітинку формули; якщо перетину немає — {@code #VALUE!}. Порожній аргумент стає {@code Empty}.
     */
    Value scalar(Arg arg);

    default Value scalarOf(Ast node) {
        return scalar(eval(node));
    }
}
