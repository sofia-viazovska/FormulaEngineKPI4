package formulaengine.eval.functions;

import formulaengine.eval.Arg;
import formulaengine.eval.EvalContext;
import formulaengine.parser.Ast;
import formulaengine.value.Conversions;
import formulaengine.value.ErrorValue;
import formulaengine.value.NumberValue;
import formulaengine.value.Value;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * DATE(Year; Month; Day) (6.10.2): число днів від нульової дати 1899-12-30 (HOST-NULL-DATE). Дробові частини
 * відкидаються; місяць понад 12 переносить рік, день понад довжину місяця переносить місяць (і навпаки для нуля
 * й від'ємних значень). Григоріанський календар, результат у роках 1..9999, інакше {@code #NUM!}.
 */
final class DateFunctions {

    private static final LocalDate NULL_DATE = LocalDate.of(1899, 12, 30);

    private DateFunctions() {
    }

    /** Число діб від 1970-01-01 до першого числа місяця пролептичного григоріанського календаря; рік — довільний long. */
    private static long epochDayOfFirst(long year, int month) {
        long y = month <= 2 ? year - 1 : year;
        long era = Math.floorDiv(y, 400L);
        long yearOfEra = y - era * 400L;
        long dayOfYear = (153L * (month > 2 ? month - 3 : month + 9) + 2) / 5;
        long dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear;
        return Math.addExact(Math.multiplyExact(era, 146_097L), dayOfEra - 719_468L);
    }

    static Arg date(EvalContext ctx, List<Ast> args) {
        if (args.size() != 3) {
            return Results.WRONG_ARITY;
        }
        long[] parts = new long[3];
        for (int i = 0; i < 3; i++) {
            Value v = Conversions.toNumber(ctx.scalarOf(args.get(i)));
            if (!(v instanceof NumberValue n)) {
                return Results.of(v);
            }
            parts[i] = (long) n.value(); // відкидання дробової частини
        }
        try {
            long totalMonths = Math.addExact(Math.multiplyExact(parts[0], 12L), parts[1] - 1);
            long year = Math.floorDiv(totalMonths, 12L);
            int month = (int) Math.floorMod(totalMonths, 12L) + 1;
            // дні додаються до числа діб, а не до LocalDate: проміжний рік може лежати поза його межами, а результат — у 1..9999
            LocalDate date = LocalDate.ofEpochDay(Math.addExact(epochDayOfFirst(year, month), parts[2] - 1));
            if (date.getYear() < 1 || date.getYear() > 9999) {
                return Results.error(ErrorValue.NUM);
            }
            return Results.number(ChronoUnit.DAYS.between(NULL_DATE, date));
        } catch (DateTimeException | ArithmeticException e) {
            return Results.error(ErrorValue.NUM);
        }
    }
}
