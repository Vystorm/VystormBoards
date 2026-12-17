package at.esoren.vystormboards;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AnnoyanceRegressionTest {
    @TempDir Path dir;

    private Board layout(String yaml) throws Exception {
        var config = new YamlConfiguration();
        config.loadFromString(yaml);
        return Board.read("wall", config);
    }

    @Test void badReplacementPreservesLiveBoardsAndReportsLocation() throws Exception {
        var plugin = BugFixRegressionTest.reloadable(dir);
        var board = layout("facing: west");
        var runtime = new BoardRuntime(board, (b,p) -> "", (b,p) -> new byte[16384]);
        @SuppressWarnings("unchecked") var boards = (Map<String,BoardRuntime>) BugFixRegressionTest.get(plugin, "boards");
        boards.put("wall", runtime);
        Files.writeString(dir.resolve("boards.yml"), "boards: [broken");
        CommandSender admin = mock(CommandSender.class);
        doCallRealMethod().when(plugin).reload(admin);
        plugin.reload(admin);
        assertSame(runtime, boards.get("wall"));
        verify((Vystorm.vystorm_core.lang.Lang)BugFixRegressionTest.get(plugin, "lang")).send(eq(admin), eq("config-broken"),
                eq("file"), eq("boards.yml"), eq("problem"), contains("column"));
        assertThrows(IllegalArgumentException.class, () -> layout("facing: roof"));
        assertThrows(IllegalArgumentException.class, () -> layout("elements: [{type: typo}]"));
    }

    @Test void repairedDataReplacesEmptyStateBeforeWritesAreEnabled() throws Exception {
        var plugin = BugFixRegressionTest.reloadable(dir);
        var file = dir.resolve("polls.yml").toFile();
        Files.writeString(file.toPath(), "polls: [");
        assertNull(BugFixRegressionTest.call(plugin, "readData", new Class<?>[]{java.io.File.class}, file));
        BugFixRegressionTest.call(plugin, "retryUnreadable", new Class<?>[0]);
        var blocked = (Set<?>)BugFixRegressionTest.get(plugin, "unreadable");
        assertTrue(blocked.contains(file));
        Files.writeString(file.toPath(), "polls: {summer: {closed: true}}");
        BugFixRegressionTest.call(plugin, "retryUnreadable", new Class<?>[0]);
        assertFalse(blocked.contains(file));
        assertTrue(((Polls)BugFixRegressionTest.get(plugin, "polls")).closed("summer"));
    }

    @Test void hitTestingUsesLastDeliveredTileEvenAfterNewPictureIsReady() throws Exception {
        var board = layout("width: 2\npages: [[], []]\nclicks: [{page: 1, command: a}, {page: 2, command: b}]");
        var current = new java.util.concurrent.atomic.AtomicInteger();
        var runtime = new BoardRuntime(board, (b,p,page) -> "", (b,p,page) -> new byte[32768],
                (b,p) -> current.get(), 1, false);
        Player player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        runtime.delivered(player, runtime.current(player), -1);
        current.set(1);
        runtime.invalidate();
        runtime.delivered(player, runtime.current(player), 1);
        assertEquals(0, runtime.shownPage(id, 0));
        assertEquals(1, runtime.shownPage(id, 1));
        runtime.disconnect(id);
        assertEquals(-1, runtime.shownPage(id, 0));
    }

    @Test void footprintAndFullResolutionTilesUseTheSameRowOrder() throws Exception {
        var b = layout("width: 2\nheight: 2\nfacing: north");
        assertEquals(3, b.tileAt(-1, -1, 0));
        assertEquals(-1, b.tileAt(-1, -1, 1));
        int[] rgb = new int[b.pixelWidth() * b.pixelHeight()];
        rgb[128 * b.pixelWidth() + 128] = 0xff9010;
        assertEquals(0xff9010, PreviewImages.tileImage(b, rgb, 3).getRGB(0,0) & 0xffffff);
    }

    @Test void rewardWaitSurvivesReorderAndRestart() throws Exception {
        var original = layout("clicks: [{command: reward}, {command: shop}]");
        var reordered = layout("clicks: [{command: shop}, {command: reward}]");
        var player = UUID.randomUUID();
        var waits = new ClickCooldowns();
        waits.start(player, original.clicks.getFirst().storageKey("wall"), 100, 86400);
        var restored = new ClickCooldowns();
        restored.load(waits.save(101), 102);
        assertEquals(86400, restored.remaining(player, reordered.clicks.getLast().storageKey("wall"), 103));
        assertEquals(0, restored.remaining(player, reordered.clicks.getFirst().storageKey("wall"), 103));
    }

    @Test void numericSourceLocaleAndLeadingScoresSurviveSampling() {
        assertEquals(12.5, Board.number("€ 12,50", Locale.GERMANY));
        assertEquals(1234.5, Board.number("1,234.50", Locale.US));
        var scores = new Leaderboards();
        scores.put("stat:JUMP", UUID.randomUUID(), "Holder", 999, 1, 2, 1, false);
        for (int i = 2; i < 10; i++) scores.put("stat:JUMP", UUID.randomUUID(), "P" + i, i, i, 2, 1, false);
        scores.load(scores.save());
        assertEquals(3, scores.size("stat:JUMP"));
        assertEquals("Holder", scores.ranking("stat:JUMP", false).getFirst().name());
    }

    @Test void failedRewardAndTranslatedChoiceSurviveVoteStorage() {
        var polls = new Polls(() -> 100L);
        var player = UUID.randomUUID();
        polls.vote("summer", "build_contest", player, false);
        polls.failedReward("summer", player, "button");
        polls.deadline("summer", 10);
        polls.load(polls.save());
        assertEquals(List.of("summer"), polls.reopening());
        assertEquals("button", polls.failedReward("summer", player));
        assertEquals("Build contest", polls.apply("{vote:summer}", player, (id, option) -> "Build contest"));
        polls.reset("summer");
        assertNull(polls.failedReward("summer", player));
    }

    @Test void snapshotRefreshReusesUnchangedPngAndObservesTheLastRemoval() throws Exception {
        Files.writeString(dir.resolve("gallery.yml"), "exhibits: {1: {published: true}}");
        Files.writeString(dir.resolve("album.yml"), "photos: {}");
        ImageIO.write(new BufferedImage(4,4,BufferedImage.TYPE_INT_RGB), "png", dir.resolve("1.png").toFile());
        var first = SnapshotPhotos.refresh(dir, "snapshot:gallery", 30, 8, Map.of());
        var second = SnapshotPhotos.refresh(dir, "snapshot:gallery", 30, 8, first.photos());
        assertSame(first.loaded().frames().getFirst(), second.loaded().frames().getFirst());
        Files.delete(dir.resolve("1.png"));
        assertNull(SnapshotPhotos.refresh(dir, "snapshot:gallery", 30, 8, second.photos()).loaded());
    }

    @Test void pinsFollowReorderedPagesAndUnrelatedReloads() throws Exception {
        Board a = layout("pages: [[{text: A}], [{text: B}]]");
        Board b = layout("pages: [[{text: B}], [{text: A}]]");
        PageNavigation nav = new PageNavigation();
        UUID player = UUID.randomUUID();
        assertTrue(nav.navigate(a, player, "2", 0));
        nav.reconcile(Map.of("wall", a), Map.of("wall", a));
        assertEquals(1, nav.page(a, player, 0));
        nav.reconcile(Map.of("wall", a), Map.of("wall", b));
        assertEquals(0, nav.page(b, player, 15000));
    }

    @Test void photoReplacementClearsBindingsAlongWithTheOldPages() throws Exception {
        var plugin = BugFixRegressionTest.reloadable(dir);
        plugin.getConfig().set("render-mode", "entities");
        var config = new YamlConfiguration();
        config.loadFromString("boards: {wall: {clicks: [{command: reward}], pages: [[{text: old}]]}}");
        var board = Board.read("wall", config.getConfigurationSection("boards.wall"));
        var runtime = new BoardRuntime(board, (b,p) -> "", (b,p) -> new byte[16384]);
        try (var bukkit = mockStatic(org.bukkit.Bukkit.class)) {
            BugFixRegressionTest.call(plugin, "replacePhotos", new Class<?>[]{CommandSender.class, BoardRuntime.class,
                    YamlConfiguration.class, String.class, String.class, String.class, String.class}, mock(CommandSender.class),
                    runtime, config, "boards.wall", "snapshot:gallery", "wall", "gallery");
        }
        var written = YamlConfiguration.loadConfiguration(dir.resolve("boards.yml").toFile());
        var saved = Board.read("wall", written.getConfigurationSection("boards.wall"));
        assertTrue(saved.clicks.isEmpty());
        assertTrue(saved.pages.isEmpty());
        assertEquals("snapshot:gallery", ((Board.Image)saved.elements.getFirst()).file());
    }

    @Test void frameReconciliationOnlyTouchesTaggedFramesAndRemovesOrphans() throws Exception {
        BoardsPlugin plugin = BugFixRegressionTest.reloadable(dir);
        var key = (org.bukkit.NamespacedKey)BugFixRegressionTest.get(plugin, "boardKey");
        var world = mock(org.bukkit.World.class);
        when(world.getName()).thenReturn("world");
        var frame = mock(org.bukkit.entity.ItemFrame.class);
        var tags = mock(org.bukkit.persistence.PersistentDataContainer.class);
        when(frame.getPersistentDataContainer()).thenReturn(tags);
        when(frame.getWorld()).thenReturn(world);
        when(frame.getLocation()).thenReturn(new org.bukkit.Location(world, 2, 0, 0));
        var b = layout("width: 1");
        BugFixRegressionTest.set(plugin, "savedLayouts", Map.of("wall", b));
        Class<?>[] params = {java.util.Collection.class};
        var frames = List.of(frame);
        BugFixRegressionTest.call(plugin, "reconcileFrames", params, frames);
        verify(frame, never()).remove();
        when(tags.get(key, org.bukkit.persistence.PersistentDataType.STRING)).thenReturn("wall");
        BugFixRegressionTest.call(plugin, "reconcileFrames", params, frames);
        verify(frame).remove();
        BugFixRegressionTest.set(plugin, "switches", Feature.Switches.without(Feature.BOARDS, Feature.FRAME_PROTECTION));
        when(frame.isFixed()).thenReturn(true);
        when(frame.isInvulnerable()).thenReturn(true);
        BugFixRegressionTest.call(plugin, "reconcileFrames", params, frames);
        verify(frame).setFixed(false);
        verify(frame).setInvulnerable(false);
        verify(frame, times(1)).remove();
    }

    @Test void aSingleBrokenExpansionDoesNotDisableOtherPlaceholders() throws Exception {
        var plugin = BugFixRegressionTest.reloadable(dir);
        BugFixRegressionTest.set(plugin, "switches", Feature.Switches.without(Feature.PLACEHOLDERS));
        BugFixRegressionTest.set(plugin, "papi", getClass().getDeclaredMethod("resolve", org.bukkit.OfflinePlayer.class, String.class));
        Player player = mock(Player.class);
        doCallRealMethod().when(plugin).placeholders(anyString(), eq(player), any());
        var board = layout("width: 1");
        assertEquals("%broken% ok", plugin.placeholders("%broken% %good%", player, board));
        assertEquals("ok %broken%", plugin.placeholders("%good% %broken%", player, board));
        verify(plugin.getLogger(), times(1)).warning(contains("%broken%"));
    }

    public static String resolve(org.bukkit.OfflinePlayer player, String token) {
        if (token.equals("%broken%")) throw new IllegalStateException("test failure");
        return "ok";
    }

    @Test void pickerReportsNameOfConflictingPacketFootprint() throws Exception {
        var plugin = BugFixRegressionTest.reloadable(dir);
        var board = layout("facing: north\nworld: lobby");
        BugFixRegressionTest.set(plugin, "savedLayouts", Map.of("wall", board));
        var world = mock(org.bukkit.World.class);
        when(world.getName()).thenReturn("lobby");
        var block = mock(org.bukkit.block.Block.class);
        when(block.getWorld()).thenReturn(world);
        when(block.getRelative(org.bukkit.block.BlockFace.NORTH)).thenReturn(mock(org.bukkit.block.Block.class));
        doCallRealMethod().when(plugin).room(any(), any(), anyInt(), anyInt());
        var result = plugin.room(block, org.bukkit.block.BlockFace.NORTH, 1, 1);
        assertEquals("board-overlap", result.key());
        assertArrayEquals(new Object[]{"name", "wall"}, result.values());
    }

    @Test void infoShowsEffectiveModeAndOnlyExpandsMapsOnRequest() throws Exception {
        var plugin = BugFixRegressionTest.reloadable(dir);
        var board = layout("width: 2\nmaps: [101, 105]\nclicks: [{navigate: next}]");
        var runtime = new BoardRuntime(board, (b,p) -> "", (b,p) -> new byte[32768], 5, false);
        @SuppressWarnings("unchecked") var boards = (Map<String,BoardRuntime>)BugFixRegressionTest.get(plugin, "boards");
        boards.put("wall", runtime);
        var lang = (Vystorm.vystorm_core.lang.Lang)BugFixRegressionTest.get(plugin, "lang");
        var sender = mock(CommandSender.class);
        doCallRealMethod().when(plugin).info(any(), any());
        plugin.info(sender, new String[]{"info", "wall"});
        plugin.info(sender, new String[]{"info", "wall", "maps"});
        verify(lang, times(2)).plain(sender, "info-shared");
        var sends = mockingDetails(lang).getInvocations().stream().filter(i -> i.getMethod().getName().equals("send")).toList();
        assertEquals("2", sends.getFirst().getArguments()[sends.getFirst().getArguments().length - 1]);
        assertEquals("[101, 105]", sends.getLast().getArguments()[sends.getLast().getArguments().length - 1]);
    }

    @Test void previewFlagsOverflowAtTheBottomOfTheWall() throws Exception {
        var board = layout("elements: [{text: 'One two three four five six seven eight', y: 120, width: 35, size: 18}]");
        var composer = new Composer((file,frame,w,h,dither) -> null, name -> null);
        int[] preview = composer.render(board, s -> s, "", permission -> true, 0, 0, true);
        int[] wall = composer.render(board, s -> s, "", permission -> true, 0, 0);
        assertTrue(java.util.Arrays.stream(preview).anyMatch(rgb -> rgb == 0xffff0000));
        assertFalse(java.util.Arrays.stream(wall).anyMatch(rgb -> rgb == 0xffff0000));
    }

    @Test void durationAndZeroVoteOptionsAreReadable() throws Exception {
        assertEquals("24h 00m", BoardFormats.duration(86400));
        assertEquals("2m 03s", BoardFormats.duration(123));
        assertEquals("5s", BoardFormats.duration(5));
        var plugin = BugFixRegressionTest.reloadable(dir);
        var board = layout("clicks: [{vote: 'event:a'}, {vote: 'event:b'}]");
        @SuppressWarnings("unchecked") var boards = (Map<String,BoardRuntime>)BugFixRegressionTest.get(plugin, "boards");
        boards.put("wall", new BoardRuntime(board, (b,p) -> "", (b,p) -> new byte[16384]));
        var sender = mock(CommandSender.class);
        var lang = (Vystorm.vystorm_core.lang.Lang)BugFixRegressionTest.get(plugin, "lang");
        when(lang.component(eq(sender), anyString(), any(Object[].class))).thenReturn(net.kyori.adventure.text.Component.empty());
        BugFixRegressionTest.set(plugin, "pollsOn", true);
        BugFixRegressionTest.set(plugin, "optionLabels", Map.of());
        when(plugin.pollIds()).thenReturn(Set.of("event"));
        doCallRealMethod().when(plugin).poll(any(), any());
        plugin.poll(sender, new String[]{"poll", "event"});
        for (String option : List.of("a", "b")) verify(lang).send(sender, "poll-option", "option", option,
                "count", 0, "percent", 0, "bar", BoardFormats.bar(0));
    }

    @Test void previewReservationsBecomeReusableAfterExpiryAndCleanupOnlyRemovesIssuedItems() throws Exception {
        var plugin = BugFixRegressionTest.reloadable(dir);
        var editor = new BoardEditor(plugin, TestCore.api(), dir.resolve("boards.yml"));
        UUID owner = UUID.randomUUID();
        @SuppressWarnings("unchecked") var ids = (Map<UUID,Integer>)BugFixRegressionTest.get(editor, "previewIds");
        @SuppressWarnings("unchecked") var previews = (Map<Integer,BoardEditor.Preview>)BugFixRegressionTest.get(editor, "previews");
        ids.put(owner, 7);
        var preview = new BoardEditor.Preview(owner);
        preview.show(new BufferedImage(1,1,BufferedImage.TYPE_INT_RGB));
        previews.put(7, preview);
        assertNull(editor.inactiveReservation(preview.expires - 1));
        assertEquals(owner, editor.inactiveReservation(preview.expires));

        Player player = mock(Player.class);
        var inventory = mock(org.bukkit.inventory.PlayerInventory.class);
        when(player.getInventory()).thenReturn(inventory);
        when(inventory.getSize()).thenReturn(2);
        var issued = mock(org.bukkit.inventory.ItemStack.class);
        var meta = mock(org.bukkit.inventory.meta.MapMeta.class);
        var tags = mock(org.bukkit.persistence.PersistentDataContainer.class);
        when(issued.getType()).thenReturn(org.bukkit.Material.FILLED_MAP);
        when(issued.getItemMeta()).thenReturn(meta);
        when(meta.getPersistentDataContainer()).thenReturn(tags);
        when(tags.has(any(), eq(org.bukkit.persistence.PersistentDataType.BYTE))).thenReturn(true);
        when(inventory.getItem(0)).thenReturn(issued);
        when(inventory.getItem(1)).thenReturn(mock(org.bukkit.inventory.ItemStack.class));
        try (var bukkit = mockStatic(org.bukkit.Bukkit.class)) {
            bukkit.when(() -> org.bukkit.Bukkit.getPlayer(owner)).thenReturn(player);
            BugFixRegressionTest.call(editor, "clearPreview", new Class<?>[]{UUID.class}, owner);
        }
        verify(inventory).setItem(0, null);
        verify(inventory, never()).setItem(eq(1), any());
        assertNull(preview.image);
    }

    @Test void localizedStarterUsesServerLanguageAndContainsNoBranding() throws Exception {
        var plugin = BugFixRegressionTest.reloadable(dir);
        var console = mock(org.bukkit.command.ConsoleCommandSender.class);
        var lang = (Vystorm.vystorm_core.lang.Lang)BugFixRegressionTest.get(plugin, "lang");
        when(lang.plain(console, "board-heading")).thenReturn("Willkommen");
        when(lang.plain(console, "board-greeting")).thenReturn("Hallo");
        try (var bukkit = mockStatic(org.bukkit.Bukkit.class)) {
            bukkit.when(org.bukkit.Bukkit::getConsoleSender).thenReturn(console);
            var template = BugFixRegressionTest.call(plugin, "starter", new Class<?>[]{int.class, int.class}, 2, 1).toString();
            assertTrue(template.contains("Willkommen") && template.contains("Hallo"));
            assertFalse(template.toLowerCase(Locale.ROOT).contains("vystorm"));
        }
    }

    @Test void emptyRankingDiffersFromAnUnavailableProvider() throws Exception {
        var plugin = BugFixRegressionTest.reloadable(dir);
        BugFixRegressionTest.set(plugin, "rankingsOn", true);
        var console = mock(org.bukkit.command.ConsoleCommandSender.class);
        var lang = (Vystorm.vystorm_core.lang.Lang)BugFixRegressionTest.get(plugin, "lang");
        when(lang.plain(console, "ranking-empty")).thenReturn("No scores yet");
        when(lang.plain(console, "action-unavailable")).thenReturn("Unavailable");
        try (var bukkit = mockStatic(org.bukkit.Bukkit.class)) {
            bukkit.when(org.bukkit.Bukkit::getConsoleSender).thenReturn(console);
            assertEquals("No scores yet", BugFixRegressionTest.call(plugin, "emptyRanking", new Class<?>[]{String.class}, "stat:JUMP"));
            assertEquals("Unavailable", BugFixRegressionTest.call(plugin, "emptyRanking", new Class<?>[]{String.class}, "placeholder:%absent%"));
        }
    }

    @Test void frenchAndItalianUseBlockAndBoardTerminology() throws Exception {
        for (String code : List.of("fr", "it")) {
            var lang = new YamlConfiguration();
            lang.load(Path.of("src/main/resources/lang/" + code + ".yml").toFile());
            assertTrue(lang.getString("look-at-wall").contains(code.equals("fr") ? "blocs" : "blocchi"));
            assertTrue(lang.getString("no-room").toLowerCase(Locale.ROOT).contains(code.equals("fr") ? "espace insuffisant" : "spazio insufficiente"));
            if (code.equals("it")) assertTrue(lang.getString("list-header").contains("Pannelli"));
        }
    }

    @Test void fixedAndLargeLayersCanBeEditedWithoutChangingPageNumbers() throws Exception {
        var draft = new BoardDraft("demo", "boards: {demo: {elements: [{text: Hello}], pages: [" + "[], ".repeat(32) + "[]]}}");
        assertEquals(33, draft.count());
        assertTrue(draft.text(-2, 0, "Bienvenue"));
        assertTrue(draft.moveText(-2, 0, 3, 10));
        assertFalse(draft.moveText(-2, 0, 3, 127));
        assertTrue(draft.text(32, -1, "Last"));
        assertEquals("Bienvenue", ((Board.Text)draft.board().elements.getFirst()).text());
    }
}
