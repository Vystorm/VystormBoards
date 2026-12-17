package at.esoren.vystormboards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderTesting;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.RankingInfo;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.RankingSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Stream;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

/** {@code top} elements with {@code source: "namespace:key"}: rankings other plugins declare in Core's placeholders (0.67.0). */
class PlaceholderRankingsTest {
    private static final String MINED = "veins:mined";
    private static final List<String> NAMES = List.of("Ada", "Bob", "Cleo", "Dan", "Eve");
    private static final List<UUID> IDS = new ArrayList<>();
    static { for (int i = 0; i < 5; i++) IDS.add(UUID.nameUUIDFromBytes(("p" + i).getBytes())); }

    /** A detached Core placeholder registry with "veins:mined" (descending numbers) declared by a fake Veins plugin. */
    private static PlaceholderTesting withMined(double... values) {
        PlaceholderTesting placeholders = PlaceholderTesting.detached();
        Plugin veins = PlaceholderTesting.plugin("VystormVeins");
        placeholders.placeholders().register(veins, "veins").ranking("mined", RankingInfo.of("Ore mined", "Ore blocks mined from veins"), n -> {
            List<RankingSource.Row> rows = new ArrayList<>();
            for (int i = 0; i < values.length; i++) rows.add(new RankingSource.Row(IDS.get(i), NAMES.get(i), values[i]));
            return rows;
        });
        return placeholders;
    }

    // ------------------------------------------------------------------ source ids

    @Test
    void namespaceKeyIsARankingAndTheOldPrefixesWin() {
        assertEquals("ranking", Leaderboards.kind("veins:mined"));
        assertEquals("ranking", Leaderboards.kind("paddock:race-wins"));
        assertEquals("ranking", Leaderboards.kind("Veins:Mined"));
        assertEquals("stat", Leaderboards.kind("stat:PLAY_ONE_MINUTE"));
        assertEquals("placeholder", Leaderboards.kind("placeholder:%vault_eco_balance%"));
        assertEquals("objective", Leaderboards.kind("objective:kills"));
        assertEquals("minigames", Leaderboards.kind("minigames:spawn_run"));
        assertEquals("minigames", Leaderboards.kind("minigames:sprint"));
        assertEquals("", Leaderboards.kind("veins:mined_ore"));       // underscore: no ranking key
        assertEquals("", Leaderboards.kind("1veins:mined"));
        assertEquals("", Leaderboards.kind("veins:"));
        assertEquals("", Leaderboards.kind("nothing"));
    }

    @Test
    void newFormatsForTicksAndBlocks() {
        assertEquals("0:01.000", Leaderboards.format(20, "duration-ticks"));
        assertEquals("1:01.250", Leaderboards.format(1225, "duration-ticks"));
        assertEquals("850 m", Leaderboards.format(850, "blocks"));
        assertEquals("1.25 km", Leaderboards.format(1250, "blocks"));
        assertEquals("12,345.00 km", Leaderboards.format(12_345_000, "blocks"));
        assertEquals("number", CoreRankings.format("NUMBER"));
        assertEquals("decimal", CoreRankings.format("DECIMAL"));
        assertEquals("duration", CoreRankings.format("DURATION_MILLIS"));
        assertEquals("duration-ticks", CoreRankings.format("DURATION_TICKS"));
        assertEquals("blocks", CoreRankings.format("DISTANCE_BLOCKS"));
        assertEquals("number", CoreRankings.format("SOMETHING_LATER"));
        for (RankingInfo.Format format : RankingInfo.Format.values()) assertFalse(CoreRankings.format(format.name()).isBlank());
    }

    // ------------------------------------------------------------------ reading through Core

    @Test
    void declaredRankingIsReadOnTheSampleWithOfflinePlayersAndRendersInOrder() {
        PlaceholderTesting placeholders = withMined(40, 900, 120, 7, 300);
        Log log = new Log();
        PlaceholderRankings source = new PlaceholderRankings(() -> CoreRankings.of(placeholders.placeholders()), () -> log.logger);
        assertTrue(source.ranking(MINED, false).isEmpty());          // nothing before the first sample
        // Eve is online under a new name; the others are offline and still listed
        source.sample(List.of(MINED), id -> id.equals(IDS.get(4)) ? "EveNew" : null);

        List<Leaderboards.Ranked> ranking = source.ranking(MINED, false);
        assertEquals(List.of("Bob", "EveNew", "Cleo", "Ada", "Dan"), ranking.stream().map(Leaderboards.Ranked::name).toList());
        assertEquals(List.of(1, 2, 3, 4, 5), ranking.stream().map(Leaderboards.Ranked::rank).toList());
        assertEquals(List.of(900.0, 300.0, 120.0, 40.0, 7.0), ranking.stream().map(Leaderboards.Ranked::value).toList());
        assertEquals("Dan", source.ranking(MINED, true).getFirst().name());   // order: ascending in the element
        assertTrue(log.lines.isEmpty(), log.lines.toString());

        RankingReader.Info info = source.info(MINED).orElseThrow();
        assertEquals("Ore mined", info.label());
        assertEquals("VystormVeins", info.plugin());
        assertFalse(info.lowest());
        assertEquals("number", info.format());

        // a top element over these rows: three rows, the viewer (renamed Eve) highlighted from the same rows
        Board.Top top = new Board.Top(MINED, 0, 0, 256, 3, 16, 0xFFFFFF, 0x00FF00, false, true, "number", false, true, "SansSerif", "");
        List<Leaderboards.Ranked> shown = Composer.rows(source.ranking(MINED, top.lowest()), top, "Dan");
        assertEquals(List.of("Bob", "EveNew", "Cleo", "Dan"), shown.stream().map(Leaderboards.Ranked::name).toList());
        assertEquals(5, shown.getLast().rank());

        Board.Top five = new Board.Top(MINED, 0, 0, 256, 5, 16, 0xFFFFFF, 0x00FF00, false, true, "number", false, false, "SansSerif", "");
        Board board = new Board("v", "w", 0, 0, 0, 0, -1, 2, 1, true, 0x000000, 100, List.of(five), List.of(), List.of());
        Composer composer = new Composer((file, frame, w, h, dither) -> null, name -> null);
        int[] empty = composer.render(board, s -> s, "");
        composer.rankings(source::ranking);
        int[] filled = composer.render(board, s -> s, "");
        for (int pixel : empty) assertEquals(0, pixel & 0xFFFFFF);
        assertEquals(5, rowsWithColour(filled, 0x00FF00, 16));
    }

    @Test
    void orderAndFormatComeFromTheRankingUnlessTheElementSetsThem() throws Exception {
        PlaceholderTesting placeholders = PlaceholderTesting.detached();
        placeholders.placeholders().register(PlaceholderTesting.plugin("VystormWinter"), "winter").ranking("sled-best",
                RankingInfo.of("Best sled run", "Fastest sled run").ascending().format(RankingInfo.Format.DURATION_MILLIS),
                n -> List.of(new RankingSource.Row(IDS.get(0), "Ada", 65_250), new RankingSource.Row(IDS.get(1), "Bob", 61_000)));
        PlaceholderRankings source = new PlaceholderRankings(() -> CoreRankings.of(placeholders.placeholders()), () -> new Log().logger);
        source.sample(List.of("winter:sled-best"), id -> null);
        RankingReader.Info info = source.info("winter:sled-best").orElseThrow();
        assertTrue(info.lowest());
        assertEquals("duration", info.format());

        Board board = Board.read("w", yaml("""
                elements:
                  - {type: top, source: "winter:sled-best"}
                  - {type: top, source: "winter:sled-best", order: descending, format: number}
                  - {type: top, source: "winter:sled-best", order: sideways}
                """));
        List<Board.Top> tops = board.tops();
        assertFalse(tops.get(0).orderSet());
        assertFalse(tops.get(0).formatSet());
        Board.Top fromRanking = tops.get(0).defaults(info.lowest(), info.format());
        assertTrue(fromRanking.lowest());
        assertEquals("duration", fromRanking.format());
        assertEquals("1:01.000", Leaderboards.format(source.ranking(fromRanking.source(), fromRanking.lowest()).getFirst().value(), fromRanking.format()));
        assertEquals("Bob", source.ranking("winter:sled-best", fromRanking.lowest()).getFirst().name());

        Board.Top written = tops.get(1).defaults(info.lowest(), info.format());
        assertFalse(written.lowest());
        assertEquals("number", written.format());
        assertEquals("Ada", source.ranking("winter:sled-best", written.lowest()).getFirst().name());
        // an unknown order word counts as not written
        assertTrue(tops.get(2).defaults(info.lowest(), info.format()).lowest());
        // elements built in code (as before 1.21.0) keep what they say
        Board.Top old = new Board.Top("winter:sled-best", 0, 0, 0, 5, 16, 0, 0, true, true, "number", false, false, "SansSerif", "");
        assertEquals(old, old.defaults(true, "duration"));

        // the Composer asks for the effective element before it draws
        Board.Top plain = tops.get(0);
        Board one = new Board("w", "w", 0, 0, 0, 0, -1, 2, 1, true, 0x000000, 100, List.of(plain), List.of(), List.of());
        Composer composer = new Composer((file, frame, w, h, dither) -> null, name -> null);
        List<Boolean> asked = new ArrayList<>();
        composer.rankings(new Composer.Rankings() {
            @Override public List<Leaderboards.Ranked> ranking(String id, boolean lowest) { asked.add(lowest); return source.ranking(id, lowest); }
            @Override public Board.Top effective(Board.Top top) { return top.defaults(info.lowest(), info.format()); }
        });
        composer.render(one, s -> s, "");
        assertEquals(List.of(true), asked);
    }

    @Test
    void unknownRankingGivesNoDataAndOneLineUntilThePluginDeclaresIt() {
        PlaceholderTesting placeholders = PlaceholderTesting.detached();
        Log log = new Log();
        PlaceholderRankings source = new PlaceholderRankings(() -> CoreRankings.of(placeholders.placeholders()), () -> log.logger);
        source.sample(List.of(MINED, "paddock:race-wins"), id -> null);
        source.sample(List.of(MINED, "paddock:race-wins"), id -> null);
        source.sample(List.of(MINED), id -> null);
        assertTrue(source.ranking(MINED, false).isEmpty());
        assertTrue(source.info(MINED).isEmpty());
        assertEquals(2, log.lines.size(), log.lines.toString());
        assertTrue(log.lines.stream().anyMatch(line -> line.contains(MINED)));
        assertTrue(log.lines.stream().anyMatch(line -> line.contains("paddock:race-wins")));

        // the plugin starts later: its ranking appears at the next sample, without a new line
        Plugin veins = PlaceholderTesting.plugin("VystormVeins");
        placeholders.placeholders().register(veins, "veins").ranking("mined", RankingInfo.of("Ore mined", ""),
                n -> List.of(new RankingSource.Row(IDS.get(0), "Ada", 12)));
        source.sample(List.of(MINED), id -> null);
        assertEquals("Ada", source.ranking(MINED, false).getFirst().name());
        assertEquals(2, log.lines.size(), log.lines.toString());

        // and gone again when the plugin is disabled
        placeholders.disable(veins);
        source.sample(List.of(MINED), id -> null);
        assertTrue(source.ranking(MINED, false).isEmpty());
    }

    @Test
    void coreWithoutTheCapabilityGivesNoDataNoErrorAndOneLine() {
        Log log = new Log();
        // the reader is never built without the capability, so Core's ranking classes are never touched
        assertNull(BoardRankings.rankingReader(false, () -> { throw new AssertionError("asked an older Core for rankings"); }, log.logger));
        PlaceholderRankings source = new PlaceholderRankings(() -> null, () -> log.logger);
        assertFalse(source.available());
        assertTrue(source.declared().isEmpty());
        assertTrue(source.declared(MINED).isEmpty());
        source.sample(List.of(MINED), id -> null);
        source.sample(List.of(MINED), id -> null);
        assertTrue(source.ranking(MINED, false).isEmpty());
        assertTrue(source.read(MINED, false, id -> null).isEmpty());
        assertEquals(1, log.lines.size(), log.lines.toString());
        assertTrue(log.lines.getFirst().contains("0.67.0"));
        // a Core that refuses (an old jar would throw a LinkageError) is logged and treated the same
        assertNull(BoardRankings.rankingReader(true, () -> { throw new NoClassDefFoundError("RankingInfo"); }, log.logger));
        assertEquals(2, log.lines.size());
    }

    @Test
    void sourceThatThrowsCountsAsEmptyAndCoreLogsIt() {
        PlaceholderTesting placeholders = PlaceholderTesting.detached();
        placeholders.placeholders().register(PlaceholderTesting.plugin("VystormVeins"), "veins").ranking("mined", RankingInfo.of("Ore mined", ""),
                n -> { throw new IllegalStateException("broken"); });
        Log log = new Log();
        PlaceholderRankings source = new PlaceholderRankings(() -> CoreRankings.of(placeholders.placeholders()), () -> log.logger);
        source.sample(List.of(MINED), id -> null);
        assertTrue(source.ranking(MINED, false).isEmpty());
        assertTrue(log.lines.isEmpty(), log.lines.toString());   // Core already logs a failing source once
        assertEquals(1, placeholders.warnings().size());
    }

    @Test
    void listingAndCompletionShowEveryDeclaredRankingWithItsLabel() {
        PlaceholderTesting placeholders = withMined(1, 2);
        placeholders.placeholders().register(PlaceholderTesting.plugin("VystormPaddock"), "paddock").ranking("race-wins",
                RankingInfo.of("Race wins", "Races won"), n -> List.of());
        PlaceholderRankings source = new PlaceholderRankings(() -> CoreRankings.of(placeholders.placeholders()), () -> new Log().logger);
        List<RankingReader.Info> declared = source.declared();
        assertEquals(List.of("paddock:race-wins", "veins:mined"), declared.stream().map(RankingReader.Info::id).sorted().toList());
        assertEquals(List.of("Ore mined", "Race wins"), declared.stream().map(RankingReader.Info::label).sorted().toList());
        assertEquals("Race wins", source.declared("PADDOCK:RACE-WINS").orElseThrow().label());
        // read at once for /boards top (not kept for the boards)
        assertEquals(List.of("Bob", "Ada"), source.read(MINED, false, id -> null).stream().map(Leaderboards.Ranked::name).toList());
        assertTrue(source.ranking(MINED, false).isEmpty());
    }

    @Test
    void minigamesDeclaringCoreRankingsIsPreferredAndSaidOnce() {
        PlaceholderTesting placeholders = PlaceholderTesting.detached();
        placeholders.placeholders().register(PlaceholderTesting.plugin("VystormMinigames"), "minigames").ranking("sprint",
                RankingInfo.of("Sprint", "").ascending().format(RankingInfo.Format.DURATION_MILLIS),
                n -> List.of(new RankingSource.Row(IDS.get(0), "Ada", 42_000)));
        Log log = new Log();
        PlaceholderRankings source = new PlaceholderRankings(() -> CoreRankings.of(placeholders.placeholders()), () -> log.logger);
        List<String> courses = List.of("minigames:sprint", "minigames:spawn_run");
        assertEquals(java.util.Set.of("minigames:sprint"), source.declaredAmong(courses));
        assertEquals(java.util.Set.of("minigames:sprint"), source.declaredAmong(courses));
        assertEquals(1, log.lines.size(), log.lines.toString());
        assertTrue(log.lines.getFirst().contains("minigames:sprint"));
        source.sample(List.of("minigames:sprint"), id -> null);
        assertEquals("Ada", source.ranking("minigames:sprint", true).getFirst().name());
    }

    /** Only CoreRankings may name Core's ranking types: an older Core lacks them, and Boards must still load there. */
    @Test
    void onlyCoreRankingsNamesCoresRankingTypes() throws IOException {
        List<String> offending = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                if (file.getFileName().toString().equals("CoreRankings.java")) continue;
                String text = Files.readString(file);
                for (String type : List.of("RankingInfo", "RankingSource", "PlaceholderRanking"))
                    if (java.util.regex.Pattern.compile("\\b" + type + "\\b").matcher(text).find()) offending.add(file.getFileName() + " mentions " + type);
            }
        }
        assertEquals(List.of(), offending);
        String plugin = Files.readString(Path.of("src/main/java/at/esoren/vystormboards/BoardRankings.java"));
        assertTrue(plugin.contains("CoreApi.has(\"placeholder-rankings\")"));
        assertEquals("0.88.0", BoardsBootstrap.MIN_CORE, "the minimum Core version (Folia scheduling through Core 0.88.0) must not rise");
    }

    // ------------------------------------------------------------------ helpers

    private static int rowsWithColour(int[] pixels, int colour, int size) {
        int rows = 0, rowHeight = (int) Math.round(size * 1.35);
        for (int row = 0; row < 6; row++) {
            boolean found = false;
            for (int y = row * rowHeight; y < Math.min(128, (row + 1) * rowHeight); y++)
                for (int x = 0; x < 256; x++) if ((pixels[y * 256 + x] & 0xFFFFFF) == colour) found = true;
            if (found) rows++;
        }
        return rows;
    }

    private static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(text);
        return yaml;
    }

    private static final class Log {
        final List<String> lines = new ArrayList<>();
        final Logger logger = Logger.getAnonymousLogger();

        Log() {
            logger.setUseParentHandlers(false);
            logger.addHandler(new Handler() {
                @Override public void publish(LogRecord record) { lines.add(record.getMessage()); }
                @Override public void flush() { }
                @Override public void close() { }
            });
        }
    }
}
