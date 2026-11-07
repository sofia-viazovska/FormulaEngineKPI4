package formulaengine.journal;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;

/** Стеки виконаних і скасованих операцій. Нова операція очищає стек повторення. */
public final class Journal {

    private final Deque<Operation> done = new ArrayDeque<>();
    private final Deque<Operation> undone = new ArrayDeque<>();

    /** Записує щойно виконану операцію; повторити після цього вже нічого. */
    public void record(Operation operation) {
        done.push(Objects.requireNonNull(operation, "operation"));
        undone.clear();
    }

    public boolean canUndo() {
        return !done.isEmpty();
    }

    public boolean canRedo() {
        return !undone.isEmpty();
    }

    /** @throws NoSuchElementException нічого скасовувати */
    public Operation peekUndo() {
        return done.getFirst();
    }

    /** @throws NoSuchElementException нічого повторювати */
    public Operation peekRedo() {
        return undone.getFirst();
    }

    /** Операцію з вершини стека виконаних скасовано: переносить її до стека повторення. */
    public void markUndone() {
        undone.push(done.pop());
    }

    /** Операцію з вершини стека скасованих повторено: переносить її назад. */
    public void markRedone() {
        done.push(undone.pop());
    }

    /** Мітки виконаних операцій, від найновішої. */
    public List<String> undoLabels() {
        return done.stream().map(Operation::label).toList();
    }

    /** Мітки скасованих операцій, від тієї, що буде повторена першою. */
    public List<String> redoLabels() {
        return undone.stream().map(Operation::label).toList();
    }
}
