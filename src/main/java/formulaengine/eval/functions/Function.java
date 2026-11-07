package formulaengine.eval.functions;

import formulaengine.eval.Arg;
import formulaengine.eval.EvalContext;
import formulaengine.parser.Ast;
import java.util.List;

/** Реалізація функції OpenFormula. Сама обчислює свої аргументи, тому ліниві функції (IF) не зачіпають зайвого. */
@FunctionalInterface
public interface Function {

    Arg call(EvalContext ctx, List<Ast> args);
}
