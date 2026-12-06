package at.esoren.vystormboards;

import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Chunk;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.map.MapView;
import org.bukkit.plugin.Plugin;

/** Reads the public base layer of installed walls without changing their definitions or map IDs. */
final class LiteSavedBoards {
    private final Plugin plugin;
    private final NamespacedKey boardKey = new NamespacedKey("vystormboards", "board");
    private record WallChunk(String world, int x, int z) {}
    private final Map<WallChunk, List<Board>> walls = new HashMap<>();
    private final Map<Integer, BoardRuntime.Tile> tiles = new HashMap<>();

    LiteSavedBoards(Plugin plugin) { this.plugin = plugin; }

    void load() {
        File file = new File(plugin.getDataFolder(), "boards.yml");
        if (!file.isFile() || !plugin.getConfig().getBoolean("boards.enabled", true)) return;
        var section = YamlConfiguration.loadConfiguration(file).getConfigurationSection("boards");
        if (section == null) return;
        var colors = new MapColors();
        var server = plugin.getServer();
        for (String name : section.getKeys(false)) {
            var definition = section.getConfigurationSection(name);
            if (definition == null) continue;
            Board board;
            try { board = Board.read(name, definition); }
            catch (IllegalArgumentException invalid) { plugin.getLogger().warning("Invalid board " + name + ": " + invalid.getMessage()); continue; }
            if (board.maps.size() != board.width * board.height) continue;
            var runtime = new BoardRuntime(board, (b, p) -> server.getOnlinePlayers().size() + "/" + server.getMaxPlayers(),
                    (b, p) -> {
                        var image = picture(b, server.getOnlinePlayers().size(), server.getMaxPlayers());
                        return colors.convert(((java.awt.image.DataBufferInt) image.getRaster().getDataBuffer()).getData());
                    }, 100, false);
            WallChunk previous = null;
            for (int x = 0; x < board.width; x++) {
                int[] pos = Geometry.tile(board.x, board.y, board.z, board.facingX, board.facingZ, x, 0);
                var key = new WallChunk(board.world, pos[0] >> 4, pos[2] >> 4);
                if (!key.equals(previous)) walls.computeIfAbsent(key, ignored -> new ArrayList<>()).add(board);
                previous = key;
            }
            for (int i = 0; i < board.maps.size(); i++) {
                int id = board.maps.get(i);
                tiles.put(id, runtime.tile(i));
                attach(server.getMap(id));
            }
            BoardFrames.restore(board, null, boardKey, plugin.getLogger(), plugin.getConfig().getBoolean("frame-protection.enabled", true));
        }
    }

    void attach(MapView view) {
        if (view == null) return;
        var tile = tiles.get(view.getId());
        if (tile == null || view.getRenderers().contains(tile)) return;
        for (var renderer : List.copyOf(view.getRenderers())) view.removeRenderer(renderer);
        view.addRenderer(tile);
    }

    void restore(Chunk chunk) {
        var here = walls.get(new WallChunk(chunk.getWorld().getName(), chunk.getX(), chunk.getZ()));
        if (here == null) return;
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (!chunk.isLoaded()) return;
            for (Board board : here) BoardFrames.restore(board, chunk, boardKey, plugin.getLogger(), plugin.getConfig().getBoolean("frame-protection.enabled", true));
        });
    }

    void close() {
        tiles.forEach((id, tile) -> {
            MapView view = plugin.getServer().getMap(id);
            if (view != null) view.removeRenderer(tile);
        });
    }

    static BufferedImage picture(Board board, int online, int max) {
        var image = new BufferedImage(board.pixelWidth(), board.pixelHeight(), BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            g.setColor(new Color(board.background));
            g.fillRect(0, 0, image.getWidth(), image.getHeight());
            for (Board.Element element : board.elements) {
                if (element instanceof Board.Rect r) {
                    g.setColor(new Color((r.alpha() * 255 / 100 << 24) | (r.rgb() & 0xffffff), true));
                    g.fillRect(r.x(), r.y(), r.w(), r.h());
                } else if (element instanceof Board.Text t) {
                    g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, t.size()));
                    g.setColor(new Color(t.rgb()));
                    var metrics = g.getFontMetrics();
                    int y = t.y() + metrics.getAscent();
                    String text = t.text().replace("<br>", "\n").replace("\\n", "\n").replaceAll("<[^>]+>", "")
                            .replace("{online}", Integer.toString(online)).replace("{max}", Integer.toString(max))
                            .replace("{board}", board.name).replace("{world}", board.world);
                    for (String line : text.split("\n")) {
                        int space = (t.width() > 0 ? t.width() : image.getWidth() - t.x()) - metrics.stringWidth(line);
                        int offset = switch (t.align()) { case CENTER -> space / 2; case RIGHT -> space; default -> 0; };
                        g.drawString(line, t.x() + offset, y);
                        y += metrics.getHeight();
                    }
                }
            }
        } finally {
            g.dispose();
        }
        return image;
    }
}
