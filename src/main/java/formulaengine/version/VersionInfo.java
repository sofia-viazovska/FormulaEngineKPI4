package formulaengine.version;

import java.util.Objects;

/** Опис збереженої версії для списку: ідентифікатор, назва, кількість непорожніх клітинок у ній. */
public record VersionInfo(VersionId id, String name, int cellCount) {

    public VersionInfo {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
    }
}
