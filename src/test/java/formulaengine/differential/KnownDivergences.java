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
 * Загальні правила (DEV-36 і правило логічної клітинки) діють усюди; правила за текстом формули (DEV-38, DEV-39, DEV-42, DEV-46) —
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
        if (mismatch.ours() instanceof ErrorValue ours && mismatch.theirs() instanceof Observed.Error theirs
                && INTERNAL_CODES.getOrDefault(theirs.literal(), Set.of()).contains(ours.code())) {
            return Optional.of("DEV-36");
        }
        String closure = closure(mismatch);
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
        // DEV-38: MOD рахується над десятковим записом з 15 цифр, LibreOffice — над двійковою остачею: різниця в молодших розрядах
        if (closure.contains("MOD(") && mismatch.ours() instanceof formulaengine.value.NumberValue mine
                && mismatch.theirs() instanceof Observed.Num theirsNumber
                && Math.abs(mine.value() - theirsNumber.value()) <= 1e-9 * Math.max(1.0, Math.abs(mine.value()))) {
            return Optional.of("DEV-38");
        }
        // DEV-39: ми віддаємо першу зліва з кількох помилок, MOD у LibreOffice перевіряє дільник першим
        if (mismatch.ours() instanceof ErrorValue && mismatch.theirs() instanceof Observed.Error theirs && theirs.literal().startsWith("#")
                && closure.contains("MOD(")) {
            return Optional.of("DEV-39");
        }
        // DEV-46: LibreOffice розрізняє регістр у порівнянні тексту
        if (mismatch.ours() instanceof LogicalValue && mismatch.theirs() instanceof Observed.Bool
                && (closure.contains("UPPER(") || closure.contains("LOWER("))) {
            return Optional.of("DEV-46");
        }
        // DEV-42: число як текст — ми пишемо найкоротший запис, що читається назад, LibreOffice округлює до 15 цифр
        if (mismatch.ours() instanceof TextValue ours && mismatch.theirs() instanceof Observed.Text theirs
                && roundedTo15Digits(ours.value()).equals(roundedTo15Digits(theirs.value()))) {
            return Optional.of("DEV-42");
        }
        return Optional.empty();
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
