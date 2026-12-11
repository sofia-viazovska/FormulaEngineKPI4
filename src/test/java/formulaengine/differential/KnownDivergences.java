package formulaengine.differential;

import formulaengine.differential.LibreOffice.Observed;
import formulaengine.value.ErrorCode;
import formulaengine.value.ErrorValue;
import formulaengine.value.LogicalValue;
import formulaengine.value.NumberValue;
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
        // DEV-39 поза MOD: у формулі кілька різних помилок, ми віддаємо одну, LibreOffice — іншу з тих самих
        if (mismatch.ours() instanceof ErrorValue && mismatch.theirs() instanceof Observed.Error
                && bothAreAmongTheErrorsOfTheParts(mismatch, closure)) {
            return Optional.of("DEV-39");
        }
        // DEV-51: MEDIAN без жодного числа — #NUM! у нас, #VALUE! у LibreOffice
        if (mismatch.ours() instanceof ErrorValue ours && ours.code() == ErrorCode.NUM && mismatch.theirs() instanceof Observed.Error theirs
                && theirs.literal().equals("#VALUE!") && medianOfNoNumbers(mismatch)) {
            return Optional.of("DEV-51");
        }
        // DEV-42 для довжини: LEN числа, записаного текстом (найкоротший запис проти 15 цифр)
        if (mismatch.ours() instanceof NumberValue && mismatch.theirs() instanceof Observed.Num && lengthOfNumberAsText(mismatch)) {
            return Optional.of("DEV-42");
        }
        // DEV-80: формула-посилання на порожню клітинку дає у нас 0, у LibreOffice — «порожній» результат
        if (readsEmptyCellThroughAFormula(mismatch, closure)) {
            return Optional.of("DEV-80");
        }
        // DEV-46: LibreOffice розрізняє регістр у порівнянні тексту; пояснено лише тоді, коли порівняння з урахуванням регістру
        // (EXACT) чи інша гілка IF у нашому рушії дають саме те, що LibreOffice
        if (comparesCaseFoldedText(inlined(mismatch)) && reproducedWithCaseSensitiveComparison(mismatch)) {
            return Optional.of("DEV-46");
        }
        // DEV-42: число як текст — ми пишемо найкоротший запис, що читається назад, LibreOffice округлює до 15 цифр
        if (mismatch.ours() instanceof TextValue ours && mismatch.theirs() instanceof Observed.Text theirs
                && (roundedTo15Digits(ours.value()).equals(roundedTo15Digits(theirs.value())) || sameDigitsRoundedTo(ours.value(), theirs.value())
                        || reproducedWithFifteenDigitReferences(mismatch) || reproducedAsConcatenationOfFifteenDigitNumbers(mismatch))) {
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

    /** Функції, що передають текст далі й не міняють регістр: {@code UPPER} усередині них лишається частиною операнда порівняння. */
    private static final Pattern TEXT_PRESERVING = Pattern.compile("(SUBSTITUTE|TRIM|LEFT|RIGHT|MID|REPT|IF)\\($");

    /**
     * DEV-46 стосується порівняння тексту з урахуванням регістру, тож виклик {@code UPPER}/{@code LOWER} має бути частиною
     * операнда порівняння: оператор {@code = <> < > <= >=} стоїть у тому ж сегменті аргументів або в сегменті групувальної
     * дужки, що охоплює виклик (через {@code &} і дужки групування), але не за межею виклику іншої функції. Оператор усередині
     * рядка-критерію ({@code ">1"}) чи над {@code LEN(UPPER(x))>0} не рахується: там регістр порівняння не міняє.
     */
    static boolean comparesCaseFoldedText(String closure) {
        String stripped = withoutLiterals(closure);
        String text = stripped.startsWith("=") ? stripped.substring(1) : stripped; // знак формули — не оператор порівняння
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
                boolean grouping = open >= 0 && (open == 0 || !Character.isLetterOrDigit(text.charAt(open - 1)) && text.charAt(open - 1) != '.'
                        || TEXT_PRESERVING.matcher(text.substring(0, open + 1)).find());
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

    private static final Pattern SQUARE_REFERENCE = Pattern.compile("\\[[^\\]]+\\]");

    /**
     * DEV-39, загальний випадок: формула містить кілька різних помилок (серед аргументів її викликів і посилань на діапазони,
     * які наш рушій обчислює окремо), а наша й LibreOffice-ова помилки — дві з них. Розбіжність, чия помилка LibreOffice
     * не є помилкою жодної частини формули, лишається непоясненою.
     */
    static boolean bothAreAmongTheErrorsOfTheParts(DifferentialTest.Mismatch mismatch, String closure) {
        java.util.Set<ErrorValue> errors = new java.util.LinkedHashSet<>();
        String text = withoutLiterals(closure);
        Matcher call = Pattern.compile("[A-Z][A-Z0-9.]*\\(").matcher(closure);
        while (call.find()) {
            int close = matchingClose(closure, call.end() - 1);
            if (close > call.end() && close < closure.length() && errorOf(mismatch, "=" + closure.substring(call.start(), close + 1)) instanceof ErrorValue whole) {
                errors.add(whole);
            }
            for (int index = 0; index < 30; index++) {
                String argument = argument(closure, call.end(), index);
                if (argument == null) {
                    break;
                }
                if (!argument.isBlank() && errorOf(mismatch, "=" + argument) instanceof ErrorValue e) {
                    errors.add(e);
                }
            }
        }
        Matcher reference = SQUARE_REFERENCE.matcher(text);
        while (reference.find()) {
            if (errorOf(mismatch, "=SUM(" + reference.group() + ")") instanceof ErrorValue e) {
                errors.add(e);
            }
        }
        return errors.size() >= 2 && errors.contains(mismatch.ours())
                && errors.stream().anyMatch(e -> DifferentialTest.agree(e, mismatch.theirs())
                        || mismatch.theirs() instanceof Observed.Error t && INTERNAL_CODES.getOrDefault(t.literal(), Set.of()).contains(e.code()));
    }

    /** DEV-51: формула (чи формула, на яку вона спирається) містить {@code MEDIAN(x)}, і в {@code x} за нашим підрахунком немає жодного числа. */
    static boolean medianOfNoNumbers(DifferentialTest.Mismatch mismatch) {
        String closure = closure(mismatch);
        int from = 0;
        while ((from = closure.indexOf("MEDIAN(", from)) >= 0) {
            from += "MEDIAN(".length();
            String inner = argument(closure, from, 0);
            if (inner != null && argument(closure, from, 1) == null
                    && errorOf(mismatch, "=COUNT(" + inner + ")") instanceof NumberValue n && n.value() == 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * DEV-42: вся формула — {@code LEN(x)}, де {@code x} у нас текст {@code t} з числом у найкоротшому записі, а LibreOffice
     * округлює число до 15 цифр: наша довжина дорівнює довжині {@code t}, їхня — довжині {@code t} з числами, округленими до 15 цифр.
     */
    static boolean lengthOfNumberAsText(DifferentialTest.Mismatch mismatch) {
        String formula = mismatch.formula();
        if (!formula.startsWith("=LEN(") || !formula.endsWith(")")) {
            return false;
        }
        if (!(errorOf(mismatch, formula.substring(0, formula.length() - 1).replaceFirst("^=LEN\\(", "=")) instanceof TextValue text)) {
            return false;
        }
        return mismatch.ours() instanceof NumberValue ours && mismatch.theirs() instanceof Observed.Num theirs
                && ours.value() == text.value().codePointCount(0, text.value().length())
                && theirs.value() == roundedTo15Digits(text.value()).codePointCount(0, roundedTo15Digits(text.value()).length())
                && ours.value() != theirs.value();
    }

    private static final Pattern PURE_REFERENCE = Pattern.compile("^=\\[\\.([A-Z]+[0-9]+)\\]$");

    /**
     * DEV-80: LibreOffice зберігає результат {@code =[.X]} над порожньою {@code X} «порожнім», а ми — числом 0. Розбіжність пояснена
     * лише тоді, коли наш рушій, у якого такі формули замінено прямим посиланням на порожню клітинку (так їх читає LibreOffice),
     * дає саме значення LibreOffice. Сама формула {@code =[.X]} пояснена, якщо ми дали 0, а вони — порожнє.
     */
    static boolean readsEmptyCellThroughAFormula(DifferentialTest.Mismatch mismatch, String closure) {
        Scenario scenario = mismatch.scenario();
        java.util.List<String> formulas = new java.util.ArrayList<>(scenario.formulas());
        boolean replaced = false;
        for (int pass = 0; pass < 6; pass++) {
            Set<String> formulaCells = new java.util.HashSet<>();
            for (int i = 0; i < formulas.size(); i++) {
                formulaCells.add(scenario.formulaAddress(i));
            }
            Map<String, String> aliases = new java.util.HashMap<>(); // адреса формули -> порожня клітинка, яку вона читає
            for (int i = 0; i < formulas.size(); i++) {
                Matcher m = PURE_REFERENCE.matcher(formulas.get(i));
                if (m.find() && !scenario.data().containsKey(m.group(1)) && !formulaCells.contains(m.group(1))) {
                    aliases.put(scenario.formulaAddress(i), m.group(1));
                }
            }
            boolean changed = false;
            for (int i = 0; i < formulas.size(); i++) {
                String formula = formulas.get(i);
                if (aliases.containsKey(scenario.formulaAddress(i))) {
                    continue;
                }
                for (Map.Entry<String, String> alias : aliases.entrySet()) {
                    String reference = "[." + alias.getKey() + "]";
                    if (formula.contains(reference)) {
                        formula = formula.replace(reference, "[." + alias.getValue() + "]");
                        changed = true;
                    }
                }
                formulas.set(i, formula);
            }
            replaced |= changed;
            if (aliases.containsKey(mismatch.address())) {
                return mismatch.ours() instanceof NumberValue n && n.value() == 0 && mismatch.theirs() instanceof Observed.Empty;
            }
            if (!changed) {
                break;
            }
        }
        if (!replaced) {
            return false;
        }
        Scenario probe = new Scenario(scenario.name(), scenario.data(), formulas);
        Value mine = DifferentialTest.ourBook(probe, false).sheet(probe.name()).getValue(mismatch.address());
        return DifferentialTest.agree(mine, mismatch.theirs());
    }

    /**
     * DEV-42 у склеєному тексті: числа в рядку не відокремити, тож порівнюються цифри. Цифри LibreOffice — наші цифри, округлені до
     * стількох значущих, скільки їх у LibreOffice, а решта символів (знаки, крапки, літери) збігається.
     */
    static boolean sameDigitsRoundedTo(String ours, String theirs) {
        if (!ours.replaceAll("[0-9]", "").equals(theirs.replaceAll("[0-9]", "")) && !ours.replaceAll("[0-9.]", "").equals(theirs.replaceAll("[0-9.]", ""))) {
            return false;
        }
        String o = ours.replaceAll("[^0-9]", "");
        String t = theirs.replaceAll("[^0-9]", "");
        if (o.isEmpty() || t.length() >= o.length() || t.isEmpty()) {
            return false;
        }
        String rounded = new BigDecimal(o).round(new MathContext(t.length())).toBigInteger().toString();
        String expected = rounded.length() > t.length() ? rounded.substring(0, t.length()) : rounded;
        return t.replaceAll("0+$", "").equals(expected.replaceAll("0+$", ""));
    }

    /**
     * DEV-46 як перевірка: LibreOffice порівнює текст з урахуванням регістру. Тож розбіжність пояснена, якщо вся формула — порівняння
     * {@code a=b} чи {@code a<>b}, і наш рушій із {@code EXACT(a;b)} (для {@code <>} — її запереченням через {@code IF}) дає значення LibreOffice, або вся
     * формула — {@code IF(c;x;y)}, а LibreOffice дав значення гілки, яку ми не вибрали (ми вибрали іншу). Решта форм не прощається.
     */
    static boolean reproducedWithCaseSensitiveComparison(DifferentialTest.Mismatch mismatch) {
        String formula = mismatch.formula();
        String text = formula.substring(1).strip();
        while (text.startsWith("(") && matchingClose(text, 0) == text.length() - 1) {
            text = text.substring(1, text.length() - 1).strip(); // ((a)<>b) — те саме порівняння в дужках
        }
        String bare = withoutLiterals(text);
        int split = -1;
        boolean notEqual = false;
        int depth = 0;
        for (int i = 0; i < bare.length() && split < 0; i++) {
            char c = bare.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            } else if (depth == 0 && c == '=' && (i == 0 || "<>".indexOf(bare.charAt(i - 1)) < 0)) {
                split = i;
            } else if (depth == 0 && c == '<' && i + 1 < bare.length() && bare.charAt(i + 1) == '>') {
                split = i;
                notEqual = true;
            }
        }
        if (split > 0) {
            int cut = literalAwareIndex(text, bare, split);
            String left = text.substring(0, cut);
            String right = text.substring(cut + (notEqual ? 2 : 1));
            String exact = "EXACT(" + left + ";" + right + ")";
            return DifferentialTest.agree(errorOf(mismatch, "=" + (notEqual ? "IF(" + exact + ";FALSE();TRUE())" : exact)), mismatch.theirs());
        }
        if (text.startsWith("IF(") && text.endsWith(")")) {
            String whenTrue = argument(text, 3, 1);
            String whenFalse = argument(text, 3, 2);
            if (whenTrue == null || whenFalse == null) {
                return false;
            }
            Value first = errorOf(mismatch, "=" + whenTrue);
            Value second = errorOf(mismatch, "=" + whenFalse);
            boolean oursIsTrueBranch = first.equals(mismatch.ours());
            boolean oursIsFalseBranch = second.equals(mismatch.ours());
            return oursIsTrueBranch && !oursIsFalseBranch && DifferentialTest.agree(second, mismatch.theirs())
                    || oursIsFalseBranch && !oursIsTrueBranch && DifferentialTest.agree(first, mismatch.theirs());
        }
        return false;
    }

    /** Позиція в тексті з літералами, що відповідає позиції {@code index} у тексті, де літерали спрощено до {@code ""}. */
    private static int literalAwareIndex(String text, String bare, int index) {
        int t = 0;
        int b = 0;
        while (b < index) {
            if (text.charAt(t) == '"') {
                t = text.indexOf('"', t + 1) + 1;
                b += 2;
            } else {
                t++;
                b++;
            }
        }
        return t;
    }

    /**
     * DEV-42 у склеєному тексті, де числа в рядку не відокремити цифрами: LibreOffice округлює до 15 цифр кожне число окремо, а не
     * склеєний рядок. Тож формулу з {@code &} розбирають на операнди (вкладені дужки теж), кожен рахує наш рушій, число пишеться
     * з 15 значущими цифрами, а склеєний рядок має дорівнювати тексту LibreOffice.
     */
    static boolean reproducedAsConcatenationOfFifteenDigitNumbers(DifferentialTest.Mismatch mismatch) {
        if (!(mismatch.theirs() instanceof Observed.Text theirs) || mismatch.formula().indexOf('&') < 0) {
            return false;
        }
        String joined = concatenatedWithFifteenDigits(mismatch, mismatch.formula().substring(1));
        return joined != null && joined.equals(theirs.value());
    }

    private static String concatenatedWithFifteenDigits(DifferentialTest.Mismatch mismatch, String expression) {
        String text = expression.strip();
        while (text.startsWith("(") && matchingClose(text, 0) == text.length() - 1) {
            text = text.substring(1, text.length() - 1).strip();
        }
        java.util.List<String> parts = new java.util.ArrayList<>();
        int depth = 0;
        int from = 0;
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                quoted = !quoted;
            } else if (!quoted && (c == '(' || c == '[')) {
                depth++;
            } else if (!quoted && (c == ')' || c == ']')) {
                depth--;
            } else if (!quoted && depth == 0 && c == '&') {
                parts.add(text.substring(from, i));
                from = i + 1;
            }
        }
        if (!parts.isEmpty()) {
            parts.add(text.substring(from));
            StringBuilder out = new StringBuilder();
            for (String part : parts) {
                String piece = concatenatedWithFifteenDigits(mismatch, part);
                if (piece == null) {
                    return null;
                }
                out.append(piece);
            }
            return out.toString();
        }
        Value value = errorOf(mismatch, "=" + text);
        if (value instanceof TextValue t) {
            return t.value();
        }
        if (value instanceof NumberValue n && Double.isFinite(n.value())) {
            return new BigDecimal(n.value()).round(new MathContext(15)).stripTrailingZeros().toPlainString();
        }
        return null;
    }

    /** Формула, у якій посилання на формули сценарію (до глибини 6) замінено їхнім текстом у дужках: UPPER з іншої клітинки стає частиною операнда. */
    static String inlined(DifferentialTest.Mismatch mismatch) {
        String text = mismatch.formula();
        for (int depth = 0; depth < 6; depth++) {
            Matcher m = REFERENCE.matcher(text);
            StringBuilder out = new StringBuilder();
            boolean any = false;
            while (m.find()) {
                int row = Integer.parseInt(m.group(1));
                if (row <= mismatch.scenario().formulas().size()) {
                    any = true;
                    m.appendReplacement(out, Matcher.quoteReplacement("(" + mismatch.scenario().formulas().get(row - 1).substring(1) + ")"));
                } else {
                    m.appendReplacement(out, Matcher.quoteReplacement(m.group()));
                }
            }
            m.appendTail(out);
            text = out.toString();
            if (!any) {
                break;
            }
        }
        return text;
    }

    /**
     * DEV-42 для обрізаного тексту ({@code RIGHT}, {@code MID}…): наш рушій, якому замість числових посилань на формули
     * підставлено їхні значення, округлені до 15 значущих цифр (так число стає текстом у LibreOffice), дає саме те, що LibreOffice.
     */
    static boolean reproducedWithFifteenDigitReferences(DifferentialTest.Mismatch mismatch) {
        Matcher m = REFERENCE.matcher(mismatch.formula());
        StringBuilder out = new StringBuilder();
        boolean replaced = false;
        while (m.find()) {
            if (errorOf(mismatch, "=" + m.group()) instanceof NumberValue n && Double.isFinite(n.value())) {
                String literal = new BigDecimal(n.value()).round(new MathContext(15)).toString();
                m.appendReplacement(out, Matcher.quoteReplacement("(" + literal + ")"));
                replaced = true;
            } else {
                m.appendReplacement(out, Matcher.quoteReplacement(m.group()));
            }
        }
        m.appendTail(out);
        return replaced && DifferentialTest.agree(errorOf(mismatch, out.toString()), mismatch.theirs());
    }
}
