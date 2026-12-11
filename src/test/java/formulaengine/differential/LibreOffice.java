package formulaengine.differential;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Еталон для диференційних тестів: той самий аркуш у LibreOffice Calc (headless). Сценарії записуються у плоский
 * ODF (.fods), формули — у синтаксисі OpenFormula (він збігається з нашим), LibreOffice перераховує й зберігає
 * файл, ми читаємо значення клітинок.
 */
final class LibreOffice {

    /** Те, що LibreOffice обчислив у клітинці. */
    sealed interface Observed {
        record Num(double value) implements Observed { }

        record Text(String value) implements Observed { }

        /** LibreOffice не має окремого логічного типу: це число з форматом «логічне» (TRUE = 1, але може бути й -1). */
        record Bool(double number) implements Observed { }

        record Error(String literal) implements Observed { }

        record Empty() implements Observed { }
    }

    private static final String ODF_HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<office:document xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:of=\"urn:oasis:names:tc:opendocument:xmlns:of:1.2\""
            + " office:version=\"1.3\" office:mimetype=\"application/vnd.oasis.opendocument.spreadsheet\">"
            + "<office:body><office:spreadsheet>"
            // DEV-17: критерій — звичайний текст; без цього LibreOffice читає "a.c" чи "ab*" як регулярний вираз
            + "<table:calculation-settings table:use-wildcards=\"false\" table:use-regular-expressions=\"false\"/>\n";

    private static final String ODF_TAIL = "</office:spreadsheet></office:body></office:document>\n";

    private final String executable;

    private LibreOffice(String executable) {
        this.executable = executable;
    }

    /** Версія LibreOffice, на якій зняті очікування (перший рядок виводу {@code --version}); потрапляє у звіт кожного прогону. */
    String version() {
        try {
            Process process = new ProcessBuilder(executable, "--version").redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            process.waitFor(30, TimeUnit.SECONDS);
            return output.lines().findFirst().orElse("unknown version").trim();
        } catch (IOException e) {
            return "unknown version";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "unknown version";
        }
    }

    /** Знаходить LibreOffice: змінна {@code FORMULAENGINE_SOFFICE}, потім типові місця й PATH. */
    static Optional<LibreOffice> locate() {
        List<String> candidates = new ArrayList<>();
        String fromEnv = System.getenv("FORMULAENGINE_SOFFICE");
        if (fromEnv != null && !fromEnv.isBlank()) {
            candidates.add(fromEnv);
        }
        candidates.add("/Applications/LibreOffice.app/Contents/MacOS/soffice");
        candidates.add("/usr/bin/soffice");
        candidates.add("/usr/local/bin/soffice");
        String path = System.getenv("PATH");
        if (path != null) {
            for (String dir : path.split(java.io.File.pathSeparator)) {
                candidates.add(Path.of(dir, "soffice").toString());
            }
        }
        for (String candidate : candidates) {
            if (Files.isExecutable(Path.of(candidate))) {
                return Optional.of(new LibreOffice(candidate));
            }
        }
        return Optional.empty();
    }

    /** Записує сценарії аркушами S0, S1… в один файл, перераховує у LibreOffice й повертає значення формул. */
    Map<String, Map<String, Observed>> evaluate(List<Scenario> scenarios, Path workDir) throws IOException, InterruptedException {
        Files.createDirectories(workDir);
        Path input = workDir.resolve("corpus.fods");
        Path outDir = workDir.resolve("out");
        Files.createDirectories(outDir);
        Files.writeString(input, document(scenarios), StandardCharsets.UTF_8);
        Path profile = workDir.resolve("profile");
        forceEnglishLocale(profile);
        Process process = new ProcessBuilder(executable, "-env:UserInstallation=" + profile.toUri(), "--headless",
                "--convert-to", "fods", "--outdir", outDir.toString(), input.toString())
                .redirectErrorStream(true)
                .redirectOutput(workDir.resolve("soffice.log").toFile())
                .start();
        if (!process.waitFor(300, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException("LibreOffice did not finish in 300 seconds");
        }
        Path output = outDir.resolve("corpus.fods");
        if (process.exitValue() != 0 || !Files.exists(output)) {
            throw new IOException("LibreOffice failed, see " + workDir.resolve("soffice.log"));
        }
        return read(output, scenarios);
    }

    /**
     * Порівняння має бути однаковим на будь-якій машині, а LibreOffice бере десяткову крапку, імена {@code TRUE}/{@code FALSE}
     * і розбір умов {@code SUMIF} з локалі системи (в українській це кома). Тому профіль задає локаль en-US явно.
     */
    static void forceEnglishLocale(Path profile) throws IOException {
        Path user = profile.resolve("user");
        Files.createDirectories(user);
        Files.writeString(user.resolve("registrymodifications.xcu"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <oor:items xmlns:oor="http://openoffice.org/2001/registry" xmlns:xs="http://www.w3.org/2001/XMLSchema" \
                xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
                <item oor:path="/org.openoffice.Setup/L10N"><prop oor:name="ooSetupSystemLocale" oor:op="fuse"><value>en-US</value></prop></item>
                <item oor:path="/org.openoffice.Setup/L10N"><prop oor:name="ooLocale" oor:op="fuse"><value>en-US</value></prop></item>
                <item oor:path="/org.openoffice.Office.Linguistic/General"><prop oor:name="UILocale" oor:op="fuse"><value>en-US</value></prop></item>
                </oor:items>
                """, StandardCharsets.UTF_8);
    }

    private static String document(List<Scenario> scenarios) {
        StringBuilder out = new StringBuilder(ODF_HEAD);
        for (Scenario scenario : scenarios) {
            out.append("<table:table table:name=\"").append(scenario.name()).append("\">\n");
            int rows = Math.max(6, scenario.formulas().size());
            for (int row = 1; row <= rows; row++) {
                out.append("<table:table-row>");
                for (String column : new String[] {"A", "B", "C"}) {
                    out.append(dataCell(scenario.data().get(column + row)));
                }
                out.append("<table:table-cell/>");
                if (row <= scenario.formulas().size()) {
                    out.append("<table:table-cell table:formula=\"of:=").append(escape(scenario.formulas().get(row - 1).substring(1)))
                            .append("\"/>");
                }
                out.append("</table:table-row>\n");
            }
            out.append("</table:table>\n");
        }
        return out.append(ODF_TAIL).toString();
    }

    private static String dataCell(String input) {
        if (input == null) {
            return "<table:table-cell/>";
        }
        if (input.startsWith("=")) {
            return "<table:table-cell table:formula=\"of:=" + escape(input.substring(1)) + "\"/>";
        }
        if (formulaengine.value.NumberText.parse(input).isPresent()) {
            return "<table:table-cell office:value-type=\"float\" office:value=\"" + input + "\"/>";
        }
        return "<table:table-cell office:value-type=\"string\"><text:p>" + escape(input) + "</text:p></table:table-cell>";
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static Map<String, Map<String, Observed>> read(Path file, List<Scenario> scenarios) throws IOException {
        Document document;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            document = factory.newDocumentBuilder().parse(file.toFile());
        } catch (Exception e) {
            throw new IOException("cannot read the LibreOffice output", e);
        }
        Map<String, Map<String, Observed>> result = new HashMap<>();
        NodeList tables = document.getElementsByTagNameNS("urn:oasis:names:tc:opendocument:xmlns:table:1.0", "table");
        for (int i = 0; i < tables.getLength(); i++) {
            Element table = (Element) tables.item(i);
            String name = table.getAttributeNS("urn:oasis:names:tc:opendocument:xmlns:table:1.0", "name");
            Scenario scenario = scenarios.stream().filter(s -> s.name().equals(name)).findFirst().orElse(null);
            if (scenario != null) {
                result.put(name, readTable(table, scenario));
            }
        }
        return result;
    }

    private static Map<String, Observed> readTable(Element table, Scenario scenario) {
        Map<String, Observed> values = new HashMap<>();
        int row = 0;
        for (Node child = table.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (!(child instanceof Element rowElement) || !"table-row".equals(rowElement.getLocalName())) {
                continue;
            }
            int repeat = repeat(rowElement, "number-rows-repeated");
            int column = 0;
            Observed formulaCell = null;
            for (Node cellNode = rowElement.getFirstChild(); cellNode != null; cellNode = cellNode.getNextSibling()) {
                if (cellNode instanceof Element cell && "table-cell".equals(cell.getLocalName())) {
                    if (column == 4) {
                        formulaCell = observe(cell);
                    }
                    column += repeat(cell, "number-columns-repeated");
                }
            }
            for (int r = 0; r < repeat; r++) {
                row++;
                if (row <= scenario.formulas().size()) {
                    values.put(scenario.formulaAddress(row - 1), formulaCell == null ? new Observed.Empty() : formulaCell);
                }
            }
        }
        return values;
    }

    private static int repeat(Element element, String attribute) {
        String value = element.getAttributeNS("urn:oasis:names:tc:opendocument:xmlns:table:1.0", attribute);
        return value.isEmpty() ? 1 : Integer.parseInt(value);
    }

    private static Observed observe(Element cell) {
        String office = "urn:oasis:names:tc:opendocument:xmlns:office:1.0";
        String type = cell.getAttributeNS(office, "value-type");
        String calcext = cell.getAttributeNS("urn:org:documentfoundation:names:experimental:calc:xmlns:calcext:1.0", "value-type");
        String shown = shownText(cell);
        if ("error".equals(calcext)) {
            return new Observed.Error(shown);
        }
        return switch (type) {
            case "float", "percentage", "currency" -> new Observed.Num(Double.parseDouble(cell.getAttributeNS(office, "value")));
            case "boolean" -> new Observed.Bool(booleanNumber(cell.getAttributeNS(office, "boolean-value")));
            case "date" -> new Observed.Num(serialOf(cell.getAttributeNS(office, "date-value")));
            case "string" -> new Observed.Text(cell.hasAttributeNS(office, "string-value") ? cell.getAttributeNS(office, "string-value") : shown);
            default -> new Observed.Empty();
        };
    }

    private static final java.util.regex.Pattern DATE = java.util.regex.Pattern.compile("(-?\\d+)-(\\d\\d)-(\\d\\d)(?:T(\\d\\d:\\d\\d:\\d\\d(?:\\.\\d+)?))?");

    private static double booleanNumber(String text) {
        return switch (text) {
            case "true" -> 1;
            case "false" -> 0;
            default -> Double.parseDouble(text);
        };
    }

    private static double serialOf(String date) {
        java.util.regex.Matcher m = DATE.matcher(date);
        if (!m.matches()) {
            throw new IllegalArgumentException("unexpected date: " + date);
        }
        int year = Integer.parseInt(m.group(1));
        if (year < 0) {
            year++; // xsd:date не має року 0 (−0001 — 1 р. до н. е.), а ISO-8601 у java.time має (0 — 1 р. до н. е.)
        }
        LocalDate day = LocalDate.of(year, Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
        double serial = ChronoUnit.DAYS.between(LocalDate.of(1899, 12, 30), day);
        if (m.group(4) != null) {
            serial += java.time.LocalTime.parse(m.group(4)).toNanoOfDay() / 86_400_000_000_000.0;
        }
        return serial;
    }

    private static String shownText(Element cell) {
        StringBuilder text = new StringBuilder();
        NodeList paragraphs = cell.getElementsByTagNameNS("urn:oasis:names:tc:opendocument:xmlns:text:1.0", "p");
        for (int i = 0; i < paragraphs.getLength(); i++) {
            if (i > 0) {
                text.append('\n');
            }
            text.append(paragraphs.item(i).getTextContent());
        }
        return text.toString();
    }
}
