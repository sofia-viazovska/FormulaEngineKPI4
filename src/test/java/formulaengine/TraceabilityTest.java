package formulaengine;

import static org.assertj.core.api.Assertions.assertThat;

import formulaengine.eval.functions.FunctionRegistry;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Простежуваність між документами й тестами: кожне відхилення від специфікації та кожен рядок каталогу посилаються
 * на тестові класи, які справді існують; кожна функція має опис у README, приклад у модульному тесті й рядок у
 * диференційному корпусі. Тест падає, коли хтось додає відхилення чи функцію, не додавши перевірки.
 */
class TraceabilityTest {

    private static final Path TEST_SOURCES = Path.of("src/test/java");
    private static final Pattern BACKTICKED = Pattern.compile("`([A-Z][A-Za-z0-9]*(?:Test|Properties|Corpus|Benchmark))`");

    private static String read(String path) throws IOException {
        return Files.readString(Path.of(path));
    }

    private static Set<String> testClasses() throws IOException {
        try (Stream<Path> files = Files.walk(TEST_SOURCES)) {
            return files.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".java"))
                    .map(n -> n.substring(0, n.length() - ".java".length())).collect(Collectors.toSet());
        }
    }

    private static String allTestSources() throws IOException {
        try (Stream<Path> files = Files.walk(TEST_SOURCES)) {
            List<String> texts = new ArrayList<>();
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                texts.add(Files.readString(p));
            }
            return String.join("\n", texts);
        }
    }

    private static List<String> tableRows(String markdown, String idPrefix) {
        return markdown.lines().filter(l -> l.startsWith("| " + idPrefix)).toList();
    }

    @Test
    void everyDeviationNamesAtLeastOneExistingTestClass() throws IOException {
        Set<String> classes = testClasses();
        List<String> rows = tableRows(read("docs/deviations.md"), "DEV-");
        assertThat(rows).isNotEmpty();
        for (String row : rows) {
            String id = row.split("\\|")[1].trim();
            Matcher named = BACKTICKED.matcher(row.substring(row.lastIndexOf('|', row.length() - 2)));
            List<String> found = new ArrayList<>();
            while (named.find()) {
                found.add(named.group(1));
            }
            assertThat(found).as("%s: у колонці «Перевіряє» немає тестових класів", id).isNotEmpty();
            assertThat(classes).as("%s: названі класи мусять існувати", id).containsAll(found);
        }
    }

    @Test
    void deviationIdentifiersAreUniqueAndConsecutive() throws IOException {
        List<String> ids = tableRows(read("docs/deviations.md"), "DEV-").stream().map(r -> r.split("\\|")[1].trim()).toList();
        assertThat(new HashSet<>(ids)).hasSameSizeAs(ids);
        for (int i = 0; i < ids.size(); i++) {
            assertThat(ids.get(i)).isEqualTo(String.format("DEV-%02d", i + 1));
        }
    }

    @Test
    void noDocumentOrTestReferencesAnUnknownDeviation() throws IOException {
        Set<String> known = tableRows(read("docs/deviations.md"), "DEV-").stream()
                .map(r -> r.split("\\|")[1].trim()).collect(Collectors.toSet());
        String corpus = read("README.md") + read("docs/test-catalog.md") + allTestSources();
        Matcher m = Pattern.compile("DEV-\\d+").matcher(corpus);
        Set<String> mentioned = new HashSet<>();
        while (m.find()) {
            mentioned.add(m.group());
        }
        assertThat(known).containsAll(mentioned);
    }

    @Test
    void everyTestClassNamedInTheCatalogExists() throws IOException {
        Set<String> classes = testClasses();
        Matcher m = BACKTICKED.matcher(read("docs/test-catalog.md"));
        int count = 0;
        while (m.find()) {
            count++;
            assertThat(classes).as("клас з каталогу перевірок").contains(m.group(1));
        }
        assertThat(count).isPositive();
    }

    @Test
    void everyCatalogIdentifierIsUnique() throws IOException {
        List<String> ids = read("docs/test-catalog.md").lines()
                .filter(l -> l.matches("\\| [A-Z]+-\\d+ \\|.*")).map(l -> l.split("\\|")[1].trim()).toList();
        assertThat(ids).isNotEmpty();
        assertThat(new HashSet<>(ids)).as("дублі в каталозі: %s", ids).hasSameSizeAs(ids);
    }

    @Test
    void everyFunctionIsDescribedInTheReadmeExercisedByAUnitTestAndPresentInTheDifferentialCorpus() throws IOException {
        String readme = read("README.md");
        String corpus = read("src/test/java/formulaengine/differential/CuratedCorpus.java");
        String units = Files.readString(Path.of("src/test/java/formulaengine/eval/FunctionsTest.java"))
                + Files.readString(Path.of("src/test/java/formulaengine/eval/VlookupTest.java"))
                + Files.readString(Path.of("src/test/java/formulaengine/eval/CountingAndAveragingTest.java"))
                + Files.readString(Path.of("src/test/java/formulaengine/eval/IndexAndMatchTest.java"))
                + Files.readString(Path.of("src/test/java/formulaengine/eval/TextCaseAndSliceTest.java"))
                + Files.readString(Path.of("src/test/java/formulaengine/eval/StatisticsAndTextSearchTest.java"))
                + Files.readString(Path.of("src/test/java/formulaengine/eval/ArrayAndCountingFunctionsTest.java"));
        for (String name : FunctionRegistry.names()) {
            if (name.equals("TRUE") || name.equals("FALSE")) {
                continue; // константи без аргументів; описані одним рядком
            }
            assertThat(readme).as("%s: немає рядка в таблиці функцій README", name)
                    .containsPattern("(?m)^\\| (?:[A-Z]+, )*" + name + "(?:, [A-Z]+)* \\|");
            assertThat(units).as("%s: немає прикладів у модульних тестах", name).contains(name + "(");
            assertThat(corpus).as("%s: немає рядків у диференційному корпусі", name).contains(name + "(");
        }
    }
}
