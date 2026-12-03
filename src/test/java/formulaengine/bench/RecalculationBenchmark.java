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

    /** Правка, яка щоразу змінює клітинку: або записує нове число, або нову формулу (щоб формула справді перераховувалась). */
    private record Case(String name, Map<String, String> inputs, String editCell, java.util.function.IntFunction<String> edit) { }

    private static Case number(String name, Map<String, String> inputs, String cell) {
        return new Case(name, inputs, cell, k -> Integer.toString(k + 1000));
    }

    private static Case formula(String name, Map<String, String> inputs, String cell, String prefix) {
        return new Case(name, inputs, cell, k -> prefix + k);
    }

    private static int formulasRecomputedByOneEdit(Case c) {
        Workbook book = build(c.inputs());
        int[] count = {0};
        book.setTrace((key, circular) -> count[0]++);
        book.sheet(Shapes.SHEET).setCell(c.editCell(), c.edit().apply(1));
        return count[0];
    }

    private static void row(StringBuilder csv, Case c, int cells) {
        Workbook book = build(c.inputs());
        Sheet sheet = book.sheet(Shapes.SHEET);
        int[] counter = {0};
        int recomputed = formulasRecomputedByOneEdit(c);
        double incremental = medianMillis(() -> sheet.setCell(c.editCell(), c.edit().apply(++counter[0])));
        double full = medianMillis(() -> build(c.inputs()));
        System.out.printf(java.util.Locale.ROOT, "| %s | %d | %d | %.3f | %.1f | %.0f× |%n", c.name(), cells, recomputed, incremental, full, full / incremental);
        csv.append(String.format(java.util.Locale.ROOT, "%s;%d;%d;%.4f;%.2f%n", c.name(), cells, recomputed, incremental, full));
    }

    /**
     * {@code RecalculationBenchmark [N] [файл.csv]}: таблиця для форм графа при N клітинках і для наростаючих підсумків
     * (n діапазонів) при трьох розмірах; те саме у вигляді CSV, якщо вказано файл. Колонка «Перераховано» — скільки формул
     * справді обчислила одна правка (рахунок, а не час).
     */
    public static void main(String[] args) throws java.io.IOException {
        int n = args.length > 0 ? Integer.parseInt(args[0]) : 10_000;
        int side = (int) Math.sqrt(n);
        String corner = new formulaengine.ref.CellAddress(side, side).toString();
        String beforeCorner = new formulaengine.ref.CellAddress(side, side - 1) + "]+[." + new formulaengine.ref.CellAddress(side - 1, side);
        List<Case> shapes = List.of(
                number("ланцюжок, правка початку (зачіпає всі решта)", Shapes.chain(n), "A1"),
                formula("ланцюжок, правка кінця (зачіпає одну формулу)", Shapes.chain(n), "A" + n, "=[.A" + (n - 1) + "]+"),
                number("віяло, правка джерела (зачіпає B1 і всі C)", Shapes.fan(n / 2), "A1"),
                number("віяло, правка клітинки без залежних (не зачіпає жодної)", Shapes.fan(n / 2), "E1"),
                number("сітка, правка B1 (зачіпає всі формули)", Shapes.grid(side), "B1"),
                formula("сітка, правка протилежного кута (зачіпає одну формулу)", Shapes.grid(side), corner, "=[." + beforeCorner + "]+"));
        StringBuilder csv = new StringBuilder("case;cells;recomputed;incremental_ms;from_scratch_ms\n");
        System.out.println("| Форма і правка | Клітинок | Перераховано | Інкрементально, мс | З нуля, мс | Виграш |");
        System.out.println("|---|---|---|---|---|---|");
        for (Case c : shapes) {
            row(csv, c, c.inputs().size());
        }
        System.out.println();
        System.out.println("| Наростаючі підсумки, правка | Клітинок | Перераховано | Інкрементально, мс | З нуля, мс | Виграш |");
        System.out.println("|---|---|---|---|---|---|");
        for (int rows : new int[] {500, 2000, 8000}) {
            row(csv, number("n = " + rows + ", правка останнього A (зачіпає одну формулу)", Shapes.runningTotals(rows), "A" + rows), 2 * rows);
            row(csv, number("n = " + rows + ", правка першого A (зачіпає всі формули)", Shapes.runningTotals(rows), "A1"), 2 * rows);
        }
        if (args.length > 1) {
            java.nio.file.Files.writeString(java.nio.file.Path.of(args[1]), csv.toString());
        }
    }
}
