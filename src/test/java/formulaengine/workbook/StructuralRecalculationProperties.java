package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.ref.CellAddress;
import formulaengine.ref.RangeAddress;
import formulaengine.value.Value;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tuple;

/**
 * R10 (п'ять місць, які рецензент перевірив би першими): інкрементний перерахунок проти повного після структурних правок і
 * undo/redo/транзакцій, зокрема для формул, форма залежностей яких залежить від гілки {@code IF} (DEV-23, DEV-31).
 * {@link IncrementalProperties} перевіряє лише записи клітинок і додавання аркуша; тут оракул інший: збереження книги й холодне
 * завантаження дають повний перерахунок з нуля з тих самих (уже переписаних правкою) вхідних рядків, тож заодно перевіряється,
 * що переписана формула друкується й читається назад так само.
 */
class StructuralRecalculationProperties {

    /** Одна дія над книгою; невалідна дія (поза сіткою, понад ліміт формули) відхиляється й нічого не змінює. */
    record Step(String kind, String sheet, int a, int b, String input) { }

    @Provide
    Arbitrary<List<Step>> scenarios() {
        Arbitrary<String> sheet = Arbitraries.of("S1", "S1", "S2");
        Arbitrary<String> address = Arbitraries.of("A1", "A2", "A3", "B1", "B2", "B3", "C1", "C2", "C3", "D4");
        Arbitrary<Step> write = Combinators.combine(sheet, address, IncrementalProperties.inputs())
                .as((s, a, in) -> new Step("write", s, 0, 0, a + "\n" + in));
        Arbitrary<Step> rows = Combinators.combine(Arbitraries.of("insertRows", "deleteRows", "insertColumns", "deleteColumns"), sheet,
                Arbitraries.integers().between(1, 5), Arbitraries.integers().between(1, 2)).as((k, s, at, n) -> new Step(k, s, at, n, ""));
        Arbitrary<Step> fill = Combinators.combine(sheet, Arbitraries.of("A1:A2", "B1:C1", "A1:B2"), Arbitraries.of("A3:A6", "B3:C4", "D1:D4", "C3:D5"))
                .as((s, src, dst) -> new Step("fill", s, 0, 0, src + "\n" + dst));
        Arbitrary<Step> history = Arbitraries.of("undo", "redo").map(k -> new Step(k, "", 0, 0, ""));
        Arbitrary<Step> transaction = Combinators.combine(sheet, address, IncrementalProperties.inputs(), IncrementalProperties.inputs())
                .as((s, a, i1, i2) -> new Step("transaction", s, 0, 0, a + "\n" + i1 + "\n" + i2));
        return Arbitraries.frequencyOf(Tuple.of(10, write), Tuple.of(5, rows), Tuple.of(3, fill), Tuple.of(4, history), Tuple.of(2, transaction))
                .list().ofMinSize(3).ofMaxSize(25);
    }

    private static void apply(Workbook book, Step step) {
        try {
            switch (step.kind()) {
                case "write" -> {
                    String[] p = step.input().split("\n", 2);
                    book.sheet(step.sheet()).setCell(p[0], p[1]);
                }
                case "insertRows" -> book.sheet(step.sheet()).insertRows(step.a(), step.b());
                case "deleteRows" -> book.sheet(step.sheet()).deleteRows(step.a(), step.b());
                case "insertColumns" -> book.sheet(step.sheet()).insertColumns(step.a(), step.b());
                case "deleteColumns" -> book.sheet(step.sheet()).deleteColumns(step.a(), step.b());
                case "fill" -> {
                    String[] p = step.input().split("\n", 2);
                    book.sheet(step.sheet()).fill(RangeAddress.of(p[0]), RangeAddress.of(p[1]));
                }
                case "undo" -> book.undo();
                case "redo" -> book.redo();
                case "transaction" -> {
                    String[] p = step.input().split("\n", 3);
                    book.transaction("t", () -> {
                        book.sheet(step.sheet()).setCell(p[0], p[1]);
                        book.sheet(step.sheet()).setCell(p[0].equals("A1") ? "A2" : "A1", p[2]);
                    });
                }
                default -> throw new IllegalStateException(step.kind());
            }
        } catch (IllegalArgumentException rejected) {
            // дія відхилена до зміни стану: далі книга має лишатися узгодженою
        }
    }

    private static Workbook coldCopy(Workbook book) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        book.save(out);
        return Workbook.load(new ByteArrayInputStream(out.toByteArray()));
    }

    @Property(tries = 1500)
    void incrementalValuesEqualAColdRecalculationAfterStructuralEditsUndoAndTransactions(@ForAll("scenarios") List<Step> scenario) throws IOException {
        Workbook book = new Workbook();
        book.addSheet("S1");
        book.addSheet("S2");
        List<String> log = new ArrayList<>();
        for (Step step : scenario) {
            log.add(step.kind() + " " + step.sheet() + " " + step.a() + "," + step.b() + " " + step.input().replace("\n", " | "));
            apply(book, step);
            Workbook cold = coldCopy(book);
            for (String name : book.sheetNames()) {
                for (CellAddress address : book.sheet(name).cells().keySet()) {
                    Value incremental = book.sheet(name).getValue(address);
                    Value scratch = cold.sheet(name).getValue(address);
                    assertThat(incremental).as("%s!%s після %s", name, address, log).isEqualTo(scratch);
                }
            }
        }
    }
}
