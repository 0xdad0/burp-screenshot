package shot.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The list of manual highlights with undo/redo (snapshots of an immutable list). Not persisted. */
public final class ManualModel {
    private List<Manual> cur = new ArrayList<>();
    private final Deque<List<Manual>> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private int nextId = 1;

    public List<Manual> list() { return List.copyOf(cur); }

    private void push() {
        undo.push(List.copyOf(cur));
        redo.clear();
    }

    /** Appends pieces (ids are assigned here). */
    public void add(List<Manual> ms) {
        if (ms.isEmpty()) return;
        push();
        List<Manual> n = new ArrayList<>(cur);
        for (Manual m : ms) n.add(m.withId(nextId++));
        cur = n;
    }

    public void remove(Collection<Integer> ids) {
        if (ids.isEmpty()) return;
        push();
        List<Manual> n = new ArrayList<>(cur);
        n.removeIf(m -> ids.contains(m.id()));
        cur = n;
    }

    public void clear() {
        if (cur.isEmpty()) return;
        push();
        cur = new ArrayList<>();
    }

    public void setStyle(Collection<Integer> ids, int rgb, int width) {
        if (ids.isEmpty()) return;
        push();
        List<Manual> n = new ArrayList<>();
        for (Manual m : cur) n.add(ids.contains(m.id()) ? m.withStyle(rgb, width) : m);
        cur = n;
    }

    public boolean canUndo() { return !undo.isEmpty(); }

    public boolean canRedo() { return !redo.isEmpty(); }

    public boolean undo() {
        if (undo.isEmpty()) return false;
        redo.push(List.copyOf(cur));
        cur = new ArrayList<>(undo.pop());
        return true;
    }

    public boolean redo() {
        if (redo.isEmpty()) return false;
        undo.push(List.copyOf(cur));
        cur = new ArrayList<>(redo.pop());
        return true;
    }

    /** Replaces coordinates by the re-anchored ones (matched by id) without touching the undo history. */
    public void updateResolved(List<Manual> resolved) {
        Map<Integer, Manual> byId = resolved.stream().collect(Collectors.toMap(Manual::id, Function.identity(), (a, b) -> a));
        List<Manual> n = new ArrayList<>();
        for (Manual m : cur) n.add(byId.getOrDefault(m.id(), m));
        cur = n;
    }
}
