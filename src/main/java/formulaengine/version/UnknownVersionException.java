package formulaengine.version;

/** Версії з таким ідентифікатором немає; стан книги не змінюється. */
public final class UnknownVersionException extends IllegalArgumentException {

    private final VersionId id;

    public UnknownVersionException(VersionId id) {
        super("no such version: " + id);
        this.id = id;
    }

    public VersionId id() {
        return id;
    }
}
