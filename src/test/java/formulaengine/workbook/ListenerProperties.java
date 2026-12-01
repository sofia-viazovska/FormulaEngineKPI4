package formulaengine.workbook;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

/**
 * P-16: слухач, що сам пише в книгу, не ламає жодної гарантії. Під час випадкових сценаріїв P-10 слухач на кожній
 * третій події записує формулу в B1 аркуша S1. Після сценарію значення дорівнюють перерахунку з нуля, а повний
 * undo (слухача відписано) повертає порожню книгу: кожен запис слухача потрапив у журнал.
 */
class ListenerProperties {

    @Provide
    Arbitrary<List<HistoryProperties.Described>> scenarios() {
        return HistoryProperties.operation().list().ofMinSize(1).ofMaxSize(25);
    }

    @Property(tries = 500)
    void aListenerThatWritesKeepsTheBookConsistentAndFullyUndoable(
            @ForAll("scenarios") List<HistoryProperties.Described> scenario) {
        Workbook book = HistoryProperties.newBook();
        int[] events = {0};
        Runnable unsubscribe = book.subscribe(changes -> {
            if (++events[0] % 3 == 0) {
                book.sheet("S1").setCell("B1", "=[.A1]+" + events[0]);
            }
        });
        for (HistoryProperties.Described op : scenario) {
            try {
                op.step().apply(book);
            } catch (IllegalArgumentException rejected) {
                // відхилена операція нічого не змінює
            }
            HistoryProperties.assertMatchesFromScratch(book, op.text());
        }
        unsubscribe.run();
        while (book.undo()) {
            // повний undo
        }
        assertThat(HistoryProperties.snapshot(book)).as("після повного undo").isEmpty();
    }
}
