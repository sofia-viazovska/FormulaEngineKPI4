package formulaengine.workbook;

@FunctionalInterface
public interface ChangeListener {

    /** Викликається синхронно, один раз на мутацію, після завершення перерахунку, і лише якщо щось змінилось. */
    void changed(ChangeSet changes);
}
