package formulaengine.graph;

import formulaengine.ref.CellRef;
import formulaengine.ref.RangeAddress;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Граф залежностей між клітинками з формулами. Нічого не знає про значення: лише хто від кого залежить,
 * які клітинки треба перерахувати після зміни та в якому порядку.
 */
public final class DependencyGraph {

    private static final Comparator<CellRef> ORDER = Comparator
            .comparing(CellRef::sheet)
            .thenComparingInt((CellRef k) -> k.address().row())
            .thenComparingInt(k -> k.address().column());

    private final Map<CellRef, List<Dependency>> precedents = new HashMap<>();
    private final Set<CellRef> forced = new LinkedHashSet<>();
    /** Залежності від окремих клітинок: клітинка → формули, що її читають. */
    private final Map<CellRef, Set<CellRef>> pointDependents = new HashMap<>();
    /** Залежності від діапазонів: аркуш → діапазон → формули. Пошук перебирає діапазони аркуша лінійно. */
    private final Map<String, Map<RangeAddress, Set<CellRef>>> rangeDependents = new HashMap<>();

    /**
     * Реєструє формулу, замінюючи її попередні залежності.
     *
     * @param forced формула з маркером {@code ==}: входить у кожен перерахунок
     */
    public void setFormula(CellRef cell, Collection<Dependency> dependencies, boolean forced) {
        removeFormula(cell);
        List<Dependency> copy = List.copyOf(dependencies);
        precedents.put(cell, copy);
        for (Dependency dependency : copy) {
            index(dependency).add(cell);
        }
        if (forced) {
            this.forced.add(cell);
        }
    }

    /** Знімає формулу з графа (клітинку очистили або замінили на значення). Для невідомої клітинки нічого не робить. */
    public void removeFormula(CellRef cell) {
        List<Dependency> old = precedents.remove(cell);
        forced.remove(cell);
        if (old == null) {
            return;
        }
        for (Dependency dependency : old) {
            unindex(dependency, cell);
        }
    }

    public boolean isFormula(CellRef cell) {
        return precedents.containsKey(cell);
    }

    public boolean isForced(CellRef cell) {
        return forced.contains(cell);
    }

    public Optional<List<Dependency>> precedentsOf(CellRef cell) {
        return Optional.ofNullable(precedents.get(cell));
    }

    /** Формули, що безпосередньо читають цю клітинку: прямо чи через діапазон. */
    public Set<CellRef> directDependents(CellRef cell) {
        Set<CellRef> result = new LinkedHashSet<>();
        Set<CellRef> direct = pointDependents.get(cell);
        if (direct != null) {
            result.addAll(direct);
        }
        Map<RangeAddress, Set<CellRef>> ranges = rangeDependents.get(cell.sheet());
        if (ranges != null) {
            for (Map.Entry<RangeAddress, Set<CellRef>> entry : ranges.entrySet()) {
                if (entry.getKey().contains(cell.address())) {
                    result.addAll(entry.getValue());
                }
            }
        }
        return result;
    }

    /** Формули, що посилаються на аркуш з цим іменем (навіть якщо його ще немає). */
    public Set<CellRef> formulasReferencingSheet(String sheet) {
        Set<CellRef> result = new LinkedHashSet<>();
        for (Map.Entry<CellRef, List<Dependency>> entry : precedents.entrySet()) {
            for (Dependency dependency : entry.getValue()) {
                if (dependency.sheet().equals(sheet)) {
                    result.add(entry.getKey());
                    break;
                }
            }
        }
        return result;
    }

    public int formulaCount() {
        return precedents.size();
    }

    /**
     * Що перерахувати після зміни цих клітинок: змінені формули, усі, хто залежить від змінених транзитивно,
     * і формули з маркером {@code ==}, у порядку, де попередники йдуть раніше за залежних.
     */
    public RecalcPlan plan(Collection<CellRef> changed) {
        Set<CellRef> affected = new LinkedHashSet<>();
        Deque<CellRef> queue = new ArrayDeque<>();
        Set<CellRef> expanded = new HashSet<>();
        List<CellRef> seeds = new ArrayList<>(changed);
        seeds.addAll(forced);
        for (CellRef seed : seeds) {
            if (isFormula(seed)) {
                affected.add(seed);
            }
            if (expanded.add(seed)) {
                queue.add(seed);
            }
        }
        while (!queue.isEmpty()) {
            for (CellRef dependent : directDependents(queue.poll())) {
                affected.add(dependent);
                if (expanded.add(dependent)) {
                    queue.add(dependent);
                }
            }
        }
        return order(affected);
    }

    // ---- топологічний порядок з виявленням циклів (Тар'ян, без рекурсії)

    private RecalcPlan order(Set<CellRef> affected) {
        Map<CellRef, Integer> index = new HashMap<>();
        Map<CellRef, Integer> low = new HashMap<>();
        Set<CellRef> onStack = new HashSet<>();
        Deque<CellRef> stack = new ArrayDeque<>();
        List<RecalcPlan.Step> reversed = new ArrayList<>();
        for (CellRef start : affected) {
            if (index.containsKey(start)) {
                continue;
            }
            Deque<Frame> work = new ArrayDeque<>();
            work.push(open(start, affected, index, low, stack, onStack));
            while (!work.isEmpty()) {
                Frame frame = work.peek();
                if (frame.successors.hasNext()) {
                    CellRef next = frame.successors.next();
                    if (!index.containsKey(next)) {
                        work.push(open(next, affected, index, low, stack, onStack));
                    } else if (onStack.contains(next)) {
                        low.put(frame.cell, Math.min(low.get(frame.cell), index.get(next)));
                    }
                    continue;
                }
                work.pop();
                if (low.get(frame.cell).equals(index.get(frame.cell))) {
                    close(frame, stack, onStack, reversed);
                }
                if (!work.isEmpty()) {
                    CellRef parent = work.peek().cell;
                    low.put(parent, Math.min(low.get(parent), low.get(frame.cell)));
                }
            }
        }
        List<RecalcPlan.Step> steps = new ArrayList<>(reversed.size());
        for (int i = reversed.size() - 1; i >= 0; i--) {
            steps.add(reversed.get(i));
        }
        return new RecalcPlan(steps);
    }

    private Frame open(CellRef cell, Set<CellRef> affected, Map<CellRef, Integer> index, Map<CellRef, Integer> low,
            Deque<CellRef> stack, Set<CellRef> onStack) {
        int id = index.size();
        index.put(cell, id);
        low.put(cell, id);
        stack.push(cell);
        onStack.add(cell);
        Set<CellRef> successors = new LinkedHashSet<>(directDependents(cell));
        successors.retainAll(affected);
        return new Frame(cell, successors);
    }

    /** Зв'язна компонента закрита: збираємо її з стека; вона циклічна, якщо в ній понад одну клітинку або є самопосилання. */
    private void close(Frame root, Deque<CellRef> stack, Set<CellRef> onStack, List<RecalcPlan.Step> reversed) {
        List<CellRef> members = new ArrayList<>();
        CellRef member;
        do {
            member = stack.pop();
            onStack.remove(member);
            members.add(member);
        } while (!member.equals(root.cell));
        boolean cyclic = members.size() > 1 || root.successors.selfLoop;
        members.sort(ORDER);
        for (int i = members.size() - 1; i >= 0; i--) { // у списку «навиворіт»; після розвороту порядок буде за зростанням
            reversed.add(new RecalcPlan.Step(members.get(i), cyclic));
        }
    }

    private Set<CellRef> index(Dependency dependency) {
        if (dependency.isSingleCell()) {
            CellRef key = new CellRef(dependency.sheet(), dependency.range().topLeft());
            return pointDependents.computeIfAbsent(key, k -> new LinkedHashSet<>());
        }
        return rangeDependents.computeIfAbsent(dependency.sheet(), s -> new LinkedHashMap<>())
                .computeIfAbsent(dependency.range(), r -> new LinkedHashSet<>());
    }

    private void unindex(Dependency dependency, CellRef formula) {
        if (dependency.isSingleCell()) {
            CellRef key = new CellRef(dependency.sheet(), dependency.range().topLeft());
            Set<CellRef> set = pointDependents.get(key);
            set.remove(formula);
            if (set.isEmpty()) {
                pointDependents.remove(key);
            }
            return;
        }
        Map<RangeAddress, Set<CellRef>> ranges = rangeDependents.get(dependency.sheet());
        Set<CellRef> set = ranges.get(dependency.range());
        set.remove(formula);
        if (set.isEmpty()) {
            ranges.remove(dependency.range());
            if (ranges.isEmpty()) {
                rangeDependents.remove(dependency.sheet());
            }
        }
    }

    private static final class Frame {
        final CellRef cell;
        final Successors successors;

        Frame(CellRef cell, Set<CellRef> successors) {
            this.cell = cell;
            this.successors = new Successors(cell, successors);
        }
    }

    /** Ітератор по залежних із позначкою, чи серед них є сама клітинка (самопосилання). */
    private static final class Successors implements Iterator<CellRef> {
        private final Iterator<CellRef> delegate;
        final boolean selfLoop;

        Successors(CellRef cell, Set<CellRef> set) {
            this.delegate = set.iterator();
            this.selfLoop = set.contains(cell);
        }

        @Override
        public boolean hasNext() {
            return delegate.hasNext();
        }

        @Override
        public CellRef next() {
            return delegate.next();
        }
    }
}
