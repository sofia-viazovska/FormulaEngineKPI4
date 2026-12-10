package formulaengine.differential;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import formulaengine.differential.LibreOffice.Observed;
import formulaengine.value.EmptyValue;
import formulaengine.value.ErrorValue;
import formulaengine.value.LogicalValue;
import formulaengine.value.NumberValue;
import formulaengine.value.TextValue;
import formulaengine.value.Value;
import formulaengine.workbook.Sheet;
import formulaengine.workbook.Workbook;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * D-01, D-02: ті самі формули в нашому двигуні й у LibreOffice. Якщо LibreOffice не знайдено, тести пропускаються
 * (шлях можна задати змінною {@code FORMULAENGINE_SOFFICE}) із попередженням у консолі; з
 * {@code -Dformulaengine.requireLibreOffice=true} його відсутність — збій, а не пропуск. Звіт — {@code target/differential/report.txt}.
 */
class DifferentialTest {

    private static final Path WORK = Path.of("target", "differential");
    private static final String REQUIRE_PROPERTY = "formulaengine.requireLibreOffice";
    private static final String ANY_VERSION_PROPERTY = "formulaengine.differential.anyVersion";
    private static final String REFERENCE_VERSION = "LibreOffice 26.8.";

    static Workbook ourBook(Scenario scenario, boolean viaEdits) {
        Workbook book = new Workbook();
        Sheet sheet = book.addSheet(scenario.name());
        if (viaEdits) {
            // D-03: спершу інші дані, потім формули, а потім дані замінюються на справжні — через інкрементальний перерахунок
            for (String address : scenario.data().keySet()) {
                sheet.setCell(address, address.startsWith("B") ? "junk" : "-77");
            }
        } else {
            scenario.data().forEach(sheet::setCell);
        }
        for (int i = 0; i < scenario.formulas().size(); i++) {
            sheet.setCell(scenario.formulaAddress(i), scenario.formulas().get(i));
        }
        if (viaEdits) {
            scenario.data().forEach(sheet::setCell);
        }
        return book;
    }

    private static List<Mismatch> compare(List<Scenario> scenarios, Map<String, Map<String, Observed>> reference, boolean viaEdits) {
        List<Mismatch> mismatches = new ArrayList<>();
        for (Scenario scenario : scenarios) {
            Sheet ours = ourBook(scenario, viaEdits).sheet(scenario.name());
            for (int i = 0; i < scenario.formulas().size(); i++) {
                String address = scenario.formulaAddress(i);
                Observed theirs = reference.get(scenario.name()).get(address);
                Value mine = ours.getValue(address);
                if (!agree(mine, theirs)) {
                    mismatches.add(new Mismatch(scenario, address, scenario.formulas().get(i), mine, theirs));
                }
            }
        }
        return mismatches;
    }

    static boolean agree(Value mine, Observed theirs) {
        return switch (mine) {
            case NumberValue n -> switch (theirs) {
                case Observed.Num t -> close(n.value(), t.value());
                default -> false; // число проти логічного — розбіжність типів, її треба пояснити, а не прощати
            };
            case TextValue s -> switch (theirs) {
                case Observed.Text t -> s.value().equals(t.value());
                case Observed.Empty t -> s.value().isEmpty(); // пустий рядок LibreOffice записує без типу значення
                default -> false;
            };
            case LogicalValue b -> switch (theirs) {
                case Observed.Bool t -> close(b.value() ? 1 : 0, t.number());
                default -> false;
            };
            case ErrorValue e -> theirs instanceof Observed.Error t && e.code().literal().equals(t.literal());
            case EmptyValue e -> theirs instanceof Observed.Empty;
        };
    }

    private static boolean close(double a, double b) {
        return Math.abs(a - b) <= 1e-13 * Math.max(Math.abs(a), Math.abs(b));
    }

    record Mismatch(Scenario scenario, String address, String formula, Value ours, Observed theirs) {

        private String referenced() {
            StringBuilder text = new StringBuilder();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\[\\.E(\\d+)\\]").matcher(formula);
            while (m.find()) {
                int row = Integer.parseInt(m.group(1));
                text.append("\n    E").append(row).append(" = ").append(scenario.formulas().get(row - 1));
            }
            return text.toString();
        }

        @Override
        public String toString() {
            return scenario.name() + "!" + address + "  " + formula + "\n    ours: " + ours + "\n    LO:   " + theirs
                    + "\n    data: " + scenario.data() + referenced();
        }
    }

    private static void run(String title, List<Scenario> scenarios, boolean viaEdits) throws IOException, InterruptedException {
        Optional<LibreOffice> libreOffice = LibreOffice.locate();
        if (libreOffice.isEmpty()) {
            String warning = "LibreOffice is not installed (set FORMULAENGINE_SOFFICE): the differential tests are skipped, so function values "
                    + "are not compared with an external reference in this run";
            if (Boolean.getBoolean(REQUIRE_PROPERTY)) {
                fail(warning);
            }
            System.err.println("WARNING: " + warning + ". Run with -D" + REQUIRE_PROPERTY + "=true to make this a failure.");
        }
        assumeTrue(libreOffice.isPresent(), "LibreOffice is not installed (set FORMULAENGINE_SOFFICE)");
        // очікування й усі відхилення в docs/deviations.md зняті на LibreOffice 26.8.x; інша версія поводиться інакше
        // (наприклад, MATCH з типом за межами −1…1), тож її розбіжності не означають помилку рушія
        String version = libreOffice.get().version();
        if (!version.contains(REFERENCE_VERSION) && !Boolean.getBoolean(ANY_VERSION_PROPERTY)) {
            String message = "the differential expectations were taken on " + REFERENCE_VERSION + "x, but this is " + version
                    + " (run with -D" + ANY_VERSION_PROPERTY + "=true to compare anyway)";
            if (Boolean.getBoolean(REQUIRE_PROPERTY)) {
                fail(message);
            }
            System.err.println("WARNING: " + message + ": the differential tests are skipped");
            assumeTrue(false, message);
        }
        Files.createDirectories(WORK);
        // кожен запуск — у власній теці: паралельні тести й повторні запуски не псують файли одне одного
        Path runDirectory = Files.createTempDirectory(WORK, title + "-");
        Map<String, Map<String, Observed>> reference = libreOffice.get().evaluate(scenarios, runDirectory);
        List<Mismatch> mismatches = compare(scenarios, reference, viaEdits);
        int total = scenarios.stream().mapToInt(s -> s.formulas().size()).sum();
        System.err.println("DIFFERENTIAL " + title + ": " + total + " formulas compared with LibreOffice " + version);
        Map<String, List<Mismatch>> byDeviation = new TreeMap<>();
        List<Mismatch> unexplained = new ArrayList<>();
        for (Mismatch mismatch : mismatches) {
            Optional<String> id = KnownDivergences.explain(mismatch);
            if (id.isPresent()) {
                byDeviation.computeIfAbsent(id.get(), k -> new ArrayList<>()).add(mismatch);
            } else {
                unexplained.add(mismatch);
            }
        }
        StringBuilder report = new StringBuilder("Reference: " + libreOffice.get().version() + "\n" + title + ": " + total + " formulas, " + mismatches.size() + " differences, "
                + unexplained.size() + " unexplained\n");
        byDeviation.forEach((id, list) -> report.append("  ").append(id).append(": ").append(list.size()).append('\n'));
        for (Mismatch mismatch : unexplained) {
            report.append(mismatch).append('\n');
        }
        report.append("--- explained ---\n");
        byDeviation.forEach((id, list) -> list.forEach(m -> report.append(id).append("  ").append(m).append('\n')));
        Files.writeString(runDirectory.resolve("report.txt"), report.toString());
        assertThat(unexplained).as(report.toString()).isEmpty();
    }

    @Test
    void curatedFormulasAgreeWithLibreOffice() throws IOException, InterruptedException {
        run("D-01", List.of(CuratedCorpus.scenario()), false);
    }

    @Test
    void everyKindOfCellAgreesWithLibreOffice() throws IOException, InterruptedException {
        run("D-04", List.of(CuratedCorpus.kindsScenario()), false);
    }

    @Test
    void randomFormulasAgreeWithLibreOffice() throws IOException, InterruptedException {
        run("D-02", new CorpusGenerator(Long.getLong("formulaengine.seed", 20261115L)).scenarios(40, 40), false);
    }

    @Test
    void formulasRecalculatedAfterEditsAgreeWithLibreOffice() throws IOException, InterruptedException {
        run("D-03", new CorpusGenerator(Long.getLong("formulaengine.seed", 20261115L) + 1).scenarios(40, 40), true);
    }
}
