package formulaengine.eval;

import formulaengine.parser.OpenFormulaParser;
import formulaengine.parser.ParseResult;
import formulaengine.ref.CellAddress;
import formulaengine.value.ErrorCode;
import formulaengine.value.NumberText;
import formulaengine.value.TextValue;
import formulaengine.value.Value;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.OptionalDouble;

/**
 * Інтерактивний стенд для ручної перевірки обчислювача: вводиш формулу — отримуєш результат.
 * Запуск: кнопка Run біля методу main в IntelliJ або
 * {@code java -cp target/classes:target/test-classes formulaengine.eval.Repl}.
 * Клітинки тримають лише значення (залежності між клітинками з'являться на етапі 3).
 */
public final class Repl {

    private static final String HELP = """
            Формула:       будь-який вираз, наприклад  SUM([.A1:.A3])*2   або  =IF([.A1]>0;"так";"ні")
            set A1 10      записати число;   set B1 "текст";   set C1 TRUE;   set D1 #DIV/0!;   set A1   (очистити)
            set Data!A1 5  значення на іншому аркуші
            origin D2      клітинка, у якій «стоїть» формула (впливає на неявний перетин діапазонів)
            grid           показати вміст аркуша     help — ця довідка     quit — вихід
            """;

    private Repl() {
    }

    public static void main(String[] args) throws IOException {
        MapBook book = MapBook.standard();
        OpenFormulaParser parser = new OpenFormulaParser();
        FormulaEvaluator evaluator = new FormulaEvaluator();
        CellAddress origin = CellAddress.of("D2");
        System.out.println("Formula Engine — ручна перевірка. Аркуші: Sheet1 (поточний), Data. Введи help для довідки.");
        grid(book);
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        for (String line = prompt(in); line != null; line = prompt(in)) {
            line = line.strip();
            if (line.isEmpty()) {
                continue;
            }
            if (line.equals("quit") || line.equals("exit")) {
                return;
            }
            try {
                if (line.equals("help")) {
                    System.out.print(HELP);
                } else if (line.equals("grid")) {
                    grid(book);
                } else if (line.startsWith("origin ")) {
                    origin = CellAddress.of(line.substring(7).strip().toUpperCase());
                    System.out.println("формула стоїть у " + origin);
                } else if (line.equals("set") || line.startsWith("set ")) {
                    set(book, line.substring(3).strip());
                } else {
                    ParseResult parsed = parser.parse(line);
                    switch (parsed) {
                        case ParseResult.Success success ->
                                System.out.println("= " + EvalTestSupport.show(evaluator.evaluate(success.ast(), origin, book))
                                        + (success.forceRecalc() ? "   (== : перераховується завжди)" : "")
                                        + "   | у вигляді: " + parser.print(success));
                        case ParseResult.Failure failure ->
                                System.out.println("помилка розбору на позиції " + failure.error().position() + ": " + failure.error().message());
                    }
                }
            } catch (IllegalArgumentException e) {
                System.out.println("не зрозуміла команда: " + e.getMessage());
            }
        }
    }

    private static String prompt(BufferedReader in) throws IOException {
        System.out.print("> ");
        System.out.flush();
        return in.readLine();
    }

    private static void set(MapBook book, String arguments) {
        String[] parts = arguments.split("\\s+", 2);
        String target = parts[0];
        String sheet = MapBook.CURRENT;
        int bang = target.indexOf('!');
        if (bang >= 0) {
            sheet = target.substring(0, bang);
            target = target.substring(bang + 1);
        }
        CellAddress address = CellAddress.of(target.toUpperCase());
        book.put(sheet, address.toString(), parts.length == 1 ? formulaengine.value.EmptyValue.INSTANCE : literal(parts[1].strip()));
        System.out.println(sheet + "!" + address + " = " + (parts.length == 1 ? "порожньо" : parts[1].strip()));
    }

    private static Value literal(String text) {
        if (text.length() >= 2 && text.startsWith("\"") && text.endsWith("\"")) {
            return new TextValue(text.substring(1, text.length() - 1).replace("\"\"", "\""));
        }
        if (text.equalsIgnoreCase("TRUE") || text.equalsIgnoreCase("FALSE")) {
            return formulaengine.value.LogicalValue.of(text.equalsIgnoreCase("TRUE"));
        }
        if (ErrorCode.fromLiteral(text).isPresent()) {
            return new formulaengine.value.ErrorValue(ErrorCode.fromLiteral(text).get());
        }
        OptionalDouble number = NumberText.parse(text);
        return number.isPresent() ? new formulaengine.value.NumberValue(number.getAsDouble()) : new TextValue(text);
    }

    private static void grid(MapBook book) {
        for (String sheet : new String[] {MapBook.CURRENT, "Data"}) {
            CellAddress extent = book.extent(sheet);
            System.out.println("--- " + sheet + " (A1:" + extent + ")");
            for (int row = 1; row <= extent.row(); row++) {
                StringBuilder sb = new StringBuilder(String.format("%3d |", row));
                for (int column = 1; column <= extent.column(); column++) {
                    sb.append(String.format(" %-10s", EvalTestSupport.show(book.read(sheet, new CellAddress(column, row))).replace("<empty>", "·")));
                }
                System.out.println(sb);
            }
        }
    }
}
