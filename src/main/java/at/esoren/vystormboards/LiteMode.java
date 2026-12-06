package at.esoren.vystormboards;

import java.util.HashSet;
import java.util.Set;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;
import org.bukkit.map.MinecraftFont;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

final class LiteMode implements Listener {
    static final String MESSAGE = "Running in Lite mode. Install Vystorm Core for menus, settings and more: https://www.spigotmc.org/resources/vystorm-core.139848/";
    private static final NamespacedKey MARKER = new NamespacedKey("vystormboards", "lite_board");
    private final Plugin plugin;
    private final Set<MapView> views = new HashSet<>();
    private final OnlineBoard renderer;
    private final LiteSavedBoards saved;

    LiteMode(Plugin plugin) {
        this.plugin = plugin;
        renderer = new OnlineBoard(plugin.getServer());
        saved = new LiteSavedBoards(plugin);
    }

    void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        saved.load();
        for (World world : plugin.getServer().getWorlds()) {
            for (ItemFrame frame : world.getEntitiesByClass(ItemFrame.class)) restore(frame.getItem());
        }
        plugin.getLogger().info(MESSAGE);
    }

    void disable() {
        saved.close();
        for (MapView view : views) view.removeRenderer(renderer);
        views.clear();
    }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        if (event.getPlayer().isOp()) event.getPlayer().sendMessage(MESSAGE);
    }

    @EventHandler public void onEntitiesLoad(EntitiesLoadEvent event) {
        saved.restore(event.getChunk());
        for (Entity entity : event.getEntities()) {
            if (entity instanceof ItemFrame frame) restore(frame.getItem());
        }
    }

    @EventHandler public void onMapInitialize(org.bukkit.event.server.MapInitializeEvent event) {
        saved.attach(event.getMap());
    }

    private void restore(ItemStack item) {
        if (item.getType() == Material.FILLED_MAP && item.getItemMeta() instanceof MapMeta meta
                && meta.getPersistentDataContainer().has(MARKER, PersistentDataType.BYTE)) {
            MapView view = meta.getMapView();
            if (view != null) attach(view);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFrameUse(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof ItemFrame frame) || !frame.getItem().getType().isAir()) return;
        Player player = event.getPlayer();
        ItemStack held = player.getInventory().getItem(event.getHand());
        if (held.getType() == Material.FILLED_MAP) {
            restore(held);
            return;
        }
        if (event.getHand() != EquipmentSlot.HAND || held.getType() != Material.MAP || !player.isSneaking()
                || !player.hasPermission("vystormboards.admin")) return;
        MapView view = plugin.getServer().createMap(frame.getWorld());
        ItemStack board = new ItemStack(Material.FILLED_MAP);
        MapMeta meta = (MapMeta) board.getItemMeta();
        meta.setMapView(view);
        meta.getPersistentDataContainer().set(MARKER, PersistentDataType.BYTE, (byte) 1);
        board.setItemMeta(meta);
        attach(view);
        event.setCancelled(true);
        frame.setItem(board);
        if (player.getGameMode() != GameMode.CREATIVE) {
            held.setAmount(held.getAmount() - 1);
            player.getInventory().setItemInMainHand(held);
        }
    }

    private void attach(MapView view) {
        if (!views.add(view)) return;
        for (MapRenderer existing : view.getRenderers()) view.removeRenderer(existing);
        view.addRenderer(renderer);
    }

    static final class OnlineBoard extends MapRenderer {
        private final java.util.Map<MapCanvas, Integer> lastCount = new java.util.WeakHashMap<>();
        private final Server server;
        OnlineBoard(Server server) { this.server = server; }

        @Override public void render(MapView view, MapCanvas canvas, Player viewer) {
            int online = server.getOnlinePlayers().size();
            Integer previous = lastCount.put(canvas, online);
            if (previous != null && previous == online) return;
            String count = "Online: " + online;
            // Clear the previous digits when the count gets shorter.
            for (int y = 64; y < 64 + MinecraftFont.Font.getHeight(); y++) {
                for (int x = 8; x < 128; x++) canvas.setPixel(x, y, (byte) 0);
            }
            canvas.drawText(8, 48, MinecraftFont.Font, "Server board");
            canvas.drawText(8, 64, MinecraftFont.Font, count);
        }
    }
}
