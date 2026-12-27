package at.esoren.vystormboards;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.panel.*;
import Vystorm.vystorm_core.picker.Picked;
import Vystorm.vystorm_core.picker.WorldPick;
import Vystorm.vystorm_core.visual.BlockPosition;
import com.google.gson.JsonObject;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class NewBoardPanelTest {
    private static final NewBoardPanel.Actions NO_ACTIONS = new NewBoardPanel.Actions() {
        @Override public Result set(PanelAction action, String key, Object value) { fail("Rendering must not perform actions"); return Result.ok(); }
        @Override public Result pick(PanelAction action) { fail("Rendering must not perform actions"); return Result.ok(); }
    };

    private JsonObject render(NewBoardPanel.Form form, boolean worldPick, String language) throws Exception {
        return PanelTesting.render(NewBoardPanel.panel(BoardEditorPanelTest.context(mock(Player.class), BoardEditorPanelTest.lang(), language),
                form, worldPick, NO_ACTIONS));
    }

    private BoardsPlugin plugin() throws Exception {
        BoardsPlugin plugin = mock(BoardsPlugin.class);
        var owner = mock(org.bukkit.plugin.java.JavaPlugin.class);
        when(plugin.owner()).thenReturn(owner);
        when(plugin.isEnabled()).thenReturn(true);
        when(plugin.lang()).thenReturn(BoardEditorPanelTest.lang());
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        return plugin;
    }

    private Player admin() {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.isOnline()).thenReturn(true);
        when(player.hasPermission(NewBoardPanel.PERMISSION)).thenReturn(true);
        return player;
    }

    /** Registers the panel the way onEnable does; returns it with the captured spec. */
    private record Registered(NewBoardPanel panel, PanelSpec spec, Panels panels) {}
    private Registered register(BoardsPlugin plugin, boolean worldPick, boolean fallbackContext) {
        Panels panels = mock(Panels.class);
        try (var core = mockStatic(CoreApi.class); var factory = mockStatic(Panels.class)) {
            core.when(() -> CoreApi.has("world-pick")).thenReturn(worldPick);
            core.when(() -> CoreApi.has("panel-fallback-context")).thenReturn(fallbackContext);
            factory.when(() -> Panels.of(plugin.owner())).thenReturn(panels);
            NewBoardPanel panel = NewBoardPanel.register(plugin, TestCore.api());
            var spec = ArgumentCaptor.forClass(PanelSpec.class);
            verify(panels).register(eq(NewBoardPanel.NAME), spec.capture());
            return new Registered(panel, spec.getValue(), panels);
        }
    }

    private PanelAction action(Player player, PanelSession session) {
        PanelAction action = mock(PanelAction.class);
        when(action.player()).thenReturn(player);
        when(action.session()).thenReturn(session);
        return action;
    }

    @Test void givenForm_whenRendered_thenNameSizeAndChooseWallAreShown() throws Exception {
        var doc = render(new NewBoardPanel.Form("lobby", 4, 3), true, "en");
        assertTrue(PanelTesting.ids(doc).containsAll(List.of("name", "width", "height", "pick")));
        assertEquals("lobby", PanelTesting.find(doc, "name").get("value").getAsString());
        assertEquals(4, PanelTesting.find(doc, "width").get("value").getAsInt());
        assertEquals(3, PanelTesting.find(doc, "height").get("value").getAsInt());
        for (String id : List.of("width", "height")) {
            assertEquals(1, PanelTesting.find(doc, id).get("min").getAsInt());
            assertEquals(16, PanelTesting.find(doc, id).get("max").getAsInt());
        }
        assertEquals("Choose wall", PanelTesting.plain(PanelTesting.find(doc, "pick").get("label")));
        assertTrue(doc.toString().contains("left-click the wall block"), "world pick hint");
        assertTrue(render(new NewBoardPanel.Form("", 2, 2), false, "en").toString().contains("[Create here]"), "chat button hint without world pick");
    }

    @Test void givenEditorOn_whenRendered_thenEditABoardIsAButtonInsteadOfTheCommandLine() throws Exception {
        var doc = render(new NewBoardPanel.Form("lobby", 2, 2), true, "en");
        assertEquals("Edit a board", PanelTesting.plain(PanelTesting.find(doc, "edit-board").get("label")));
        assertFalse(doc.toString().contains("/boards edit"), doc.toString());
        assertFalse(doc.toString().contains("(1-16)"), "the number fields show their range themselves");
        var off = PanelTesting.render(NewBoardPanel.panel(BoardEditorPanelTest.context(mock(Player.class), BoardEditorPanelTest.lang(), "en"),
                new NewBoardPanel.Form("", 2, 2), true, NO_ACTIONS, false));
        assertNull(PanelTesting.find(off, "edit-board"), "no edit button while the page editor is off");
    }

    @Test void givenEditABoard_whenClicked_thenTheSavedBoardsOpen() throws Exception {
        BoardsPlugin plugin = plugin();
        Player admin = admin();
        var registered = register(plugin, true, true);
        PanelAction action = action(admin, null);
        doAnswer(call -> { call.<java.util.function.Consumer<Player>>getArgument(0).accept(admin); return null; }).when(action).closeAndThen(any());
        assertTrue(registered.panel().boards(action).success());
        verify(plugin).picker(admin, "", 0);
    }

    @Test void givenEveryLanguage_whenButtonsAreLabelled_thenScreenTileLabelsFitFourteenCharacters() throws Exception {
        Lang lang = BoardEditorPanelTest.lang();
        for (String code : List.of("en", "de", "fr", "es", "nl", "pl", "id", "ja", "ko", "tr", "vi", "el", "it", "pt_br", "ru", "zh_cn"))
            for (String key : List.of("new-board.title", "new-board.pick")) {
                String label = lang.plain(code, key);
                assertFalse(label.equals(key) || label.isBlank(), code + " " + key);
                assertTrue(label.codePointCount(0, label.length()) <= 14, code + " " + key + ": " + label);
            }
    }

    @Test void givenSessionValues_whenFormRead_thenDefaultsAndLimitsApply() {
        assertEquals(new NewBoardPanel.Form("", 2, 2), NewBoardPanel.Form.of(null));
        var session = new NewBoardPanel.MapSession();
        assertEquals(new NewBoardPanel.Form("", 2, 2), NewBoardPanel.Form.of(session));
        new NewBoardPanel.Form("Lobby ", 40, 0).into(session);
        var form = NewBoardPanel.Form.of(session);
        assertEquals(16, form.width());
        assertEquals(1, form.height());
        assertEquals("lobby", form.id());
    }

    @Test void givenScreenChanges_whenSet_thenSessionKeepsThemAndBadSizesAreRefused() throws Exception {
        BoardsPlugin plugin = plugin(); Player admin = admin();
        NewBoardPanel panel = register(plugin, true, true).panel();
        var session = new NewBoardPanel.MapSession();
        PanelAction action = action(admin, session);
        assertTrue(panel.set(action, NewBoardPanel.KEY_NAME, " spawn ").success());
        assertTrue(panel.set(action, NewBoardPanel.KEY_WIDTH, 5.0).success());
        assertTrue(panel.set(action, NewBoardPanel.KEY_HEIGHT, 3.0).success());
        assertEquals(new NewBoardPanel.Form("spawn", 5, 3), NewBoardPanel.Form.of(session));
        verify(action, times(3)).refresh();
        for (Object bad : new Object[]{1.5, 0.0, 17.0, "x", Double.NaN})
            assertFalse(panel.set(action, NewBoardPanel.KEY_WIDTH, bad).success(), String.valueOf(bad));
        assertEquals(5, NewBoardPanel.Form.of(session).width());
        when(admin.hasPermission(NewBoardPanel.PERMISSION)).thenReturn(false);
        assertFalse(panel.set(action, NewBoardPanel.KEY_WIDTH, 6.0).success());
    }

    @Test void givenTakenName_whenChooseWall_thenTheFormAnswersBeforeAnyPick() throws Exception {
        BoardsPlugin plugin = plugin(); Player admin = admin();
        when(plugin.newBoardProblem("lobby", 2, 2)).thenReturn(new Outcome("exists", "name", "lobby"));
        NewBoardPanel panel = register(plugin, true, true).panel();
        var session = new NewBoardPanel.MapSession();
        new NewBoardPanel.Form("lobby", 2, 2).into(session);
        PanelAction action = action(admin, session);
        Result result = panel.pick(action);
        assertFalse(result.success());
        assertTrue(result.message().contains("lobby"), result.message());
        verify(action, never()).closeAndThen(any());
    }

    @Test void givenOldCore_whenChooseWall_thenTheMenuClosesForTheChatButton() throws Exception {
        BoardsPlugin plugin = plugin(); Player admin = admin();
        NewBoardPanel panel = register(plugin, false, false).panel();
        var session = new NewBoardPanel.MapSession();
        new NewBoardPanel.Form("lobby", 3, 2).into(session);
        PanelAction action = action(admin, session);
        assertTrue(panel.pick(action).success());
        verify(action).closeAndThen(any());
        verify(plugin).newBoardProblem("lobby", 3, 2);
    }

    @Test void givenCoreWithFallbackContext_whenRegistered_thenTheChestGetsThePanelSession() throws Exception {
        BoardsPlugin plugin = plugin(); Player admin = admin();
        var withContext = register(plugin, true, true);
        assertNotNull(withContext.spec().contextFallback());
        assertTrue(withContext.spec().access().test(admin));
        var old = register(plugin, false, false);
        assertNull(old.spec().contextFallback());
        assertNotNull(old.spec().fallback());
        when(admin.hasPermission(NewBoardPanel.PERMISSION)).thenReturn(false);
        assertFalse(old.spec().access().test(admin));
    }

    @Test void givenNorthWall_whenOutlined_thenTheBoxCoversTheFrameCellsInFrontOfTheWall() {
        // wall block 0 64 0, frames face north (-z); the viewer's right is -x; tile (0,0) is the cell in front
        var face = new Picked.Face(UUID.randomUUID(), new BlockPosition(0, 64, 0), BlockFace.NORTH, "stone");
        WorldPick.Box box = NewBoardPick.outline(face, 3, 2);
        assertEquals(-2, box.min().x()); assertEquals(63, box.min().y()); assertEquals(-1, box.min().z());
        assertEquals(1, box.max().x()); assertEquals(65, box.max().y()); assertEquals(0, box.max().z());
        var east = NewBoardPick.outline(new Picked.Face(UUID.randomUUID(), new BlockPosition(10, 70, 5), BlockFace.EAST, "stone"), 1, 1);
        assertEquals(11, east.min().x()); assertEquals(70, east.min().y()); assertEquals(5, east.min().z());
        assertEquals(12, east.max().x()); assertEquals(71, east.max().y()); assertEquals(6, east.max().z());
    }

    @Test void givenOlderCore_whenPluginClassesLoad_thenOnlyTheHolderNamesCore071Types() throws Exception {
        for (Class<?> type : List.of(NewBoardPanel.class, NewBoardPanel.Form.class, NewBoardPanel.MapSession.class, BoardsPlugin.class,
                BoardEditor.class, BoardEditorPanel.class)) {
            String constants = classFile(type);
            for (String newer : List.of("vystorm_core/picker/", "vystorm_core/panel/FallbackContext"))
                assertFalse(constants.contains(newer), type.getSimpleName() + " names " + newer);
        }
        assertTrue(classFile(NewBoardPick.class).contains("vystorm_core/picker/WorldPick"));
    }

    private static String classFile(Class<?> type) throws Exception {
        String name = type.getName().substring(type.getPackageName().length() + 1) + ".class";
        try (InputStream in = type.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        }
    }
}
