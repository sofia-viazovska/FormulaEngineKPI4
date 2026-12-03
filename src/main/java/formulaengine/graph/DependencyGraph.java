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
    /** Залежності від діапазонів: аркуш → діапазон → формули. */
    private final Map<String, Map<RangeAddress, Set<CellRef>>> rangeDependents = new HashMap<>();
    /** Для кожного аркуша — індекс діапазонів за рядками: клітинку не звіряють з усіма діапазонами аркуша. */
    private final Map<String, RangeIndex> rangeIndexes = new HashMap<>();
    private long rangesExamined;

    /**
     * Скільки записів тримають індекси залежностей. Порожній граф не тримає жодного: після зняття останньої формули
     * не лишається порожніх множин (витоку пам'яті). Потрібен для тесту цього інваріанта.
     */
    int retainedEntries() {
        int count = precedents.size() + forced.size() + pointDependents.size() + rangeDependents.size() + rangeIndexes.size();
        for (Map<RangeAddress, Set<CellRef>> ranges : rangeDependents.values()) {
            count += ranges.size();
        }
        for (RangeIndex index : rangeIndexes.values()) {
            count += index.nodes.size() + index.order.size();
        }
        return count;
    }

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
        RangeIndex ranges = rangeIndexes.get(cell.sheet());
        if (ranges != null) {
            Map<RangeAddress, Set<CellRef>> dependents = rangeDependents.get(cell.sheet());
            // порядок — за появою діапазону в графі, як було б при переборі всіх діапазонів аркуша
            for (RangeAddress range : ranges.containing(cell.address(), this)) {
                result.addAll(dependents.get(range));
            }
        }
        return result;
    }

    /**
     * Скільки діапазонів перевірено на належність клітинки відтоді, як лічильник скинуто. Це міра роботи пошуку залежних:
     * правка клітинки, яку читає одна формула, не повинна перевіряти діапазони, що її не охоплюють.
     */
    public long rangesExamined() {
        return rangesExamined;
    }

    public void resetRangesExamined() {
        rangesExamined = 0;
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
        Map<RangeAddress, Set<CellRef>> ranges = rangeDependents.computeIfAbsent(dependency.sheet(), s -> new LinkedHashMap<>());
        Set<CellRef> dependents = ranges.get(dependency.range());
        if (dependents == null) {
            dependents = new LinkedHashSet<>();
            ranges.put(dependency.range(), dependents);
            rangeIndexes.computeIfAbsent(dependency.sheet(), s -> new RangeIndex()).add(dependency.range());
        }
        return dependents;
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
            RangeIndex indexOfSheet = rangeIndexes.get(dependency.sheet());
            indexOfSheet.remove(dependency.range());
            if (ranges.isEmpty()) {
                rangeDependents.remove(dependency.sheet());
                rangeIndexes.remove(dependency.sheet());
            }
        }
    }

    /**
     * Індекс діапазонів одного аркуша: сегментне дерево над рядками (2^20 рядків сітки). Діапазон лежить у O(log n)
     * вузлах, що його покривають, а пошук діапазонів, які містять клітинку, проходить один шлях від кореня до листа,
     * тож перевіряються лише діапазони, що охоплюють її рядок, а не всі діапазони аркуша.
     */
    private static final class RangeIndex {

        private static final int LEAVES = 1 << 20;

        private final Map<Integer, Set<RangeAddress>> nodes = new HashMap<>();
        private final Map<RangeAddress, Long> order = new HashMap<>();
        private long next;

        void add(RangeAddress range) {
            order.put(range, next++);
            cover(1, 1, LEAVES, range.topLeft().row(), range.bottomRight().row(), range, true);
        }

        void remove(RangeAddress range) {
            order.remove(range);
            cover(1, 1, LEAVES, range.topLeft().row(), range.bottomRight().row(), range, false);
        }

        private void cover(int node, int from, int to, int first, int last, RangeAddress range, boolean add) {
            if (last < from || to < first) {
                return;
            }
            if (first <= from && to <= last) {
                if (add) {
                    nodes.computeIfAbsent(node, n -> new HashSet<>()).add(range);
                } else {
                    Set<RangeAddress> set = nodes.get(node);
                    set.remove(range);
                    if (set.isEmpty()) {
                        nodes.remove(node);
                    }
                }
                return;
            }
            int middle = (from + to) >>> 1;
            cover(2 * node, from, middle, first, last, range, add);
            cover(2 * node + 1, middle + 1, to, first, last, range, add);
        }

        /** Діапазони, що містять адресу, у порядку, в якому їх додано. */
        List<RangeAddress> containing(formulaengine.ref.CellAddress address, DependencyGraph owner) {
            List<RangeAddress> found = new ArrayList<>();
            int node = 1;
            int from = 1;
            int to = LEAVES;
            while (true) {
                Set<RangeAddress> here = nodes.get(node);
                if (here != null) {
                    for (RangeAddress range : here) {
                        owner.rangesExamined++;
                        if (range.contains(address)) {
                            found.add(range);
                        }
                    }
                }
                if (from == to) {
                    break;
                }
                int middle = (from + to) >>> 1;
                if (address.row() <= middle) {
                    node = 2 * node;
                    to = middle;
                } else {
                    node = 2 * node + 1;
                    from = middle + 1;
                }
            }
            found.sort(java.util.Comparator.comparingLong(order::get));
            return found;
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
