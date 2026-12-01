package formulaengine.bench;

import formulaengine.workbook.Sheet;
import formulaengine.workbook.Workbook;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Вимірювання етапу 6: правка однієї клітинки в готовій книзі (інкрементальний перерахунок) проти перерахунку всієї
 * книги з нуля (нова книга, усі клітинки однією транзакцією). Запуск: {@code scripts/benchmark.sh}; таблиця
 * виводиться у форматі Markdown. Часи залежать від машини, тому в документації вказано, де їх зняли.
 */
public final class RecalculationBenchmark {

    private static final int WARMUP = 5;
    private static final int RUNS = 15;

    private RecalculationBenchmark() {
    }

    static Workbook build(Map<String, String> inputs) {
        Workbook book = new Workbook();
        Sheet sheet = book.addSheet(Shapes.SHEET);
        book.transaction("fill", () -> inputs.forEach(sheet::setCell));
        return book;
    }

    private static double medianMillis(Runnable action) {
        for (int i = 0; i < WARMUP; i++) {
            action.run();
        }
        List<Double> times = new ArrayList<>();
        for (int i = 0; i < RUNS; i++) {
            long start = System.nanoTime();
            action.run();
            times.add((System.nanoTime() - start) / 1e6);
        }
        Collections.sort(times);
        return times.get(times.size() / 2);
    }

    private record Case(String name, Map<String, String> inputs, String editCell) { }

    public static void main(String[] args) {
        int n = args.length > 0 ? Integer.parseInt(args[0]) : 10_000;
        int side = (int) Math.sqrt(n);
        List<Case> cases = List.of(
                new Case("ланцюжок, правка початку (зачіпає всі решта)", Shapes.chain(n), "A1"),
                new Case("ланцюжок, правка кінця (зачіпає одну)", Shapes.chain(n), "A" + n),
                new Case("віяло, правка джерела (зачіпає B1 і всі C)", Shapes.fan(n / 2), "A1"),
                new Case("віяло, правка клітинки без залежних", Shapes.fan(n / 2), "E1"),
                new Case("сітка, правка B1 (зачіпає всі формули)", Shapes.grid(side), "B1"),
                new Case("сітка, правка протилежного кута (зачіпає одну)", Shapes.grid(side), new formulaengine.ref.CellAddress(side, side).toString()));
        System.out.println("| Форма і правка | Клітинок | Інкрементально, мс | З нуля, мс | Виграш |");
        System.out.println("|---|---|---|---|---|");
        for (Case c : cases) {
            Workbook book = build(c.inputs());
            Sheet sheet = book.sheet(Shapes.SHEET);
            int[] counter = {0};
            double incremental = medianMillis(() -> sheet.setCell(c.editCell(), Integer.toString(++counter[0] + 1000)));
            double full = medianMillis(() -> build(c.inputs()));
            System.out.printf("| %s | %d | %.3f | %.1f | %.0f× |%n", c.name(), c.inputs().size(), incremental, full, full / incremental);
        }
    }
}
