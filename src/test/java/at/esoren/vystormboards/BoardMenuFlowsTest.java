package at.esoren.vystormboards;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;
import Vystorm.vystorm_core.compat.dialog.DialogResponseView;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BoardMenuFlowsTest {
    @TempDir Path directory;
    private BoardsPlugin plugin;
    private Player player;
    private Path file;
    private DialogRequest dialog;
    private API core;

    @BeforeEach void setup() throws Exception {
        var owner = mock(JavaPlugin.class);
        when(owner.isEnabled()).thenReturn(true);
        plugin = spy(new BoardsPlugin(owner));
        core = mock(API.class, RETURNS_DEEP_STUBS);
        BugFixRegressionTest.set(plugin, "core", core);
        BugFixRegressionTest.set(plugin, "tasks", BugFixRegressionTest.inlineTasks());
        BugFixRegressionTest.set(plugin, "lang", BoardEditorPanelTest.lang());
        player = mock(Player.class);
        when(player.locale()).thenReturn(Locale.US);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.isOnline()).thenReturn(true);
        when(player.hasPermission("vystormboards.admin")).thenReturn(true);
        var dialogs = core.dialogs();
        doAnswer(call -> { dialog = call.getArgument(2); return null; }).when(dialogs)
                .open(eq(owner), eq(player), any(DialogRequest.class));
        file = directory.resolve("boards.yml");
        BugFixRegressionTest.set(plugin, "boardsFile", file.toFile());
    }

    private static String plain(Component text) { return PlainTextComponentSerializer.plainText().serialize(text); }
    private void click(String label) {
        dialog.buttons().stream().filter(button -> plain(button.label()).equals(label)).findFirst().orElseThrow()
                .action().accept(player, mock(DialogResponseView.class));
    }

    @Test void guestbookModerationPagesContainEightNewestFirst() throws Exception {
        var books = (Guestbooks)BugFixRegressionTest.get(plugin, "guestbooks");
        for (int i = 1; i <= 20; i++) books.add("book", UUID.randomUUID(), "Ann", "entry-" + i, i);
        plugin.guestbook(player, "book", "page", "2");
        var lines = org.mockito.ArgumentCaptor.forClass(Component.class);
        verify(core.compat().platform(), times(10)).sendMessage(eq(player), lines.capture());
        var contents = lines.getAllValues().stream().map(BoardMenuFlowsTest::plain).toList();
        assertTrue(contents.get(0).contains("entry-12"));
        assertTrue(contents.get(7).contains("entry-5"));
        assertTrue(contents.get(8).contains("1") && contents.get(9).contains("3"));
    }

    @Test void photoSetupDistinguishesMissingAndEmptySources() throws Exception {
        doReturn(directory.resolve("Boards").toFile()).when(plugin).getDataFolder();
        var board = Board.read("demo", new YamlConfiguration());
        @SuppressWarnings("unchecked") var boards = (Map<String,BoardRuntime>) BugFixRegressionTest.get(plugin, "boards");
        boards.put("demo", new BoardRuntime(board, (b,p) -> "", (b,p) -> new byte[16384]));
        var lang = mock(Vystorm.vystorm_core.lang.Lang.class);
        BugFixRegressionTest.set(plugin, "lang", lang);
        plugin.photos(player, "demo", "gallery");
        verify(lang).send(player, "photo-missing");
        Files.createDirectories(directory.resolve("VystormSnapshot/photos"));
        plugin.photos(player, "demo", "gallery");
        verify(lang).send(player, "photo-empty", "source", "gallery");
    }

    @Test void savedBoardPickerSearchAndNewBoardUseCommandActions() throws Exception {
        Files.writeString(file, "boards:\n  Lobby: {}\n  Spawn: {}\n");
        doNothing().when(plugin).edit(any(), anyString());
        doNothing().when(plugin).openNewBoard(player);
        // 1.28.0: a Core that cannot show the HTML picker keeps the button list
        when(core.gui().screens().openHtml(any(), any(), any())).thenReturn(null);
        plugin.picker(player, "", 0);
        click("Search boards");
        var response = mock(DialogResponseView.class);
        when(response.getText("value")).thenReturn("LOB");
        dialog.buttons().getFirst().action().accept(player, response);
        assertFalse(dialog.buttons().stream().anyMatch(b -> plain(b.label()).contains("Spawn")));
        click("Edit Lobby");
        verify(plugin).edit(player, "Lobby");
        BugFixRegressionTest.set(plugin, "editorOff", true);
        plugin.picker(player, "", 0);
        assertEquals(1, dialog.buttons().size());
        dialog.buttons().getFirst().action().accept(player, response);
        verify(plugin).openNewBoard(player);
    }

    @Test void signingAfterClearPromptPreservesBothEntries() throws Exception {
        Guestbooks books = (Guestbooks) BugFixRegressionTest.get(plugin, "guestbooks");
        books.add("book", UUID.randomUUID(), "Ann", "one", 1);
        plugin.guestbook(player, "book", "clear", null);
        assertTrue(plain(dialog.body().getFirst().contents()).contains("1"));
        books.add("book", UUID.randomUUID(), "Ben", "two", 2);
        click("Confirm");
        assertEquals(2, books.entries("book").size());
        var first = books.entries("book").getLast();
        plugin.guestbook(player, "book", "remove", first.id().toString());
        assertTrue(plain(dialog.body().getFirst().contents()).contains("Ann"));
        assertTrue(plain(dialog.body().getFirst().contents()).contains("one"));
        books.add("book", UUID.randomUUID(), "Chris", "three", 3);
        click("Confirm");
        assertEquals(List.of("Chris", "Ben"), books.entries("book").stream().map(Guestbooks.Entry::name).toList());
    }

    @Test void photosAndRemovalRequireReviewAndIgnoreStaleApprovals() throws Exception {
        Path directory = Files.createDirectories(file.getParent().resolve("VystormSnapshot/photos"));
        doReturn(file.getParent().resolve("Boards").toFile()).when(plugin).getDataFolder();
        Files.writeString(directory.resolve("album.yml"), "photos: {1: {name: Ann}}");
        Files.writeString(directory.resolve("gallery.yml"), "exhibits: {1: {published: true}}");
        Files.createFile(directory.resolve("1.png"));
        String original = "boards:\n  demo:\n    world: world\n    elements: [{type: text, text: original}]\n    pages: [[]]\n";
        Files.writeString(file, original);
        var board = Board.read("demo", YamlConfiguration.loadConfiguration(file.toFile()).getConfigurationSection("boards.demo"));
        @SuppressWarnings("unchecked") var boards = (Map<String, BoardRuntime>) BugFixRegressionTest.get(plugin, "boards");
        boards.put("demo", new BoardRuntime(board, (b, v) -> "", (b, v) -> new byte[16384]));
        plugin.photos(player, "demo", null);
        click("newest");
        String detail = plain(dialog.body().getFirst().contents());
        assertTrue(detail.contains("newest") && detail.contains("demo") && detail.contains("1"));
        assertEquals(original, Files.readString(file));
        Files.writeString(file, original.replace("original", "changed"));
        click("Confirm");
        assertTrue(Files.readString(file).contains("changed"));
        plugin.remove(player, new String[]{"remove", "demo"});
        assertTrue(plain(dialog.body().getFirst().contents()).contains("world"));
        dialog.cancel().run();
        assertTrue(Files.readString(file).contains("demo"));
    }

    @Test void anyRegisteredRankingCanBeChosenForABoard() throws Exception {
        Files.writeString(file, "boards:\n  demo:\n    world: world\n    width: 2\n    height: 2\n    elements: [{type: text, text: original}]\n");
        var board = Board.read("demo", YamlConfiguration.loadConfiguration(file.toFile()).getConfigurationSection("boards.demo"));
        @SuppressWarnings("unchecked") var boards = (Map<String, BoardRuntime>) BugFixRegressionTest.get(plugin, "boards");
        boards.put("demo", new BoardRuntime(board, (b, v) -> "", (b, v) -> new byte[16384]));
        BugFixRegressionTest.set(plugin, "rankingsOn", true);
        var mining = new RankingReader.Info("skills:mining", "Mining", "", false, "number", "VystormSkills");
        RankingReader reader = mock(RankingReader.class);
        when(core.lang().resolve(any(), anyString())).thenAnswer(call -> call.getArgument(1));
        when(reader.rankings()).thenReturn(List.of(mining));
        when(reader.info("skills:mining")).thenReturn(Optional.of(mining));
        when(reader.info("skills:gone")).thenReturn(Optional.empty());
        BugFixRegressionTest.set(plugin, "placeholderRankings", new PlaceholderRankings(() -> reader, () -> null));
        plugin.showRanking(player, "demo", null);
        assertEquals(List.of("Mining (VystormSkills)"), dialog.buttons().stream().map(b -> plain(b.label())).toList());
        plugin.showRanking(player, "demo", "skills:gone");
        plugin.showRanking(player, "demo", "skills:mining");
        assertTrue(Files.readString(file).contains("original"), "asks first");
    }

    @Test void rankingLayoutFitsTheBoard() {
        for (int w = 1; w <= 4; w++) for (int h = 1; h <= 4; h++) {
            int height = h * 128;
            var top = BoardFormats.rankingElements(w * 128, height, "Mining", "skills:mining").get(2);
            int rows = (int) top.get("rows"), size = (int) top.get("size"), y = (int) top.get("y");
            assertTrue(rows >= 3 && rows <= 10 && y + rows * Math.round(size * 1.35) <= height, w + "x" + h + " " + top);
        }
    }

    @Test void incompleteCoordinatesAndUnknownPollNeverReachMutation() throws Exception {
        for (int length = 5; length < 9; length++)
            plugin.create(player, Arrays.copyOf(new String[]{"create","demo","2","2","world","1","2","3"}, length));
        verify(player, never()).getTargetBlockExact(anyInt());
        BugFixRegressionTest.set(plugin, "pollsOn", true);
        Polls polls = (Polls) BugFixRegressionTest.get(plugin, "polls");
        polls.setClosed("event", true);
        plugin.poll(player, new String[]{"poll", "eve", "close"});
        assertEquals(Set.of("event"), plugin.pollIds());
    }

    @Test void deadlineDialogSetsAndClearsUsingServerTime() throws Exception {
        BugFixRegressionTest.set(plugin, "pollsOn", true);
        Polls polls = (Polls) BugFixRegressionTest.get(plugin, "polls");
        polls.setClosed("event", true);
        plugin.deadline(player, new String[]{"deadline", "event", "set"});
        var response = mock(DialogResponseView.class);
        String time = java.time.LocalDate.now().plusDays(2) + "T18:00";
        when(response.getText("value")).thenReturn(time);
        dialog.buttons().getFirst().action().accept(player, response);
        assertEquals(Countdown.parse(time, java.time.ZoneId.systemDefault()).toEpochMilli(), polls.deadline("event"));
        plugin.deadline(player, new String[]{"deadline", "event", "clear"});
        assertEquals(0, polls.deadline("event"));
    }

    @Test void reconnectResumesAChangedDraftWithNewSessionIdentity() throws Exception {
        Files.writeString(file, "boards: {demo: {}}");
        var editor = spy(new BoardEditor(plugin, core, file));
        doNothing().when(editor).openChest(eq(player), anyInt());
        editor.open(player, "demo");
        var first = editor.session(player);
        first.draft().text(0, -1, "unsaved");
        var quit = mock(org.bukkit.event.player.PlayerQuitEvent.class);
        when(quit.getPlayer()).thenReturn(player);
        editor.quit(quit);
        assertTrue(editor.resumable(player));
        editor.open(player, null);
        assertNotSame(first, editor.session(player));
        assertEquals("unsaved", editor.session(player).draft().elements(0).getFirst().get("text"));
        assertFalse(editor.current(player, first, 0));
    }

    @Test void irreversibleVoteAsksPlayerAndRetriesOnlyAFailedReward() throws Exception {
        var world = mock(org.bukkit.World.class);
        var location = new org.bukkit.Location(world, .5, .5, -2, 0, 0);
        when(player.getEyeLocation()).thenReturn(location);
        when(player.getLocation()).thenReturn(location);
        when(player.getWorld()).thenReturn(world);
        when(player.getName()).thenReturn("Ann");
        when(player.performCommand("reward")).thenReturn(false, true);
        var yaml = new YamlConfiguration();
        yaml.loadFromString("clicks: [{vote: 'event:build_contest', command: reward, label: Building}]");
        var board = Board.read("demo", yaml);
        var runtime = new BoardRuntime(board, (b,p) -> "", (b,p) -> new byte[16384]);
        @SuppressWarnings("unchecked") var boards = (Map<String,BoardRuntime>) BugFixRegressionTest.get(plugin, "boards");
        boards.put("demo", runtime);
        BugFixRegressionTest.set(plugin, "pollsOn", true);
        BugFixRegressionTest.set(plugin, "allowChange", false);
        BugFixRegressionTest.set(plugin, "optionLabels", Map.of("event:build_contest", "Building"));
        when(core.lang().resolve(player, "Building")).thenReturn("Building");
        var polls = (Polls) BugFixRegressionTest.get(plugin, "polls");
        var clickTypes = new Class<?>[]{Player.class, BoardRuntime.class};
        BugFixRegressionTest.call(plugin, "click", clickTypes, player, runtime);
        assertEquals(0, polls.total("event"));
        assertTrue(plain(dialog.title()).contains("Building"));
        click("Confirm");
        assertEquals(1, polls.total("event"));
        assertNotNull(polls.failedReward("event", player.getUniqueId()));
        ((Map<?,?>) BugFixRegressionTest.get(plugin, "lastClick")).clear();
        BugFixRegressionTest.call(plugin, "click", clickTypes, player, runtime);
        assertNull(polls.failedReward("event", player.getUniqueId()));
        assertEquals(1, polls.total("event"));
        verify(player, times(2)).performCommand("reward");
    }

    @Test void guestbookWaitStartsOnlyAfterAcceptedTextAndIsScopedToBook() throws Exception {
        when(player.hasPermission("vystormboards.admin")).thenReturn(false);
        when(player.getName()).thenReturn("Ann");
        doReturn(new YamlConfiguration()).when(plugin).getConfig();
        Class<?>[] types = {Player.class, String.class, String.class, int.class, String.class};
        BugFixRegressionTest.call(plugin, "signBook", types, player, "spawn", "key", 100, "");
        dialog.cancel().run();
        var cooldowns = (ClickCooldowns) BugFixRegressionTest.get(plugin, "cooldowns");
        assertEquals(0, cooldowns.remaining(player.getUniqueId(), "key", System.currentTimeMillis()));
        var response = mock(DialogResponseView.class);
        when(response.getText("value")).thenReturn("a".repeat(61), "Welcome");
        dialog.buttons().getFirst().action().accept(player, response);
        assertEquals(0, cooldowns.remaining(player.getUniqueId(), "key", System.currentTimeMillis()));
        dialog.buttons().getFirst().action().accept(player, response);
        long now = System.currentTimeMillis();
        assertTrue(cooldowns.remaining(player.getUniqueId(), "key", now) > 0);
        var wait = new Class<?>[]{Player.class, String.class, long.class};
        assertTrue((long)BugFixRegressionTest.call(plugin, "guestbookWait", wait, player, "spawn", now) > 0);
        assertEquals(0L, BugFixRegressionTest.call(plugin, "guestbookWait", wait, player, "elsewhere", now));
    }

    @Test void dirtyDraftCanResumeOrDiscardBeforeSwitching() throws Exception {
        Files.writeString(file, "boards:\n  Lobby: {}\n  Spawn: {}\n");
        var editor = spy(new BoardEditor(plugin, core, file));
        doNothing().when(editor).openChest(eq(player), anyInt());
        editor.open(player, "Lobby");
        var first = editor.session(player);
        first.draft().text(0, -1, "unsaved");
        editor.open(player, "Spawn");
        click("Resume draft");
        assertSame(first, editor.session(player));
        editor.open(player, "Spawn");
        click(plugin.lang().plain(player, "editor.discard"));
        assertEquals("Spawn", editor.session(player).draft().name);
        assertFalse(Files.readString(file).contains("unsaved"));
    }

    @Test void rankingsPageBackReturnsToOrigin() {
        doReturn(true).when(plugin).playerMenuOn();
        when(player.hasPermission(BoardsMenuEntries.PERMISSION)).thenReturn(true);
        Map<String, Leaderboards.Ranked> places = new LinkedHashMap<>();
        for (int i = 0; i < 8; i++) places.put("stat:" + i, new Leaderboards.Ranked(1, "Ann", i));
        doReturn(places).when(plugin).places("Ann");
        doReturn("Ranking").when(plugin).label(eq(player), anyString());
        doReturn("1").when(plugin).format(anyString(), anyDouble());
        var back = mock(Runnable.class);
        plugin.rankingMenu(player, "Ann", 0, back);
        assertEquals(6, dialog.body().size());
        click(plugin.lang().plain(player, "qol.next"));
        assertEquals(2, dialog.body().size());
        click(plugin.lang().plain(player, "qol.back"));
        verify(back).run();
    }

    @Test void givenCoreWithHtmlScreens_whenPickerOpens_thenHtmlScreenWithTheSavedBoardsAndNoDialog() throws Exception {
        Files.writeString(file, "boards:\n  lobby: {}\n  spawn: {}\n");
        var shown = org.mockito.ArgumentCaptor.forClass(Vystorm.vystorm_core.screen.HtmlScreen.class);
        when(core.gui().screens().openHtml(any(), eq(player), shown.capture())).thenReturn(mock(Vystorm.vystorm_core.screen.HtmlScreenHandle.class));
        dialog = null;
        plugin.picker(player, "", 0);
        assertNull(dialog, "no button list when the HTML screen opened");
        String html = shown.getValue().html();
        assertTrue(html.contains("id=\"edit-0\"") && html.contains("id=\"edit-1\"") && html.contains("id=\"new\""), html);
        assertTrue(html.contains(">lobby<") && html.contains(">spawn<"), html);
    }

    @Test void givenHandWrittenBoardNameWithCapitals_whenEditClickedInTheHtmlPicker_thenThatBoardOpens() throws Exception {
        Files.writeString(file, "boards:\n  Lobby: {}\n");
        doNothing().when(plugin).edit(any(), anyString());
        var shown = org.mockito.ArgumentCaptor.forClass(Vystorm.vystorm_core.screen.HtmlScreen.class);
        var handle = mock(Vystorm.vystorm_core.screen.HtmlScreenHandle.class);
        when(handle.player()).thenReturn(player);
        when(core.gui().screens().openHtml(any(), eq(player), shown.capture())).thenReturn(handle);
        plugin.picker(player, "", 0);
        String html = shown.getValue().html();
        var id = java.util.regex.Pattern.compile("id=\"(edit-[^\"]+)\"").matcher(html);
        assertTrue(id.find(), html);
        shown.getValue().onAction().accept(handle, new Vystorm.vystorm_core.screen.HtmlAction(id.group(1), "", Vystorm.vystorm_core.screen.HtmlAction.Kind.values()[0], "", java.util.Map.of()));
        verify(plugin).edit(player, "Lobby");
    }
}
