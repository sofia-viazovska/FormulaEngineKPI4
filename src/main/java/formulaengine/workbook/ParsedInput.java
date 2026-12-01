package formulaengine.workbook;

import formulaengine.parser.OpenFormulaParser;
import formulaengine.parser.ParseError;
import formulaengine.parser.ParseResult;
import formulaengine.value.NumberText;
import formulaengine.value.NumberValue;
import formulaengine.value.TextValue;
import formulaengine.value.Value;
import java.util.Objects;
import java.util.OptionalDouble;

/** Результат класифікації введеного тексту: порожньо, значення, формула або помилка розбору формули. */
sealed interface ParsedInput {

    record Blank() implements ParsedInput {
    }

    record Constant(Value value) implements ParsedInput {
    }

    record Formula(formulaengine.parser.Formula formula) implements ParsedInput {
    }

    record Invalid(ParseError error) implements ParsedInput {
    }

    /** Порожній рядок — порожня клітинка; «=…» — формула; те, що читається як число (5.3), — число; решта — текст. */
    static ParsedInput classify(String input, OpenFormulaParser parser) {
        Objects.requireNonNull(input, "input");
        if (input.isEmpty()) {
            return new Blank();
        }
        if (input.startsWith("=")) {
            return switch (parser.parse(input)) {
                case ParseResult.Success success -> new Formula(success.formula());
                case ParseResult.Failure failure -> new Invalid(failure.error());
            };
        }
        OptionalDouble number = NumberText.parse(input);
        return new Constant(number.isPresent() ? new NumberValue(number.getAsDouble()) : new TextValue(input));
    }
}
