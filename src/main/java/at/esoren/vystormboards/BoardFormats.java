package at.esoren.vystormboards;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pure texts and numbers of Boards: durations, vote bars, the deadline example and the starter layout of a ranking board. No server calls, so tests run without one. */
final class BoardFormats {
    private BoardFormats() {}

    static String duration(long seconds) {
        if (seconds >= 3600) return "%dh %02dm".formatted(seconds / 3600, seconds / 60 % 60);
        if (seconds >= 60) return "%dm %02ds".formatted(seconds / 60, seconds % 60);
        return seconds + "s";
    }

    /** Ten-step text bar for chat results. */
    static String bar(int percent) {
        int filled = Math.clamp(Math.round(percent / 10f), 0, 10);
        return "|".repeat(filled) + ".".repeat(10 - filled);
    }

    static String deadlineExample() {
        return LocalDate.now().plusDays(1) + "T18:00";
    }

    /** A heading bar with the ranking's name and as many places as fit below it (3 to 10). */
    static List<Map<String, Object>> rankingElements(int width, int height, String heading, String source) {
        int bar = Math.max(18, height / 6), room = height - bar - 8;
        int rows = Math.max(3, Math.min(10, room / 19));
        int size = Math.max(8, Math.min(Math.min(room * 100 / (rows * 135), width / 14), 28));
        List<Map<String, Object>> elements = new ArrayList<>();
        elements.add(new LinkedHashMap<>(Map.of("type", "rect", "x", 0, "y", 0, "width", width, "height", bar, "color", "#e3b04b")));
        elements.add(new LinkedHashMap<>(Map.of("type", "text", "x", 0, "y", bar / 6, "size", Math.max(9, Math.min(bar * 6 / 10, width / 12)),
                "align", "center", "color", "#252a33", "shadow", false, "text", "<b>" + heading.replace("<", "\\<"))));
        elements.add(new LinkedHashMap<>(Map.of("type", "top", "source", source, "x", 6, "y", bar + 4, "width", width - 12, "rows", rows, "size", size)));
        return elements;
    }
}
