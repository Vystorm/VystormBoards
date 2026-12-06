package at.esoren.vystormboards;

import Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.IntUnaryOperator;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

/** Edits a detached YAML document and detects concurrent changes to the same board. */
final class BoardDraft {
    enum Save { SAVED, CONFLICT, FAILED }
    final String name;
    private final String original, initialDraft;
    private final YamlConfiguration document;
    private final ConfigurationSection section;
    private final List<Map<String, Object>> fixed = new ArrayList<>();
    private final List<List<Map<String, Object>>> pages = new ArrayList<>();
    BoardDraft(String name, String original) throws Exception {
        document = new YamlConfiguration(); document.loadFromString(original);
        ConfigurationSection boards = document.getConfigurationSection("boards");
        this.name = boards == null ? name : boards.getKeys(false).stream().filter(name::equalsIgnoreCase).findFirst().orElse(name);
        section = document.getConfigurationSection("boards." + this.name);
        if (section == null) throw new IllegalArgumentException("Unknown board");
        this.original = BoardsPlugin.boardSnapshot(section);
        section.getMapList("elements").forEach(e -> fixed.add(copy(e)));
        Object raw = section.get("pages");
        if (raw != null && !(raw instanceof List<?>)) throw new IllegalArgumentException("Invalid pages");
        for (Object page : section.getList("pages", List.of())) {
            if (!(page instanceof List<?> list)) throw new IllegalArgumentException("Invalid page");
            List<Map<String, Object>> elements = new ArrayList<>();
            for (Object element : list) {
                if (!(element instanceof Map<?, ?> map)) throw new IllegalArgumentException("Invalid element");
                elements.add(copy(map));
            }
            pages.add(elements);
        }

        if (pages.isEmpty()) pages.add(new ArrayList<>());
        initialDraft = yaml();
    }

    boolean changed() { return !initialDraft.equals(yaml()); }

    boolean area(int page, String preset, String target, int x, int y, int width, int height) {
        Board board = board();
        if (page < 0 || page >= count() || x < 0 || y < 0 || width < 1 || height < 1
                || x > board.pixelWidth() - width || y > board.pixelHeight() - height) return false;
        boolean valid = switch (preset) {
            case "vote" -> Polls.target(target) != null;
            case "guestbook" -> Guestbooks.ID.matcher(target).matches();
            case "navigate" -> List.of("next", "previous", "auto").contains(target)
                    || target.matches("[1-9][0-9]?") && Integer.parseInt(target) <= count();
            default -> false;
        };
        if (!valid) return false;
        List<Map<?, ?>> clicks = new ArrayList<>(section.getMapList("clicks"));
        clicks.add(Map.of("page", page + 1, preset, target, "x", x, "y", y, "width", width, "height", height));
        section.set("clicks", clicks);
        return true;
    }
    private static Map<String, Object> copy(Map<?, ?> map) {
        Map<String, Object> out = new LinkedHashMap<>(); map.forEach((k, v) -> out.put(k.toString(), v)); return out;
    }
    int count() { return pages.size(); }
    int interval() { return Math.clamp(section.getInt("page-seconds", 10), 1, 3600); }
    void interval(int value) { if (value < 1 || value > 3600) throw new IllegalArgumentException(); section.set("page-seconds", value); }
    List<Map<String, Object>> elements(int page) { return items(page).stream().map(e -> Collections.unmodifiableMap(new LinkedHashMap<>(e))).toList(); }
    boolean addPage(int clone) {
        if (pages.size() >= 32 || clone >= pages.size()) return false;
        pages.add(clone < 0 ? new ArrayList<>() : new ArrayList<>(pages.get(clone).stream().map(BoardDraft::copy).toList()));
        if (clone >= 0) {
            var clicks = new ArrayList<>(section.getMapList("clicks"));
            for (var raw : section.getMapList("clicks")) {
                if (number(raw.get("page"), 0) != clone + 1) continue;
                var duplicate = copy(raw);
                duplicate.put("page", count());
                if (duplicate.containsKey("id")) duplicate.put("id", UUID.randomUUID().toString());
                if (number(raw.get("navigate"), 0) == clone + 1) duplicate.put("navigate", Integer.toString(count()));
                clicks.add(duplicate);
            }
            section.set("clicks", clicks);
        }
        return true;
    }
    private List<Map<String, Object>> items(int page) { return page == -2 ? fixed : pages.get(page); }

    boolean text(int page, int element, String text) {
        if ((page < 0 && page != -2) || page >= count() || text == null || text.codePointCount(0, text.length()) > 240 || text.codePoints().anyMatch(Character::isISOControl)) return false;
        List<Map<String, Object>> items = items(page);
        if (element < 0) {
            if (items.size() >= 45) return false;
            int height = Math.clamp(section.getInt("height", 1), 1, 16) * Geometry.TILE;
            for (int y = 8; y + 22 <= height; y += 22) {
                int row = y;
                if (java.util.stream.Stream.concat(fixed.stream(), items.stream()).anyMatch(e ->
                        "text".equalsIgnoreCase(Objects.toString(e.getOrDefault("type", "text")))
                        && number(e.get("y"), 0) < row + 22 && number(e.get("y"), 0) + number(e.get("size"), 18) > row)) continue;
                items.add(new LinkedHashMap<>(Map.of("type", "text", "text", text, "x", 8, "y", y, "size", 18, "color", "white")));
                return true;
            }
            return false;
        }
        if (element >= items.size() || !"text".equalsIgnoreCase(Objects.toString(items.get(element).getOrDefault("type", "text")))) return false;
        items.get(element).put("text", text); return true;
    }
    boolean moveText(int page, int element, int x, int y) {
        if ((page != -2 && page < 0) || page >= count() || element < 0 || element >= items(page).size()) return false;
        var item = items(page).get(element);
        if (!"text".equalsIgnoreCase(Objects.toString(item.getOrDefault("type", "text")))) return false;
        Board layout = board();
        if (x < 0 || y < 0 || x >= layout.pixelWidth() || y + (long)number(item.get("size"), 16) > layout.pixelHeight()) return false;
        item.put("x", x); item.put("y", y);
        return true;
    }

    boolean removeElement(int page, int element) {
        if ((page < 0 && page != -2) || page >= count() || element < 0 || element >= items(page).size()) return false;
        items(page).remove(element); return true;
    }
    boolean removePage(int index) {
        if (count() <= 1 || index < 0 || index >= count()) return false;
        remap(old -> old == index + 1 ? -1 : old > index + 1 ? old - 1 : old);
        pages.remove(index); return true;
    }
    boolean movePage(int index, int to) {
        if (index < 0 || to < 0 || index >= count() || to >= count()) return false;
        remap(old -> old == index + 1 ? to + 1 : old == to + 1 ? index + 1 : old);
        Collections.swap(pages, index, to); return true;
    }
    /** Keep click bindings attached to their page, including explicit numeric navigation targets. */
    private void remap(IntUnaryOperator mapping) {
        List<Map<String, Object>> clicks = new ArrayList<>();
        for (Map<?, ?> raw : section.getMapList("clicks")) {
            Map<String, Object> click = copy(raw); int page = number(click.get("page"), 0);
            int next = page > 0 ? mapping.applyAsInt(page) : page;
            if (next < 0) continue;
            if (page > 0) click.put("page", next);
            String nav = Objects.toString(click.get("navigate"), "").trim();
            if (nav.matches("[1-9][0-9]*")) {
                int target = number(nav, 0); if (target <= 0) throw new IllegalArgumentException("Invalid navigation target");
                target = mapping.applyAsInt(target); if (target < 0) continue; click.put("navigate", Integer.toString(target));
            }
            clicks.add(click);
        }
        section.set("clicks", clicks);
    }
    private static int number(Object value, int fallback) { try { return Integer.parseInt(Objects.toString(value, "").trim()); } catch (NumberFormatException ignored) { return fallback; } }
    Board board() { section.set("pages", pages); if (!fixed.isEmpty() || section.contains("elements")) section.set("elements", fixed); return Board.read(name, section); }
    String yaml() { board(); return document.saveToString(); }
    Save save(AtomicFilesInterface files, Path file) {
        try {
            YamlConfiguration latest = BoardsPlugin.readStrict(file.toFile());
            String path = "boards." + name;
            if (!Files.isRegularFile(file)) return Save.FAILED;
            if (!original.equals(BoardsPlugin.boardSnapshot(latest.getConfigurationSection(path)))) return Save.CONFLICT;
            board();
            latest.set(path, section);
            files.write(file, latest.saveToString().getBytes(StandardCharsets.UTF_8)); return Save.SAVED;
        } catch (IOException | org.bukkit.configuration.InvalidConfigurationException failure) { return Save.FAILED; }
    }
}
