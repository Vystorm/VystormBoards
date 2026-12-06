package at.esoren.vystormboards;

import java.util.List;
import java.util.logging.Logger;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapView;
import org.bukkit.map.MinecraftFont;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LiteModeTest {
    @Test void enablesWithoutCoreAndOnlyNotifiesOperatorsOnJoin() throws Exception {
        assertThrows(ClassNotFoundException.class, () -> Class.forName("Vystorm.vystorm_core.CoreApi"));
        BoardsBootstrap main = mock(BoardsBootstrap.class, CALLS_REAL_METHODS);
        Server server = mock(Server.class);
        PluginManager plugins = mock(PluginManager.class);
        doReturn(server).when(main).getServer();
        when(server.getPluginManager()).thenReturn(plugins);
        Logger log = mock(Logger.class);
        doReturn(log).when(main).getLogger();
        main.onEnable();
        var listener = ArgumentCaptor.forClass(LiteMode.class);
        verify(plugins).registerEvents(listener.capture(), same(main));
        verify(log).info(LiteMode.MESSAGE);
        Player player = mock(Player.class);
        PlayerJoinEvent join = mock(PlayerJoinEvent.class);
        when(join.getPlayer()).thenReturn(player);
        listener.getValue().onJoin(join);
        verify(player, never()).sendMessage(anyString());
        when(player.isOp()).thenReturn(true);
        listener.getValue().onJoin(join);
        verify(player).sendMessage(LiteMode.MESSAGE);
        main.onDisable();
    }

    @Test void requiresAnEnabledCoreAtLeast065() {
        Plugin core = mock(Plugin.class);
        assertFalse(BoardsBootstrap.supported(core));
        assertFalse(BoardsBootstrap.supported(null));
        assertFalse(BoardsBootstrap.supportedVersion("0.64.99"));
        assertTrue(BoardsBootstrap.supportedVersion("0.65.0"));
        assertTrue(BoardsBootstrap.supportedVersion("0.100.0"));
        assertFalse(BoardsBootstrap.supportedVersion("unknown"));
    }

    @Test void boardRedrawsTheOnlineCountWhenPlayersJoin() {
        Server server = mock(Server.class);
        doReturn(List.of()).doReturn(List.of(mock(Player.class))).when(server).getOnlinePlayers();
        var renderer = new LiteMode.OnlineBoard(server);
        MapCanvas canvas = mock(MapCanvas.class);
        MapView view = mock(MapView.class);
        renderer.render(view, canvas, null);
        renderer.render(view, canvas, null);
        verify(canvas).drawText(anyInt(), anyInt(), same(MinecraftFont.Font), eq("Online: 0"));
        verify(canvas).drawText(anyInt(), anyInt(), same(MinecraftFont.Font), eq("Online: 1"));
    }
}
