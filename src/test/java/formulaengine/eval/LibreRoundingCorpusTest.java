package formulaengine.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * ROUND/ROUNDUP/ROUNDDOWN/INT/MOD на корпусі, значення якого отримані з LibreOffice 26.8.3.1 (файл
 * {@code lo-rounding-corpus.tsv}: формула, табуляція, число, яке дав LibreOffice). Корпус не потребує LibreOffice під час
 * прогону, тож тест ніколи не пропускається; він же закриває граничні мутанти порту алгоритмів LibreOffice (DEV-18, DEV-38).
 * У файлі лишено лише формули, де значення LibreOffice (15 значущих цифр у файлі) збігається з нашим до останнього біта, тож порівняння точне.
 * Окрім випадкової вибірки, туди внесені граничні випадки, що відрізняють мутації порту (рядки з обох груп).
 */
class LibreRoundingCorpusTest {

    @TestFactory
    Stream<DynamicTest> everyFormulaGivesTheValueLibreOfficeGave() throws IOException {
        Path file = Path.of("src/test/resources/formulaengine/eval/lo-rounding-corpus.tsv");
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertThat(lines).hasSizeGreaterThan(3000);
        return lines.stream().map(line -> {
            String[] parts = line.split("\t");
            return DynamicTest.dynamicTest(parts[0], () -> {
                String shown = EvalTestSupport.eval(parts[0]);
                if (parts[1].startsWith("#")) {
                    assertThat(shown).as(parts[0]).isEqualTo(parts[1]);
                    return;
                }
                double actual;
                try {
                    actual = Double.parseDouble(shown);
                } catch (NumberFormatException notANumber) {
                    throw new AssertionError(parts[0] + " дало " + shown + ", LibreOffice — " + parts[1]);
                }
                assertThat(actual).as(parts[0]).isEqualTo(Double.parseDouble(parts[1]));
            });
        });
    }
}
