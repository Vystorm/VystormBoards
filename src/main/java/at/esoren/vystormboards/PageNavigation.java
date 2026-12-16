package at.esoren.vystormboards;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Server-lifetime page selections; automatic rotation continues independently for other viewers. */
final class PageNavigation {
    private final Map<UUID, Map<String, Integer>> selections = java.util.Collections.synchronizedMap(new HashMap<>());

    /** page-navigation.enabled: while off nobody has a personal page and every viewer follows the rotation. */
    private boolean off;

    boolean enabled() { return !off; }
    void enabled(boolean on) { off = !on; if (off) selections.clear(); }

    int page(Board board, UUID viewer, long now) {
        if (off) return board.page(now);
        Map<String, Integer> selected = selections.get(viewer);
        Integer pinned = selected == null ? null : selected.get(board.name);
        if (pinned != null && pinned < board.pages.size()) return pinned;
        if (pinned != null) selected.remove(board.name);
        return board.page(now);
    }

    boolean navigate(Board board, UUID viewer, String action, long now) {
        return navigateFrom(board, viewer, action, page(board, viewer, now));
    }

    boolean navigateFrom(Board board, UUID viewer, String action, int current) {
        if (off || viewer == null || board.pages.isEmpty()) return false;
        if (action.equals("auto")) {
            Map<String, Integer> selected = selections.get(viewer);
            if (selected != null) {
                selected.remove(board.name);
                if (selected.isEmpty()) selections.remove(viewer);
            }
            return true;
        }
        int target;
        switch (action) {
            case "next" -> target = (current + 1) % board.pages.size();
            case "previous" -> target = Math.floorMod(current - 1, board.pages.size());
            default -> {
                try { target = Integer.parseInt(action) - 1; }
                catch (NumberFormatException invalid) { return false; }
                if (target < 0 || target >= board.pages.size()) return false;
            }
        }
        selections.computeIfAbsent(viewer, id -> new HashMap<>()).put(board.name, target);
        return true;
    }

    void forget(UUID viewer) { selections.remove(viewer); }
    void reconcile(Map<String, Board> previous, Map<String, Board> layouts) {
        selections.values().forEach(pages -> pages.entrySet().removeIf(entry -> {
            Board board = layouts.get(entry.getKey().toLowerCase(java.util.Locale.ROOT));
            if (board == null) return true;
            Board old = previous == null ? null : previous.get(entry.getKey().toLowerCase(java.util.Locale.ROOT));
            int index = entry.getValue();
            if (old != null && index < old.pages.size() && (index >= board.pages.size() || !old.pages.get(index).equals(board.pages.get(index)))) {
                int moved = board.pages.indexOf(old.pages.get(index));
                if (moved >= 0) entry.setValue(moved);
            }
            return entry.getValue() >= board.pages.size();
        }));
        selections.values().removeIf(Map::isEmpty);
    }
    void clear() { selections.clear(); }
}
