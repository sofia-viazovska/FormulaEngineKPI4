package formulaengine.workbook;

/** Слухач змін книги: отримує {@link ChangeSet} після коміту мутації. */
@FunctionalInterface
public interface ChangeListener {

    /** Викликається синхронно, один раз на мутацію, після завершення перерахунку, і лише якщо щось змінилось. */
    void changed(ChangeSet changes);
}
