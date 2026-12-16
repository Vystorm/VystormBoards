package at.esoren.vystormboards;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * {@code /boards import BOARD decentholograms|fancyholograms HOLOGRAM} (1.25): the text lines of a hologram of
 * DecentHolograms ({@code plugins/DecentHolograms/holograms/NAME.yml}, pages of {@code lines: - content: ...}) or
 * FancyHolograms ({@code plugins/FancyHolograms/holograms.yml}, {@code holograms.NAME.text}) become centred text
 * elements of an existing board; several hologram pages become board pages. Only text comes over: item, head and
 * entity lines ({@code #ICON:}, {@code #HEAD:} ...) are skipped and counted. Legacy colour codes ({@code &a}, {@code &#RRGGBB})
 * are turned into MiniMessage. The hologram plugins' files are only read.
 */
final class HologramImport {
    enum Source {
        DECENT("decentholograms", "DecentHolograms"), FANCY("fancyholograms", "FancyHolograms");
        final String id, folder;
        Source(String id, String folder) { this.id = id; this.folder = folder; }

        static Source parse(String raw) {
            String v = raw == null ? "" : raw.toLowerCase(Locale.ROOT);
            if (v.startsWith("decent") || v.equals("dh")) return DECENT;
            if (v.startsWith("fancy") || v.equals("fh")) return FANCY;
            return null;
        }
    }

    /** Text lines per page (at least one page when found) and how many non-text lines were skipped. */
    record Result(List<List<String>> pages, int skipped) {}

    private HologramImport() {}

    /** Reads the hologram; null when the file or the hologram does not exist. */
    static Result read(File pluginsFolder, Source source, String hologram) {
        if (hologram == null || hologram.isBlank() || hologram.contains("/") || hologram.contains("\\") || hologram.contains("..")) return null;
        return switch (source) {
            case DECENT -> {
                File file = new File(new File(new File(pluginsFolder, source.folder), "holograms"), hologram + ".yml");
                yield file.isFile() ? decent(YamlConfiguration.loadConfiguration(file)) : null;
            }
            case FANCY -> {
                File file = new File(new File(pluginsFolder, source.folder), "holograms.yml");
                yield file.isFile() ? fancy(YamlConfiguration.loadConfiguration(file), hologram) : null;
            }
        };
    }

    static Result decent(ConfigurationSection yaml) {
        List<List<String>> pages = new ArrayList<>();
        int skipped = 0;
        for (Map<?, ?> page : yaml.getMapList("pages")) {
            List<String> lines = new ArrayList<>();
            Object raw = page.get("lines");
            if (raw instanceof List<?> list) for (Object line : list) {
                String content = line instanceof Map<?, ?> map ? String.valueOf(map.get("content") == null ? "" : map.get("content")) : String.valueOf(line);
                if (content.startsWith("#")) { skipped++; continue; }
                lines.add(miniMessage(content));
            }
            pages.add(lines);
        }
        if (pages.isEmpty()) return null;
        return new Result(pages, skipped);
    }

    static Result fancy(ConfigurationSection yaml, String hologram) {
        ConfigurationSection all = yaml.getConfigurationSection("holograms");
        if (all == null) return null;
        ConfigurationSection h = all.getConfigurationSection(hologram);
        if (h == null) for (String key : all.getKeys(false)) if (key.equalsIgnoreCase(hologram)) h = all.getConfigurationSection(key);
        if (h == null) return null;
        String type = h.getString("type", "TEXT");
        if (!type.equalsIgnoreCase("TEXT")) return new Result(List.of(List.of()), 1);
        List<String> lines = new ArrayList<>();
        for (String line : h.getStringList("text")) lines.add(miniMessage(line));
        return new Result(List.of(lines), 0);
    }

    /** Text elements for one page, stacked and centred on a board of {@code width} x {@code height} pixels. */
    static List<Map<String, Object>> elements(List<String> lines, int width, int height) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (lines.isEmpty()) return out;
        int margin = 8;
        int size = Math.clamp((height - 2 * margin) / Math.max(1, lines.size()) * 5 / 6, 8, 48);
        int step = (int) Math.round(size * 1.2);
        int top = Math.max(margin, (height - step * lines.size()) / 2);
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).isBlank()) continue;
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("type", "text");
            e.put("x", margin);
            e.put("y", top + i * step);
            e.put("width", width - 2 * margin);
            e.put("size", size);
            e.put("align", "center");
            e.put("text", lines.get(i));
            out.add(e);
        }
        return out;
    }

    private static final String[] COLOURS = {"black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray",
            "dark_gray", "blue", "green", "aqua", "red", "light_purple", "yellow", "white"};

    /** Legacy {@code &}/{@code §} codes and {@code &#RRGGBB} to MiniMessage tags; other text stays as it is. */
    static String miniMessage(String legacy) {
        if (legacy == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < legacy.length(); i++) {
            char c = legacy.charAt(i);
            if ((c == '&' || c == '§') && i + 1 < legacy.length()) {
                char code = Character.toLowerCase(legacy.charAt(i + 1));
                if (code == '#' && i + 7 < legacy.length() && legacy.substring(i + 2, i + 8).matches("[0-9a-fA-F]{6}")) {
                    out.append("<reset><#").append(legacy, i + 2, i + 8).append('>');
                    i += 7;
                    continue;
                }
                int colour = "0123456789abcdef".indexOf(code);
                String tag = colour >= 0 ? "<reset><" + COLOURS[colour] + ">" : switch (code) {
                    case 'l' -> "<bold>";
                    case 'o' -> "<italic>";
                    case 'n' -> "<underlined>";
                    case 'm' -> "<strikethrough>";
                    case 'k' -> "<obfuscated>";
                    case 'r' -> "<reset>";
                    default -> null;
                };
                if (tag != null) { out.append(tag); i++; continue; }
            }
            out.append(c);
        }
        String result = out.toString();
        while (result.startsWith("<reset>")) result = result.substring("<reset>".length());
        return result;
    }
}
