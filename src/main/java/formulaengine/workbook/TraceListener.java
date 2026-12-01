package formulaengine.workbook;

import formulaengine.ref.CellRef;

/** Необов'язкова діагностика перерахунку: у якому порядку обчислювались клітинки. Ядро нічого не пише в консоль. */
@FunctionalInterface
public interface TraceListener {

    void evaluated(CellRef cell, boolean circular);
}
