package formulaengine.workbook;

import formulaengine.ref.CellRef;

/**
 * Необов'язкова діагностика перерахунку: у якому порядку обчислювались клітинки. Ядро нічого не пише в консоль.
 * Метод викликається синхронно в потоці перерахунку, поки книга в фазі RECALCULATING, тому слухач може лише читати:
 * будь-яка спроба змінити книгу з нього дає {@code IllegalStateException}. Виняток, кинутий слухачем,
 * перериває перерахунок і відкочує поточну мутацію.
 */
@FunctionalInterface
public interface TraceListener {

    void evaluated(CellRef cell, boolean circular);
}
