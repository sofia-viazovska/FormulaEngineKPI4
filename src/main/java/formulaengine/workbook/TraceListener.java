package formulaengine.workbook;

import formulaengine.graph.CellKey;

/** Необов'язкова діагностика перерахунку: у якому порядку обчислювались клітинки. Ядро нічого не пише в консоль. */
@FunctionalInterface
public interface TraceListener {

    void evaluated(CellKey cell, boolean circular);
}
