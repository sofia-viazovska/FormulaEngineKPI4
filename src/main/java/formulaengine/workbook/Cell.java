package formulaengine.workbook;

import formulaengine.parser.Ast;
import formulaengine.value.Value;

/** Непорожня клітинка: введений текст, формула (якщо є) і поточне обчислене значення. */
final class Cell {

    final String input;
    /** {@code null} для константи. */
    final Ast formula;
    Value value;

    Cell(String input, Ast formula, Value value) {
        this.input = input;
        this.formula = formula;
        this.value = value;
    }

    boolean isFormula() {
        return formula != null;
    }
}
