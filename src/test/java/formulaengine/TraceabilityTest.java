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

    /**
     * Назва класу в колонці «Перевіряє» — ще не перевірка. У названому класі номер відхилення мусить стояти в коментарі
     * просто над тестовим методом (з анотацією {@code @Test}, {@code @ParameterizedTest}, {@code @Example} чи
     * {@code @Property}), що містить твердження, або всередині такого методу, або в записі корпусу порівняння
     * {@code Map.entry(формула, "DEV-NN")}: допоміжні методи, коментарі поза методами, твердження в коментарях і довільні
     * рядкові константи не зараховуються (див. {@link #theMarkerCheckRejectsWhatItIsMeantToRefuse()}).
     */
    @Test
    void everyDeviationIsMarkedOnATestMethodThatAssertsSomething() throws IOException {
        List<String> unmarked = new ArrayList<>();
        for (String row : tableRows(read("docs/deviations.md"), "DEV-")) {
            String id = row.split("\\|")[1].trim();
            Matcher named = BACKTICKED.matcher(row.substring(row.lastIndexOf('|', row.length() - 2)));
            boolean marked = false;
            while (named.find() && !marked) {
                marked = marksAnAssertingMethod(sourceOf(named.group(1)), id);
            }
            if (!marked) {
                unmarked.add(id);
            }
        }
        assertThat(unmarked).as("відхилення, чиї названі тестові класи не позначають номером жодного методу з твердженням").isEmpty();
    }

    /**
     * Чи позначає текст відхилення: запис {@code Map.entry(формула, "DEV-NN")} на одному рядку або коментар із номером
     * усередині тестового методу з твердженням чи просто над таким методом (між ними лише анотації й дані
     * параметризованого тесту).
     */
    static boolean marksAnAssertingMethod(String source, String id) {
        List<String> lines = source.lines().toList();
        Pattern entry = Pattern.compile("Map\\.entry\\(\".*\",\\s*\"" + Pattern.quote(id) + "\"\\)");
        for (String line : lines) {
            if (!isComment(line) && entry.matcher(line).find()) {
                return true;
            }
        }
        Pattern mention = Pattern.compile("(?<![0-9A-Za-z])" + Pattern.quote(id) + "(?![0-9A-Za-z])");
        for (int i = 0; i < lines.size(); i++) {
            if (!isComment(lines.get(i)) || !mention.matcher(lines.get(i)).find()) {
                continue;
            }
            int method = enclosingMethod(lines, i);
            for (int j = i + 1; method < 0 && j < lines.size() && !lines.get(j).equals("    }"); j++) {
                if (isMethodDeclaration(lines.get(j))) {
                    method = j;
                }
            }
            if (method >= 0 && isTestMethod(lines, method) && assertsInside(lines, method)) {
                return true;
            }
        }
        return false;
    }

    /** Чи стоїть над оголошенням методу анотація тесту (між ним і кінцем попереднього методу). */
    private static boolean isTestMethod(List<String> lines, int method) {
        for (int k = method - 1; k >= 0 && !lines.get(k).equals("    }"); k--) {
            String trimmed = lines.get(k).trim();
            if (trimmed.startsWith("@Test") || trimmed.startsWith("@ParameterizedTest") || trimmed.startsWith("@Example")
                    || trimmed.startsWith("@Property") || trimmed.startsWith("@RepeatedTest")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMethodDeclaration(String line) {
        return line.startsWith("    ") && !line.startsWith("     ") && line.matches(".*\\bvoid\\s+\\w+\\(.*");
    }

    /** Номер рядка оголошення методу, у тілі якого стоїть рядок {@code at}, або −1, якщо він між методами. */
    private static int enclosingMethod(List<String> lines, int at) {
        for (int k = at - 1; k >= 0; k--) {
            if (lines.get(k).equals("    }")) {
                return -1;
            }
            if (isMethodDeclaration(lines.get(k))) {
                return k;
            }
        }
        return -1;
    }

    private static boolean assertsInside(List<String> lines, int method) {
        for (int k = method; k < lines.size() && !lines.get(k).equals("    }"); k++) {
            if (!isComment(lines.get(k)) && lines.get(k).contains("assert")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isComment(String line) {
        String trimmed = line.trim();
        return trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*");
    }

    private static String sourceOf(String className) throws IOException {
        try (Stream<Path> files = Files.walk(TEST_SOURCES)) {
            Path file = files.filter(f -> f.getFileName().toString().equals(className + ".java")).findFirst().orElseThrow();
            return Files.readString(file);
        }
    }

    /** Перевірка самої перевірки: що вона зараховує, а що ні. */
    @Test
    void theMarkerCheckRejectsWhatItIsMeantToRefuse() {
        String good = """
                class T {
                    // DEV-AB: що перевіряємо
                    @Test
                    void checks() {
                        assertThat(1).isEqualTo(1);
                    }
                }
                """.replace("\n", "\n");
        String helper = good.replace("    @Test\n", "");
        String noAssertion = good.replace("assertThat(1).isEqualTo(1);", "doSomething();");
        String assertionOnlyInAComment = good.replace("assertThat(1).isEqualTo(1);", "// assertThat(1)");
        String strayConstant = "class T { static final String ID = \"DEV-AB\"; }";
        String corpusEntry = "    Map.entry(\"=1+1\", \"DEV-AB\"),";
        String otherNumber = good.replace("DEV-AB", "DEV-ABC");
        assertThat(marksAnAssertingMethod(good, "DEV-AB")).isTrue();
        assertThat(marksAnAssertingMethod(corpusEntry, "DEV-AB")).as("запис корпусу порівняння").isTrue();
        assertThat(marksAnAssertingMethod(helper, "DEV-AB")).as("допоміжний метод без анотації тесту").isFalse();
        assertThat(marksAnAssertingMethod(noAssertion, "DEV-AB")).as("метод без твердження").isFalse();
        assertThat(marksAnAssertingMethod(assertionOnlyInAComment, "DEV-AB")).as("твердження лише в коментарі").isFalse();
        assertThat(marksAnAssertingMethod(strayConstant, "DEV-AB")).as("довільна рядкова константа").isFalse();
        assertThat(marksAnAssertingMethod(otherNumber, "DEV-AB")).as("інший номер із тим самим початком").isFalse();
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

    /** Один ідентифікатор — одне значення: таблиця збоїв у README і каталог перевірок мають однаковий набір FI-номерів. */
    @Test
    void faultInjectionIdentifiersMeanTheSameInTheDesignDocAndTheCatalog() throws IOException {
        Set<String> inDesign = tableRows(read("README.md"), "FI-").stream().map(r -> r.split("\\|")[1].trim()).collect(Collectors.toSet());
        List<String> inCatalog = tableRows(read("docs/test-catalog.md"), "FI-").stream().map(r -> r.split("\\|")[1].trim()).toList();
        assertThat(inCatalog).doesNotHaveDuplicates();
        assertThat(inCatalog).containsExactlyInAnyOrderElementsOf(inDesign);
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
            // назва функції — ціле слово: «IF(» не повинно знаходитися всередині «SUMIF(»
            Pattern call = Pattern.compile("(?<![A-Z0-9_.])" + Pattern.quote(name) + "\\(");
            assertThat(units.lines().filter(l -> !isComment(l)).anyMatch(l -> call.matcher(l).find()))
                    .as("%s: немає прикладів у модульних тестах (згадка в коментарі не рахується)", name).isTrue();
            assertThat(call.matcher(corpus).find()).as("%s: немає рядків у диференційному корпусі", name).isTrue();
        }
    }
}
