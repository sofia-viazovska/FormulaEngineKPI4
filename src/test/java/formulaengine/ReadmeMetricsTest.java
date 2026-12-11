package formulaengine;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Числа, які можна перерахувати за секунди (рядки коду), в README і в docs/metrics.md мають збігатися з кодом: застаріле число
 * валить збірку, а не рецензента. Усе, що вимагає довгого прогону (PIT, JaCoCo), пише scripts/update-metrics.py в docs/metrics.md
 * і позначає УСТАРІЛО, а README на ці числа лише посилається. Виправлення: {@code python3 scripts/update-metrics.py}.
 */
class ReadmeMetricsTest {

    private static final Path ROOT = Path.of("").toAbsolutePath();
    private static final Pattern PACKAGE_ROW = Pattern.compile("^\\| ((?:`[a-z.]+`(?:, )?)+) \\|.*\\| (\\d+) \\|$", Pattern.MULTILINE);

    /** Як scripts/loc.sh: без порожніх рядків і тих, що починаються з коментаря. */
    private static long loc(Path directory) throws IOException {
        try (Stream<Path> files = Files.walk(directory)) {
            long total = 0;
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                for (String line : Files.readAllLines(file)) {
                    String s = line.strip();
                    if (!s.isEmpty() && !s.startsWith("//") && !s.startsWith("/*") && !s.startsWith("*")) {
                        total++;
                    }
                }
            }
            return total;
        }
    }

    private static long packagesLoc(String names) throws IOException {
        List<String> packages = new ArrayList<>();
        for (String name : names.split(", ")) {
            packages.add(name.replace("`", ""));
        }
        long total = 0;
        for (String p : packages) {
            boolean nested = packages.stream().anyMatch(q -> !q.equals(p) && p.startsWith(q + "."));
            if (!nested) {
                total += loc(ROOT.resolve("src/main/java/formulaengine").resolve(p.replace('.', '/')));
            }
        }
        return total;
    }

    @Test
    void theLinesOfCodePerPackageInTheReadmeMatchTheSource() throws IOException {
        String readme = Files.readString(ROOT.resolve("README.md"));
        Matcher m = PACKAGE_ROW.matcher(readme);
        int rows = 0;
        while (m.find()) {
            rows++;
            assertThat(Long.parseLong(m.group(2))).as("рядки пакетів %s у README", m.group(1)).isEqualTo(packagesLoc(m.group(1)));
        }
        assertThat(rows).as("рядків таблиці пакетів у README").isGreaterThanOrEqualTo(9);
    }

    @Test
    void everyMentionOfTheTotalInTheReadmeAndTheMetricsFileMatchesTheSource() throws IOException {
        long total = loc(ROOT.resolve("src/main/java"));
        String readme = Files.readString(ROOT.resolve("README.md"));
        Matcher m = Pattern.compile("(?:^\\| Разом \\| \\| |^\\| Увесь `src/main/java` \\| \\d+ \\| |Увесь `src/main/java`[^|\\n]*?— )(\\d+)", Pattern.MULTILINE).matcher(readme);
        int mentions = 0;
        while (m.find()) {
            mentions++;
            assertThat(Long.parseLong(m.group(1))).as("загальна кількість рядків у README: %s", m.group()).isEqualTo(total);
        }
        assertThat(mentions).isGreaterThanOrEqualTo(3);
        assertThat(Files.readString(ROOT.resolve("docs/metrics.md"))).contains("| Разом (`src/main/java`) | " + total + " |");
    }

    private static int maxNumber(String text, String prefix) {
        Matcher m = Pattern.compile("^\\| " + prefix + "-(\\d+)", Pattern.MULTILINE).matcher(text);
        int max = 0;
        while (m.find()) {
            max = Math.max(max, Integer.parseInt(m.group(1)));
        }
        return max;
    }

    @Test
    void theRangesOfIdentifiersInTheReadmeMatchTheDeviationsAndTheCatalogue() throws IOException {
        String readme = Files.readString(ROOT.resolve("README.md"));
        String deviations = Files.readString(ROOT.resolve("docs/deviations.md"));
        String catalogue = Files.readString(ROOT.resolve("docs/test-catalog.md"));
        assertThat(readme).contains("DEV-01…DEV-" + maxNumber(deviations, "DEV"));
        assertThat(readme).contains("DEV-36…DEV-" + maxNumber(deviations, "DEV"));
        assertThat(readme).contains(String.format("U-01…U-%02d", maxNumber(catalogue, "U")));
        assertThat(readme).contains(String.format("G-01…G-%02d", maxNumber(catalogue, "G")));
        assertThat(readme).doesNotContain("DEV-01…DEV-" + (maxNumber(deviations, "DEV") - 1) + ")");
    }

    @Test
    void theNumberOfHandPickedFormulasInTheReadmeMatchesTheCatalogue() throws IOException {
        String readme = Files.readString(ROOT.resolve("README.md"));
        Matcher catalogue = Pattern.compile("^\\| D-01 \\| L3 \\| (\\d+) ", Pattern.MULTILINE)
                .matcher(Files.readString(ROOT.resolve("docs/test-catalog.md")));
        assertThat(catalogue.find()).isTrue();
        assertThat(readme).contains(catalogue.group(1) + " підібран");
    }

    @Test
    void theTestCountAndCoverageInTheReadmeTableMatchTheMetricsFile() throws IOException {
        String readme = Files.readString(ROOT.resolve("README.md"));
        String metrics = Files.readString(ROOT.resolve("docs/metrics.md"));
        Matcher tests = Pattern.compile("^(\\d+) за Surefire", Pattern.MULTILINE).matcher(metrics);
        assertThat(tests.find()).isTrue();
        assertThat(readme).contains("| Тести | 821 | " + tests.group(1) + " |");
        Matcher mentions = Pattern.compile("(\\d+) тест(?:ів|и)?[,. ]").matcher(readme);
        int found = 0;
        while (mentions.find()) {
            if (mentions.group(1).length() >= 4) { // «7302 тести»: лише згадки загальної кількості
                found++;
                assertThat(mentions.group(1)).as("кількість тестів у README: %s", mentions.group()).isEqualTo(tests.group(1));
            }
        }
        assertThat(found).as("згадок загальної кількості тестів у README").isGreaterThanOrEqualTo(1);
        Matcher branches = Pattern.compile("Гілки: (\\d+) з (\\d+) \\(([\\d,]+) %\\)").matcher(metrics);
        assertThat(branches.find()).isTrue();
        assertThat(readme).contains("| " + branches.group(3) + " % (" + branches.group(1) + " з " + branches.group(2) + ") |");
        Matcher mutants = Pattern.compile("разом \\d+, ([\\d,]+) %\\), SURVIVED (\\d+)").matcher(metrics);
        assertThat(mutants.find()).isTrue();
        assertThat(readme).contains(mutants.group(1) + " % (").contains("вижило " + mutants.group(2) + ", усі розібрані");
    }
}
