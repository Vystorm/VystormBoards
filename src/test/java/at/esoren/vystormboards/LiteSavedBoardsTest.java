package at.esoren.vystormboards;

import java.nio.file.Path;
import java.nio.file.Files;
import org.junit.jupiter.api.io.TempDir;
import org.bukkit.plugin.Plugin;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.map.MapView;
import org.bukkit.map.MapRenderer;
import org.mockito.ArgumentCaptor;
import java.util.Arrays;
import static org.mockito.Mockito.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LiteSavedBoardsTest {
    @Test void reattachesASavedMapAndKeepsItsDefinition(@TempDir Path dir) throws Exception {
        var file = dir.resolve("boards.yml");
        String definition = "boards:\n  spawn:\n    maps: [42]\n";
        Files.writeString(file, definition);
        var plugin = mock(Plugin.class);
        var server = mock(Server.class);
        var view = mock(MapView.class);
        when(plugin.getDataFolder()).thenReturn(dir.toFile());
        when(plugin.getConfig()).thenReturn(new YamlConfiguration());
        when(plugin.getServer()).thenReturn(server);
        when(server.getMap(42)).thenReturn(view);
        when(view.getId()).thenReturn(42);
        try (var bukkit = mockStatic(Bukkit.class)) {
            LiteSavedBoards saved = new LiteSavedBoards(plugin);
            saved.load();
            var renderer = ArgumentCaptor.forClass(MapRenderer.class);
            verify(view).addRenderer(renderer.capture());
            saved.close();
            verify(view).removeRenderer(renderer.getValue());
        }
        assertEquals(definition, Files.readString(file));
    }

    @Test void drawsPublicTextAndRectanglesAcrossFrameBoundaries() throws Exception {
        var yaml = new YamlConfiguration();
        yaml.loadFromString("""
            width: 2
            background: '#000000'
            elements:
              - {type: rect, x: 124, y: 1, width: 9, height: 3, color: '#ff0000'}
              - {type: text, x: 0, y: 16, text: '{online}'}
              - {type: rect, width: 256, height: 128, permission: private, color: '#ffffff'}
            """);
        Board board = Board.read("spawn", yaml);
        var empty = LiteSavedBoards.picture(board, 0, 20);
        var busy = LiteSavedBoards.picture(board, 12, 20);
        assertEquals(256, empty.getWidth());
        assertEquals(0xffff0000, empty.getRGB(128, 2));
        assertEquals(0xff000000, empty.getRGB(200, 80));
        assertFalse(Arrays.equals(empty.getRGB(0, 16, 64, 40, null, 0, 64),
                busy.getRGB(0, 16, 64, 40, null, 0, 64)));
    }
}
