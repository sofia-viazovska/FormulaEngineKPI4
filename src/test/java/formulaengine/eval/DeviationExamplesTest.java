package formulaengine.eval;

import static formulaengine.eval.EvalTestSupport.eval;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Приклади в записах docs/deviations.md мають бути правдивими: {@code TraceabilityTest} перевіряє лише, що на запис є тест, а не що
 * вираз і результат у тексті збігаються з поведінкою (рецензія, знахідка 1: DEV-52 казав, що {@code INDEX(…;2;0)} дає {@code #VALUE!}).
 * Тут кожен приклад — фрагмент, який має стояти в записі дослівно, і результат, який дає рушій.
 */
class DeviationExamplesTest {

    private static final Path DEVIATIONS = Path.of("docs/deviations.md");

    // dev | фрагмент тексту запису | формула | очікуваний результат
    @ParameterizedTest(name = "{0}: {2} = {3}")
    @CsvSource(delimiter = '|', textBlock = """
            DEV-52 | `FIND("";"abc")` у нас 1                             | FIND("";"abc")               | 1
            DEV-52 | `INDEX([.A1:.A3];2;0)` у нас 2, як і в LibreOffice   | INDEX([.A1:.A3];2;0)         | 20
            DEV-47 | `0.1+0.2=0.3` — FALSE                                | 0.1+0.2=0.3                  | FALSE
            DEV-46 | `"a"="A"` — TRUE                                     | "a"="A"                      | TRUE
            DEV-46 | `"İ"="i"` — FALSE                                    | "İ"="i"                      | FALSE
            DEV-48 | `UPPER(TRUE())` — `TRUE`                             | UPPER(TRUE())                | "TRUE"
            DEV-48 | `LOWER(TRUE())` — `true`                             | LOWER(TRUE())                | "true"
            """)
    void theExampleInTheRecordIsTrue(String dev, String fragment, String formula, String expected) throws IOException {
        String record = Files.readAllLines(DEVIATIONS).stream().filter(line -> line.startsWith("| " + dev + " |")).findFirst().orElseThrow();
        assertThat(record).as("фрагмент запису %s", dev).contains(fragment.strip());
        MapBook book = MapBook.cells("A1", 10, "A2", 20, "A3", 30);
        assertThat(eval(formula, book)).isEqualTo(expected);
    }
}
