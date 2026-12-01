package formulaengine.version;

/** Ідентифікатор збереженої версії: 1, 2, 3… у порядку збереження. {@link #CURRENT} — поточний стан книги. */
public record VersionId(int value) {

    public static final VersionId CURRENT = new VersionId(0);

    public VersionId {
        if (value < 0) {
            throw new IllegalArgumentException("version id cannot be negative: " + value);
        }
    }

    public boolean isCurrent() {
        return value == 0;
    }

    @Override
    public String toString() {
        return isCurrent() ? "current" : "v" + value;
    }
}
