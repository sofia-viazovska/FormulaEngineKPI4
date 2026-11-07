package formulaengine.eval.functions;

import java.util.Map;
import java.util.Optional;

/** Таблиця підтримуваних функцій: 18 функцій та TRUE()/FALSE() з підмножини OpenFormula. */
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
            Map.entry("DATE", DateFunctions::date));

    private FunctionRegistry() {
    }

    /** @param name ім'я у верхньому регістрі, як його віддає парсер */
    public static Optional<Function> find(String name) {
        return Optional.ofNullable(STANDARD.get(name));
    }

    public static int size() {
        return STANDARD.size();
    }
}
