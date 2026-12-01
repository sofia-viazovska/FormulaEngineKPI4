package formulaengine.persist;

/**
 * Файл книги не вдалося прочитати. Нічого не завантажено частково: або книга побудована цілком, або кидається це виняток.
 */
public final class SnapshotFormatException extends RuntimeException {

    /** Що саме не так. */
    public enum Kind {
        /** Це не коректний JSON (або не в підтримуваному вигляді). */
        MALFORMED_JSON,
        /** JSON коректний, але {@code formatVersion} невідомий. */
        UNSUPPORTED_VERSION,
        /** JSON коректний, але зміст суперечливий: дубль адреси, адреса поза сіткою, формула, що не розбирається. */
        INVALID_CONTENT
    }

    private final Kind kind;
    private final int offset;

    /** @param offset позиція в тексті (з 0); {@code -1}, якщо помилка стосується змісту, а не позиції */
    public SnapshotFormatException(Kind kind, int offset, String message) {
        super(offset < 0 ? message : message + " (at offset " + offset + ")");
        this.kind = kind;
        this.offset = offset;
    }

    public Kind kind() {
        return kind;
    }

    public int offset() {
        return offset;
    }
}
