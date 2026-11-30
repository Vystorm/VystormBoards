package at.esoren.vystormboards;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core.lang.Lang;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

class BoardFlagsTest {
    @Test
    void registersPlayerFlagsAndUsesTheirDecisions() {
        var core = TestCore.api();
        var registry = core.area().flags();
        Plugin plugin = mock(Plugin.class);
        Lang lang = mock(Lang.class);
        when(lang.ref(anyString())).thenAnswer(call -> call.getArgument(0));
        BoardFlags flags = BoardFlags.load(true, core, plugin, lang);
        Player player = mock(Player.class);
        Location at = new Location(null, 3, 5, 7);
        for (BoardFlags.Key key : BoardFlags.Key.values()) {
            String label = "area-flag." + key.id;
            verify(registry).register(eq(plugin), eq(key.id),
                    argThat(kind -> kind.name().equals("PLAYER")), eq(label), eq(label + "-desc"));
        }
        assertFalse(flags.allowed(BoardFlags.Key.CLICK, player, at, true));
        assertFalse(flags.allowed(BoardFlags.Key.FRAME, player, at, false));
    }

    @Test
    void missingCapabilityRequiresNoCoreServicesAndAllowsEveryAction() {
        BoardFlags flags = BoardFlags.load(false, null, null, null);
        for (BoardFlags.Key key : BoardFlags.Key.values()) {
            assertTrue(flags.allowed(key, null, null, true));
            assertTrue(flags.allowed(key, null, null, false));
        }
    }

    @Test
    void everyLanguageHasExactlyTheRegisteredLabelsAndDescriptions() throws Exception {
        Set<String> keys = new HashSet<>();
        for (BoardFlags.Key key : BoardFlags.Key.values()) {
            keys.add(key.id);
            keys.add(key.id + "-desc");
        }
        try (var languages = Files.newDirectoryStream(Path.of("src/main/resources/lang"), "*.yml")) {
            for (Path file : languages) {
                var section = YamlConfiguration.loadConfiguration(file.toFile()).getConfigurationSection("area-flag");
                assertNotNull(section, file.toString());
                assertEquals(keys, section.getKeys(false), file.toString());
                for (String key : keys) assertFalse(section.getString(key, "").isBlank(), file + " " + key);
            }
        }
    }
}
