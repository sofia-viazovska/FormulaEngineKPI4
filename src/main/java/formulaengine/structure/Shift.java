package formulaengine.structure;

import formulaengine.parser.Ast;
import formulaengine.parser.Ast.Part;

/**
 * Як зсувається посилання, коли на аркуші вставляють або видаляють рядки чи колонки (5.8).
 * Вставка: все від місця вставки й далі зсувається, діапазон, що її охоплює, розширюється.
 * Видалення: посилання на видалену клітинку стає {@code [#REF!]}, діапазон стискається, а цілком видалений — теж {@code [#REF!]}.
 */
final class Shift {

    /** Результат {@link #cell}, коли клітинка зникла. */
    static final int GONE = -1;

    private final Axis axis;
    private final boolean insert;
    private final int at;
    private final int count;

    Shift(Axis axis, boolean insert, int at, int count) {
        this.axis = axis;
        this.insert = insert;
        this.at = at;
        this.count = count;
    }

    /** Нове значення індексу окремої клітинки; {@link #GONE}, якщо вона зникла. */
    int cell(int index) {
        if (insert) {
            long moved = index >= at ? (long) index + count : index; // у long: count може бути близьким до Integer.MAX_VALUE
            return moved > axis.max() ? GONE : (int) moved;
        }
        if (index < at) {
            return index;
        }
        return index >= at + count ? index - count : GONE;
    }

    /** Зсув посилання; повертає його самого, якщо воно не зачеплене, або {@code BrokenRef}. */
    Ast reference(Ast.Reference ref, String formulaSheet, String targetSheet) {
        String sheet = ref.sheet() == null ? formulaSheet : ref.sheet();
        Integer fromIndex = axis.of(ref.from());
        if (!sheet.equals(targetSheet) || fromIndex == null) {
            return ref;
        }
        if (ref.to() == null) {
            int moved = cell(fromIndex);
            return moved == GONE ? new Ast.BrokenRef() : replace(ref, axis.with(ref.from(), moved), null);
        }
        int toIndex = axis.of(ref.to());
        int low = Math.min(fromIndex, toIndex);
        int high = Math.max(fromIndex, toIndex);
        int[] span = insert ? insertSpan(low, high) : deleteSpan(low, high);
        if (span == null) {
            return new Ast.BrokenRef();
        }
        boolean ascending = fromIndex == low;
        Part from = axis.with(ref.from(), ascending ? span[0] : span[1]);
        Part to = axis.with(ref.to(), ascending ? span[1] : span[0]);
        return replace(ref, from, to);
    }

    private int[] insertSpan(int low, int high) {
        long newLow = low >= at ? (long) low + count : low;
        long newHigh = high >= at ? (long) high + count : high;
        return newLow > axis.max() ? null : new int[] {(int) newLow, (int) Math.min(newHigh, axis.max())};
    }

    private int[] deleteSpan(int low, int high) {
        int end = at + count - 1;
        if (low >= at && high <= end) {
            return null;
        }
        // скільки видалених рядків лежить строго перед low / до high включно: на стільки індекс і зсувається;
        // початок у видаленій частині стає at, кінець — at - 1
        int newLow = low - Math.min(count, Math.max(0, low - at));
        int newHigh = high - Math.min(count, Math.max(0, high - at + 1));
        return new int[] {newLow, newHigh};
    }

    private static Ast replace(Ast.Reference ref, Part from, Part to) {
        return new Ast.Reference(ref.sheet(), ref.sheetAbsolute(), from, to);
    }
}
