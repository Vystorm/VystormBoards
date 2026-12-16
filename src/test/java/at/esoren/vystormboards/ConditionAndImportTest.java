package at.esoren.vystormboards;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Wave 3 wishes (1.25): per-player conditions on elements, hologram import. */
class ConditionAndImportTest {
    static UnaryOperator<String> values(Map<String, String> map) {
        return text -> { String out = text; for (var e : map.entrySet()) out = out.replace(e.getKey(), e.getValue()); return out; };
    }

    @Test void numbersCompareAsNumbers() {
        var rich = values(Map.of("%vault_eco_balance%", "1,250.5", "{online}", "3"));
        assertTrue(Condition.holds("%vault_eco_balance% >= 1000", rich));
        assertFalse(Condition.holds("%vault_eco_balance% < 1000", rich));
        assertTrue(Condition.holds("{online} < 5", rich));
        assertTrue(Condition.holds("{online} == 3.0", rich));
        assertTrue(Condition.holds("{online} != 4", rich));
        assertFalse(Condition.holds("{online}>3", rich));
    }

    @Test void textComparesWithoutCaseAndContains() {
        var p = values(Map.of("{world}", "World_Nether", "%luckperms_primary_group_name%", "vip"));
        assertTrue(Condition.holds("{world} == world_nether", p));
        assertTrue(Condition.holds("{world} = 'world_nether'", p));
        assertFalse(Condition.holds("{world} != world_nether", p));
        assertTrue(Condition.holds("{world} contains nether", p));
        assertTrue(Condition.holds("%luckperms_primary_group_name% != default", p));
        assertFalse(Condition.holds("{world} > abc", p), "< and > need numbers");
    }

    @Test void singleValuesAndUnfilledPlaceholders() {
        var p = values(Map.of("%flag_on%", "true", "%flag_off%", "no"));
        assertTrue(Condition.holds("%flag_on%", p));
        assertFalse(Condition.holds("%flag_off%", p));
        assertTrue(Condition.holds("!%flag_off%", p));
        assertFalse(Condition.holds("%unknown_placeholder%", p), "an unfilled placeholder is false");
        assertFalse(Condition.holds("%unknown_placeholder% > 3", p));
        assertTrue(Condition.holds("", p));
        assertTrue(Condition.holds("x", text -> { throw new IllegalStateException("broken expansion"); }), "never throws");
    }

    @Test void gatedElementsCombinePermissionAndCondition() {
        var yaml = new YamlConfiguration();
        yaml.set("facing", "NORTH");
        yaml.set("elements", List.of(Map.of("type", "text", "text", "Rich!", "if", "%bal% >= 100"),
                Map.of("type", "text", "text", "VIP rich", "permission", "vip", "if", "%bal% >= 100"),
                Map.of("type", "text", "text", "plain")));
        Board board = Board.read("b", yaml);
        assertTrue(board.perPlayer());
        var rich = values(Map.of("%bal%", "150")); var poor = values(Map.of("%bal%", "50"));
        var first = (Board.Gated) board.elements.get(0);
        var second = (Board.Gated) board.elements.get(1);
        assertTrue(Board.shown(first, perm -> false, rich));
        assertFalse(Board.shown(first, perm -> false, poor));
        assertFalse(Board.shown(second, perm -> false, rich));
        assertTrue(Board.shown(second, perm -> perm.equals("vip"), rich));
        assertInstanceOf(Board.Text.class, board.elements.get(2));
        assertTrue(Board.shown(new Board.Gated("", new Board.Rect(0, 0, 1, 1, 0, 100)), perm -> false, rich), "old two-part gate: blank parts pass");
    }

    @Test void legacyCodesBecomeMiniMessage() {
        assertEquals("<green>Welcome <bold>home", HologramImport.miniMessage("&aWelcome &lhome"));
        assertEquals("<#ff8800>Shop<reset><white> open", HologramImport.miniMessage("&#FF8800Shop&f open").replace("<#FF8800>", "<#ff8800>"));
        assertEquals("<rainbow>Already MiniMessage", HologramImport.miniMessage("<rainbow>Already MiniMessage"));
        assertEquals("50 & more", HologramImport.miniMessage("50 & more"));
    }

    @Test void readsDecentHologramsPagesAndSkipsItemLines(@TempDir Path plugins) throws Exception {
        Path folder = Files.createDirectories(plugins.resolve("DecentHolograms/holograms"));
        Files.writeString(folder.resolve("spawn.yml"), """
                location: world:0.5:80:0.5
                enabled: true
                pages:
                - lines:
                  - content: '&6Welcome'
                    height: 0.3
                  - content: '#ICON: DIAMOND'
                  - content: '&7Have fun'
                - lines:
                  - content: 'Rules'
                """);
        var result = HologramImport.read(plugins.toFile(), HologramImport.Source.DECENT, "spawn");
        assertNotNull(result);
        assertEquals(List.of(List.of("<gold>Welcome", "<gray>Have fun"), List.of("Rules")), result.pages());
        assertEquals(1, result.skipped());
        assertNull(HologramImport.read(plugins.toFile(), HologramImport.Source.DECENT, "missing"));
        assertNull(HologramImport.read(plugins.toFile(), HologramImport.Source.DECENT, "../secret"), "no paths outside the folder");
    }

    @Test void readsFancyHologramsTextHologram(@TempDir Path plugins) throws Exception {
        Path folder = Files.createDirectories(plugins.resolve("FancyHolograms"));
        Files.writeString(folder.resolve("holograms.yml"), """
                holograms:
                  Info:
                    type: TEXT
                    location: {world: world, x: 0, y: 70, z: 0}
                    text:
                    - <rainbow>Server info
                    - '&cRed line'
                  Item:
                    type: ITEM
                """);
        var result = HologramImport.read(plugins.toFile(), HologramImport.Source.FANCY, "info");
        assertEquals(List.of(List.of("<rainbow>Server info", "<red>Red line")), result.pages());
        assertEquals(0, HologramImport.read(plugins.toFile(), HologramImport.Source.FANCY, "Item").pages().get(0).size());
        assertEquals(HologramImport.Source.FANCY, HologramImport.Source.parse("FancyHolograms"));
        assertEquals(HologramImport.Source.DECENT, HologramImport.Source.parse("dh"));
        assertNull(HologramImport.Source.parse("holographicdisplays"));
    }

    @Test void importedLinesAreStackedCentredAndReadAsABoard() {
        var elements = HologramImport.elements(List.of("<gold>A", "", "<gray>C"), 256, 128);
        assertEquals(2, elements.size(), "blank lines leave a gap");
        var yaml = new YamlConfiguration();
        yaml.set("facing", "NORTH");
        yaml.set("elements", elements);
        Board board = Board.read("x", yaml);
        var first = (Board.Text) board.elements.get(0);
        assertEquals(Board.Align.CENTER, first.align());
        assertTrue(((Board.Text) board.elements.get(1)).y() > first.y());
    }
}
