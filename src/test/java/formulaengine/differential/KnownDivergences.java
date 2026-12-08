package formulaengine.differential;

import formulaengine.differential.LibreOffice.Observed;
import formulaengine.value.ErrorCode;
import formulaengine.value.ErrorValue;
import formulaengine.value.LogicalValue;
import formulaengine.value.TextValue;
import formulaengine.value.Value;
import java.math.BigDecimal;
import java.math.MathContext;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Optional;
import java.util.Set;

/**
 * Розбіжності з LibreOffice, які пояснено в docs/deviations.md: кожна має ідентифікатор відхилення.
 * Загальні правила (DEV-36 і правило логічної клітинки) діють усюди; правила за текстом формули (DEV-39, DEV-42, DEV-46) —
 * лише для випадкових корпусів, а підібрані формули мають бути названі поштучно. Правило DEV-36: внутрішній код помилки LibreOffice ({@code Err:5xx}) збігається з нашою помилкою, якщо
 * він міг би її породити; будь-яка інша пара різних помилок має бути названа в {@code expectedDivergences} сценарію.
 */
final class KnownDivergences {

    /** Які наші помилки відповідають внутрішньому коду LibreOffice (Err:502 — «недопустимий аргумент» тощо). */
    private static final Map<String, Set<ErrorCode>> INTERNAL_CODES = Map.of(
            "Err:502", Set.of(ErrorCode.VALUE, ErrorCode.NUM),
            "Err:503", Set.of(ErrorCode.NUM),
            "Err:504", Set.of(ErrorCode.VALUE, ErrorCode.NA, ErrorCode.REF),
            "Err:508", Set.of(ErrorCode.VALUE),
            "Err:511", Set.of(ErrorCode.VALUE),
            "Err:519", Set.of(ErrorCode.VALUE),
            "Err:522", Set.of(ErrorCode.CIRCULAR),
            "Err:523", Set.of(ErrorCode.NUM));

    private KnownDivergences() {
    }

    static Optional<String> explain(DifferentialTest.Mismatch mismatch) {
        Optional<String> named = Optional.ofNullable(mismatch.scenario().expectedDivergences().get(mismatch.formula()));
        if (named.isPresent()) {
            return named;
        }
        String closure = closure(mismatch);
        if (mismatch.ours() instanceof ErrorValue ours && mismatch.theirs() instanceof Observed.Error theirs
                && INTERNAL_CODES.getOrDefault(theirs.literal(), Set.of()).contains(ours.code())
                && canRaiseInternalCode(closure, theirs.literal(), ours.code())) {
            return Optional.of("DEV-36");
        }
        if (readsLogicalCell(mismatch) && logicalCellsAsNumbersAgree(mismatch)) {
            // клітинка з логічним значенням: у LibreOffice це число 1/0 з форматом (DEV-41, DEV-45, DEV-57)
            if (mismatch.ours() instanceof TextValue) {
                return Optional.of("DEV-41");
            }
            return Optional.of(mismatch.ours() instanceof LogicalValue ? "DEV-45" : "DEV-57");
        }
        if (mismatch.scenario().curated()) {
            return Optional.empty(); // нижче — евристики за текстом формули; для підібраних формул розбіжність має бути названа
        }
        // DEV-39: ми віддаємо першу зліва з кількох помилок, MOD у LibreOffice перевіряє дільник першим
        if (mismatch.ours() instanceof ErrorValue && mismatch.theirs() instanceof Observed.Error theirs && theirs.literal().startsWith("#")
                && closure.contains("MOD(") && divisorErrorEqualsTheirs(mismatch, closure)) {
            return Optional.of("DEV-39");
        }
        // DEV-46: LibreOffice розрізняє регістр у порівнянні тексту
        if (mismatch.ours() instanceof LogicalValue && mismatch.theirs() instanceof Observed.Bool
                && comparesCaseFoldedText(closure)) { // лише порівняння з UPPER/LOWER як операндом, а не будь-який логічний результат
            return Optional.of("DEV-46");
        }
        // DEV-42: число як текст — ми пишемо найкоротший запис, що читається назад, LibreOffice округлює до 15 цифр
        if (mismatch.ours() instanceof TextValue ours && mismatch.theirs() instanceof Observed.Text theirs
                && roundedTo15Digits(ours.value()).equals(roundedTo15Digits(theirs.value()))) {
            return Optional.of("DEV-42");
        }
        return Optional.empty();
    }

    /** Функції, що самі ніколи не повертають помилки: внутрішній код LibreOffice з них не виникає (R10, знахідка 2). */
    private static final Set<String> NEVER_ERROR = Set.of("ISBLANK", "ISERROR", "ISNUMBER", "ISTEXT", "COUNT", "COUNTA", "COUNTBLANK",
            "TRUE", "FALSE");

    /** Агрегати: коди LibreOffice дають лише з текстом чи посиланням в аргументах ({@code MIN(1;"abc")} — {@code Err:504}). */
    private static final Set<String> NUMERIC_AGGREGATES = Set.of("SUM", "AVERAGE", "MIN", "MAX", "MEDIAN");

    private static final Pattern FUNCTION_NAME = Pattern.compile("([A-Z][A-Z0-9.]*)\\(");

    /** Текст формули без вмісту рядкових літералів: оператори й дужки всередині лапок не належать формулі. */
    static String withoutLiterals(String formula) {
        return formula.replaceAll("\"[^\"]*\"", "\"\"");
    }

    /**
     * Які функції в формулі можуть дати саме таку пару «внутрішній код LibreOffice → наша помилка». Таблиця зведена з усього
     * корпусу (підібрані, сценарні й випадкові формули, LibreOffice 26.8): {@code Err:502} → {@code #NUM!} там завжди йшов від
     * кореня з від'ємного чи {@code DATE}, → {@code #VALUE!} від {@code LEFT/MID/RIGHT/REPT/SUBSTITUTE} та пошуку, {@code Err:504}
     * від {@code MATCH}, {@code MIN} тощо. Пара без запису в таблиці (інші коди) вимагає хоч однієї функції не з
     * {@link #NEVER_ERROR}. Нова розбіжність пари, джерела якої в формулі немає, не прощається, а має бути названа в сценарії.
     */
    private static final Map<String, Set<String>> RAISERS = Map.of(
            "Err:502/NUM", Set.of("SQRT", "DATE", "LARGE", "SMALL", "^"),
            "Err:502/VALUE", Set.of("LEFT", "RIGHT", "MID", "REPT", "SUBSTITUTE", "FIND", "VLOOKUP", "INDEX", "MATCH", "SUMPRODUCT"),
            "Err:504/VALUE", Set.of("MATCH", "VLOOKUP", "INDEX", "MIN", "MAX", "SUM", "AVERAGE", "MEDIAN"),
            "Err:504/NA", Set.of("MATCH", "VLOOKUP", "INDEX"),
            "Err:504/REF", Set.of("INDEX", "VLOOKUP", "MATCH"));

    /**
     * DEV-36 прощає пару «внутрішній код LibreOffice / наша помилка» лише коли в формулі (разом з формулами, на які вона
     * посилається) є функція, здатна таку пару породити ({@link #RAISERS}). Агрегати ({@link #NUMERIC_AGGREGATES}) над самими
     * числовими літералами, як {@code SUM(1;2)}, не можуть: їм потрібні текст чи посилання. Пара без запису в таблиці: будь-яка
     * функція не з {@link #NEVER_ERROR}; формула без функцій (оператори, посилання) лишається в області правила.
     */
    static boolean canRaiseInternalCode(String closure, String literal, ErrorCode ours) {
        String text = withoutLiterals(closure);
        boolean numericOnly = closure.indexOf('"') < 0 && closure.indexOf('[') < 0;
        Set<String> raisers = RAISERS.get(literal + "/" + ours);
        Matcher m = FUNCTION_NAME.matcher(text);
        boolean any = false;
        if (raisers != null && raisers.contains("^") && text.indexOf('^') >= 0) {
            return true;
        }
        while (m.find()) {
            any = true;
            String name = m.group(1);
            if (raisers != null) {
                if (raisers.contains(name) && !(numericOnly && NUMERIC_AGGREGATES.contains(name))) {
                    return true;
                }
            } else if (!NEVER_ERROR.contains(name) && !(numericOnly && NUMERIC_AGGREGATES.contains(name))) {
                return true;
            }
        }
        return raisers == null && !any;
    }

    /**
     * DEV-46 стосується порівняння тексту з урахуванням регістру, тож виклик {@code UPPER}/{@code LOWER} має бути частиною
     * операнда порівняння: оператор {@code = <> < > <= >=} стоїть у тому ж сегменті аргументів або в сегменті групувальної
     * дужки, що охоплює виклик (через {@code &} і дужки групування), але не за межею виклику іншої функції. Оператор усередині
     * рядка-критерію ({@code ">1"}) чи над {@code LEN(UPPER(x))>0} не рахується: там регістр порівняння не міняє.
     */
    static boolean comparesCaseFoldedText(String closure) {
        String text = withoutLiterals(closure);
        Matcher m = Pattern.compile("(UPPER|LOWER)\\(").matcher(text);
        while (m.find()) {
            int position = m.start();
            while (true) {
                int open = enclosingOpen(text, position);
                int from = open + 1;
                int to = open < 0 ? text.length() : matchingClose(text, open);
                int segmentStart = segmentBoundary(text, from, position, true);
                int segmentEnd = segmentBoundary(text, position, to, false);
                if (hasOperatorAtTopLevel(text, segmentStart, segmentEnd)) {
                    return true;
                }
                boolean grouping = open >= 0 && (open == 0 || !Character.isLetterOrDigit(text.charAt(open - 1)) && text.charAt(open - 1) != '.');
                if (!grouping) {
                    break;
                }
                position = open;
            }
        }
        return false;
    }

    /** Індекс відкритої дужки, що охоплює {@code position}; −1 на верхньому рівні. */
    private static int enclosingOpen(String text, int position) {
        int depth = 0;
        for (int i = position - 1; i >= 0; i--) {
            char c = text.charAt(i);
            if (c == ')') {
                depth++;
            } else if (c == '(') {
                if (depth == 0) {
                    return i;
                }
                depth--;
            }
        }
        return -1;
    }

    private static int matchingClose(String text, int open) {
        int depth = 0;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            depth += c == '(' ? 1 : c == ')' ? -1 : 0;
            if (depth == 0) {
                return i;
            }
        }
        return text.length();
    }

    /** Найближчий {@code ;} рівня {@code from..to} (на глибині 0 щодо нього) до {@code position}; інакше межа діапазону. */
    private static int segmentBoundary(String text, int a, int b, boolean backwards) {
        int depth = 0;
        if (backwards) { // від position=b назад до a
            for (int i = b - 1; i >= a; i--) {
                char c = text.charAt(i);
                depth += c == ')' ? 1 : c == '(' ? -1 : 0;
                if (c == ';' && depth == 0) {
                    return i + 1;
                }
            }
            return a;
        }
        for (int i = a; i < b; i++) {
            char c = text.charAt(i);
            depth += c == '(' ? 1 : c == ')' ? -1 : 0;
            if (c == ';' && depth == 0) {
                return i;
            }
        }
        return b;
    }

    private static boolean hasOperatorAtTopLevel(String text, int from, int to) {
        int depth = 0;
        for (int i = from; i < to; i++) {
            char c = text.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            } else if (depth == 0 && "=<>".indexOf(c) >= 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Перевірка, а не віра: DEV-57 каже, що LibreOffice читає логічну клітинку як число 1/0 скрізь. Тому розбіжність
     * пояснена цим відхиленням лише тоді, коли наш рушій, отримавши замість {@code TRUE}/{@code FALSE} числа 1/0, дає
     * те саме, що LibreOffice. Інакше розбіжність має інше походження й лишається непоясненою.
     */
    private static boolean logicalCellsAsNumbersAgree(DifferentialTest.Mismatch mismatch) {
        Map<String, String> data = new java.util.LinkedHashMap<>();
        mismatch.scenario().data().forEach((address, input) -> data.put(address, switch (input) {
            case "=TRUE()", "=1=1" -> "1";
            case "=FALSE()" -> "0";
            default -> input;
        }));
        Scenario substituted = new Scenario(mismatch.scenario().name(), data, mismatch.scenario().formulas());
        Value mine = DifferentialTest.ourBook(substituted, false).sheet(substituted.name()).getValue(mismatch.address());
        if (mine instanceof formulaengine.value.NumberValue number && mismatch.theirs() instanceof Observed.Bool bool) {
            return Math.abs(number.value() - bool.number()) <= 1e-13 * Math.max(1.0, Math.abs(bool.number())); // число, оформлене як логічне
        }
        return DifferentialTest.agree(mine, mismatch.theirs());
    }

    /**
     * Перевірка, а не віра: DEV-39 каже, що {@code MOD} у LibreOffice перевіряє дільник першим. Тож розбіжність пояснена
     * лише тоді, коли для якогось {@code MOD(} наш рушій, обчисливши його частини окремо, бачить обидві сторони:
     * дільник ({@code MOD(1; дільник)}: помилка дільника або {@code #DIV/0!} для нуля) дає саме помилку LibreOffice,
     * а число ({@code MOD(число; 1)}) дає саме нашу помилку. Розбіжність, у якої помилка LibreOffice не береться з дільника, лишається непоясненою.
     */
    static boolean divisorErrorEqualsTheirs(DifferentialTest.Mismatch mismatch, String closure) {
        int from = 0;
        while ((from = closure.indexOf("MOD(", from)) >= 0) {
            from += "MOD(".length();
            String number = argument(closure, from, 0);
            String divisor = argument(closure, from, 1);
            if (number == null || divisor == null) {
                continue;
            }
            // дільник першим: його помилка (або #DIV/0! для нуля) — те, що дає LibreOffice; число першим — те, що даємо ми
            if (errorOf(mismatch, "=MOD(1;" + divisor + ")") instanceof ErrorValue theirsSide
                    && DifferentialTest.agree(theirsSide, mismatch.theirs())
                    && errorOf(mismatch, "=MOD(" + number + ";1)") instanceof ErrorValue oursSide
                    && oursSide.equals(mismatch.ours())) {
                return true;
            }
        }
        return false;
    }

    /** Наш результат формули, дописаної в кінець сценарію. */
    private static Value errorOf(DifferentialTest.Mismatch mismatch, String formula) {
        java.util.List<String> formulas = new java.util.ArrayList<>(mismatch.scenario().formulas());
        formulas.add(formula);
        Scenario probe = new Scenario(mismatch.scenario().name(), mismatch.scenario().data(), formulas);
        return DifferentialTest.ourBook(probe, false).sheet(probe.name()).getValue(probe.formulaAddress(formulas.size() - 1));
    }

    /** Другий аргумент виклику, чий список аргументів починається в {@code start}; {@code null}, якщо його немає. */
    static String secondArgument(String text, int start) {
        return argument(text, start, 1);
    }

    /** Аргумент виклику з номером {@code index} (з нуля), чий список аргументів починається в {@code start}; {@code null}, якщо його немає. */
    static String argument(String text, int start, int index) {
        int depth = 0;
        int current = 0;
        int argumentStart = start;
        boolean quoted = false;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                quoted = !quoted;
            } else if (quoted) {
                continue;
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                if (depth == 0) {
                    return current == index ? text.substring(argumentStart, i) : null;
                }
                depth--;
            } else if (c == ';' && depth == 0) {
                if (current == index) {
                    return text.substring(argumentStart, i);
                }
                current++;
                argumentStart = i + 1;
            }
        }
        return null;
    }

    private static final Pattern CELLS = Pattern.compile("\\[\\.([A-Z])(\\d+)(?::\\.([A-Z])(\\d+))?\\]");

    /** Чи формула (разом із формулами, на які посилається) читає клітинку даних, значення якої — логічне. */
    private static boolean readsLogicalCell(DifferentialTest.Mismatch mismatch) {
        Matcher m = CELLS.matcher(closure(mismatch));
        while (m.find()) {
            char c1 = m.group(1).charAt(0);
            int r1 = Integer.parseInt(m.group(2));
            char c2 = m.group(3) == null ? c1 : m.group(3).charAt(0);
            int r2 = m.group(4) == null ? r1 : Integer.parseInt(m.group(4));
            for (Map.Entry<String, String> cell : mismatch.scenario().data().entrySet()) {
                String input = cell.getValue();
                char column = cell.getKey().charAt(0);
                int row = Integer.parseInt(cell.getKey().substring(1));
                boolean logical = input.equals("=TRUE()") || input.equals("=FALSE()") || input.equals("=1=1");
                if (logical && column >= Math.min(c1, c2) && column <= Math.max(c1, c2) && row >= Math.min(r1, r2) && row <= Math.max(r1, r2)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static final Pattern REFERENCE = Pattern.compile("\\[\\.E(\\d+)\\]");
    private static final Pattern NUMBER = Pattern.compile("-?\\d+(?:\\.\\d+)?(?:E[+-]?\\d+)?");

    /** Текст формули разом із текстами формул, на які вона посилається (транзитивно): розбіжність могла прийти звідти. */
    private static String closure(DifferentialTest.Mismatch mismatch) {
        LinkedHashSet<Integer> rows = new LinkedHashSet<>();
        StringBuilder text = new StringBuilder(mismatch.formula());
        java.util.ArrayDeque<String> pending = new java.util.ArrayDeque<>(java.util.List.of(mismatch.formula()));
        while (!pending.isEmpty()) {
            Matcher m = REFERENCE.matcher(pending.poll());
            while (m.find()) {
                int row = Integer.parseInt(m.group(1));
                if (row <= mismatch.scenario().formulas().size() && rows.add(row)) {
                    String formula = mismatch.scenario().formulas().get(row - 1);
                    text.append(' ').append(formula);
                    pending.add(formula);
                }
            }
        }
        return text.toString();
    }

    private static String roundedTo15Digits(String text) {
        Matcher m = NUMBER.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String rounded = new BigDecimal(m.group()).round(new MathContext(15)).stripTrailingZeros().toPlainString();
            m.appendReplacement(out, Matcher.quoteReplacement(rounded));
        }
        return m.appendTail(out).toString();
    }
}
