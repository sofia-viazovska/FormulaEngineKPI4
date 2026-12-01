package formulaengine.eval.functions;

import java.util.Map;
import java.util.Optional;

/** Таблиця підтримуваних функцій: 42 функції та TRUE()/FALSE() з підмножини OpenFormula. */
public final class FunctionRegistry {

    private static final Map<String, Function> STANDARD = Map.ofEntries(
            Map.entry("SUM", Aggregates::sum),
            Map.entry("AVERAGE", Aggregates::average),
            Map.entry("MIN", Aggregates::min),
            Map.entry("MAX", Aggregates::max),
            Map.entry("COUNT", Aggregates::count),
            Map.entry("SUMIF", SumIf::sumif),
            Map.entry("ABS", MathFunctions::abs),
            Map.entry("ROUND", MathFunctions::round),
            Map.entry("MOD", MathFunctions::mod),
            Map.entry("IF", LogicFunctions::ifFunction),
            Map.entry("AND", LogicFunctions::and),
            Map.entry("OR", LogicFunctions::or),
            Map.entry("ISERROR", LogicFunctions::isError),
            Map.entry("ISBLANK", LogicFunctions::isBlank),
            Map.entry("TRUE", LogicFunctions::trueFunction),
            Map.entry("FALSE", LogicFunctions::falseFunction),
            Map.entry("LEFT", TextFunctions::left),
            Map.entry("LEN", TextFunctions::len),
            Map.entry("VLOOKUP", Lookup::vlookup),
            Map.entry("DATE", DateFunctions::date),
            Map.entry("COUNTIF", SumIf::countif),
            Map.entry("AVERAGEIF", SumIf::averageif),
            Map.entry("INDEX", Lookup::index),
            Map.entry("MATCH", Lookup::match),
            Map.entry("RIGHT", TextFunctions::right),
            Map.entry("MID", TextFunctions::mid),
            Map.entry("UPPER", TextFunctions::upper),
            Map.entry("LOWER", TextFunctions::lower),
            Map.entry("PRODUCT", Aggregates::product),
            Map.entry("MEDIAN", Aggregates::median),
            Map.entry("LARGE", Aggregates::large),
            Map.entry("SMALL", Aggregates::small),
            Map.entry("ROUNDUP", MathFunctions::roundUp),
            Map.entry("ROUNDDOWN", MathFunctions::roundDown),
            Map.entry("FIND", TextFunctions::find),
            Map.entry("SUBSTITUTE", TextFunctions::substitute),
            Map.entry("TRIM", TextFunctions::trim),
            Map.entry("EXACT", TextFunctions::exact),
            Map.entry("SUMPRODUCT", ArrayFunctions::sumproduct),
            Map.entry("RANK", ArrayFunctions::rank),
            Map.entry("COUNTA", Aggregates::counta),
            Map.entry("REPT", TextFunctions::rept),
            Map.entry("INT", MathFunctions::integer),
            Map.entry("SQRT", MathFunctions::sqrt));

    private FunctionRegistry() {
    }

    /** @param name ім'я у верхньому регістрі, як його віддає парсер */
    public static Optional<Function> find(String name) {
        return Optional.ofNullable(STANDARD.get(name));
    }

    /** Імена всіх підтримуваних функцій: за ними тести перевіряють, що кожна функція має опис і негативні сценарії. */
    public static java.util.Set<String> names() {
        return STANDARD.keySet();
    }

    public static int size() {
        return STANDARD.size();
    }
}
