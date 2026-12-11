package formulaengine.differential;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Профіль LibreOffice для порівняння має бути однаковим на будь-якій машині: крім локалі даних (десяткова крапка, {@code TRUE}),
 * мову інтерфейсу теж треба примусити, бо на локалізованому LibreOffice помилки приходять як {@code #ЗНАЧЕННЯ!} і {@code #Н/Д}
 * (рецензія, знахідка 3). Сам LibreOffice тут не потрібен.
 */
class LibreOfficeProfileTest {

    @Test
    void theGeneratedProfileForcesBothTheDataLocaleAndTheInterfaceLanguage(@TempDir Path profile) throws IOException {
        LibreOffice.forceEnglishLocale(profile);
        String registry = Files.readString(profile.resolve("user").resolve("registrymodifications.xcu"));
        assertThat(registry).contains("ooSetupSystemLocale").contains("ooLocale");
        assertThat(registry).contains("/org.openoffice.Office.Linguistic/General").contains("oor:name=\"UILocale\"");
        assertThat(registry.split("<value>en-US</value>", -1)).hasSize(4); // три налаштування, кожне зі значенням en-US
    }
}
