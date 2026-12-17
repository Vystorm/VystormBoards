package at.esoren.vystormboards;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.compat.dialog.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;
import java.awt.image.BufferedImage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.MapInitializeEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.*;

/** Detached page editor. Preview maps are owner-only and never replace inventory contents or alter a live board. */
final class BoardEditor implements Listener {
    static final class Session {
        private final BoardDraft draft;
        private long started;
        private long revision;
        Session(BoardDraft draft, long started) { this.draft = draft; this.started = started; }
        BoardDraft draft() { return draft; }
        long started() { return started; }
        long revision() { return revision; }
        /** One more edit: panels opened before it see a stale revision. */
        void touch() { revision++; }
    }
    /** Keeps optional Core panel types out of the legacy editor's signatures. */
    interface PanelView {
        boolean open(Player player, int page);
        void forget(UUID player);
        void close();
    }
    private PanelView panel;
    private final BoardsPlugin plugin;
    private final API core;
    private final Path file, previewFile;
    // editors work on their own threads on Folia: concurrent maps (reservations keep their order under a lock)
    private final Map<UUID, Session> sessions = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, BoardDraft> checkpoints = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Integer> previewIds = java.util.Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<Integer, Preview> previews = new java.util.concurrent.ConcurrentHashMap<>();
    private static final NamespacedKey ISSUED = new NamespacedKey("vystormboards", "issued_preview");
    private boolean previewReadOnly;
    private final EditorChest chest;
    BoardEditor(BoardsPlugin plugin, API core, Path file) {
        this.plugin = plugin; this.core = core; this.chest = new EditorChest(this, plugin, core); this.file = file; this.previewFile = file.resolveSibling("editor-previews.yml");
        if (Files.exists(previewFile)) try {
            YamlConfiguration y = new YamlConfiguration(); y.load(previewFile.toFile());
            var ids = y.getConfigurationSection("maps"); if (ids == null) throw new IllegalArgumentException("missing maps");
            for (String key : ids.getKeys(false)) { int id = ids.getInt(key, -1); if (id < 0 || previewIds.containsValue(id)) throw new IllegalArgumentException("invalid map"); previewIds.put(UUID.fromString(key), id); }
            if (previewIds.size() > 256) throw new IllegalArgumentException("too many preview maps");
            previewIds.forEach((owner, id) -> attach(Bukkit.getMap(id), owner));
        } catch (Exception failure) { previewIds.clear(); previewReadOnly = true; plugin.getLogger().warning("Preview map data retained; previews disabled: " + failure.getMessage()); }
    }
    private boolean allowed(Player p) { return p.isOnline() && p.hasPermission("vystormboards.admin"); }
    Session session(Player p) {
        Session s = sessions.get(p.getUniqueId());
        if (!allowed(p) || s == null) return null;
        long now = System.currentTimeMillis();
        if (now - s.started() > 30 * 60_000L) {
            checkpoint(p);
            return null;
        }
        s.started = now;
        return s;
    }
    void registerPanel() {
        try {
            panel = BoardEditorPanel.register(plugin, core.gui().panels(), this);
        } catch (RuntimeException failure) {
            plugin.getLogger().fine("Board panel unavailable; using chest editor: " + failure);
        }
    }
    boolean current(Player p, Session expected, long revision) {
        return expected != null && plugin.isEnabled() && session(p) == expected && expected.revision == revision;
    }
    boolean change(Player p, Session expected, long revision, String operation, int page, int element, Object value) {
        if (!current(p, expected, revision)) return false;
        BoardDraft draft = expected.draft();
        if (page < 0 || page >= draft.count()) return false;
        boolean changed;
        try {
            changed = switch (operation) {
                case "add-page" -> draft.addPage(-1);
                case "duplicate" -> draft.addPage(page);
                case "earlier" -> draft.movePage(page, page - 1);
                case "later" -> draft.movePage(page, page + 1);
                case "remove-page" -> draft.removePage(page);
                case "remove-element" -> draft.removeElement(page, element);
                case "text" -> element >= 0 && draft.text(page, element, (String) value);
                case "add-text" -> draft.text(page, -1, (String) value);
                case "interval" -> {
                    double seconds = ((Number) value).doubleValue();
                    if (!Double.isFinite(seconds) || seconds != Math.rint(seconds)) yield false;
                    draft.interval((int) seconds); yield true;
                }
                default -> false;
            };
        } catch (IllegalArgumentException invalid) { return false; }
        if (changed) expected.revision++;
        return changed;
    }
    void handoff(Player p, Session expected, long revision, String operation, int page) {
        if (!current(p, expected, revision)) return;
        switch (operation) {
            case "save" -> apply(p, expected);
            case "preview" -> { if (page >= 0 && page < expected.draft().count()) preview(p, expected.draft(), page); }
            case "discard" -> { sessions.remove(p.getUniqueId()); clearPreview(p.getUniqueId()); if (panel != null) panel.forget(p.getUniqueId()); }
            default -> { }
        }
    }
    void open(Player p, String name) {
        if (!allowed(p)) return;
        session(p);
        BoardDraft saved = checkpoints.remove(p.getUniqueId());
        if (saved != null) sessions.put(p.getUniqueId(), new Session(saved, System.currentTimeMillis()));
        if (name == null) { if (session(p) != null) pages(p); else plugin.lang().send(p, "editor.usage"); return; }
        Session previous = session(p);
        if (previous != null && previous.draft().changed()) {
            if (previous.draft().name.equalsIgnoreCase(name)) { previous.revision++; pages(p); return; }
            long revision = previous.revision();
            java.util.function.Predicate<Player> valid = who -> current(who, previous, revision);
            plugin.choices(p, Component.text(previous.draft().name), List.of(DialogBody.plainMessage(
                    plugin.lang().component(p, "qol.switch-board", "current", previous.draft().name, "next", name))),
                    List.of(plugin.choice(plugin.lang().component(p, "qol.resume"), () -> pages(p)),
                            plugin.choice(plugin.lang().component(p, "editor.save"), () -> {
                                if (valid.test(p) && apply(p, previous)) plugin.edit(p, name);
                            }),
                            plugin.choice(plugin.lang().component(p, "editor.discard"), () -> {
                                if (valid.test(p)) start(p, name);
                            })), valid, () -> pages(p));
            return;
        }
        start(p, name);
    }

    private void start(Player p, String name) {
        try {
            BoardDraft draft = new BoardDraft(name, Files.readString(file, StandardCharsets.UTF_8));
            if (panel != null) panel.forget(p.getUniqueId());
            clearPreview(p.getUniqueId());
            sessions.put(p.getUniqueId(), new Session(draft, System.currentTimeMillis()));
            if (draft.count() > 32) plugin.lang().send(p, "editor-large", "page", draft.name, "count", draft.count(), "limit", 45);
            pages(p);
        } catch (Exception failure) { plugin.lang().send(p, "editor.unavailable"); }
    }
    void prompt(Player p, int index, String key, String initial, Consumer<String> callback) {
        Session expected = session(p);
        if (expected == null) return;
        long revision = expected.revision();
        p.closeInventory();
        plugin.input(p, "editor.title", "editor." + key, initial, index == -1 ? 4 : 240, callback,
                () -> { if (current(p, expected, revision)) openChest(p, index); },
                who -> current(who, expected, revision));
    }
    void pages(Player p) {
        if (!openPanel(p, -1)) openChest(p, -1);
    }
    void page(Player p, int index) {
        if (index == -2 || !openPanel(p, index)) openChest(p, index);
    }
    private boolean openPanel(Player p, int index) {
        Session session = session(p);
        if (session == null) return false;
        BoardDraft draft = session.draft();
        if (draft.count() > 32 || java.util.stream.IntStream.range(0, draft.count()).anyMatch(i -> draft.elements(i).size() > 45)) return false;
        if (panel != null) try { return panel.open(p, index); }
        catch (RuntimeException failure) { plugin.getLogger().fine("Board panel failed; using chest editor: " + failure); }
        return false;
    }
    /** The chest editor for a page ({@code -1} = page list, {@code -2} = fixed elements); used where Core's panel is missing or fails. */
    void openChest(Player p, int index) { chest.open(p, index); }
    @EventHandler public void click(InventoryClickEvent event) { chest.click(event); }
    @EventHandler public void drag(InventoryDragEvent event) { chest.drag(event); }
    void moveText(Player p, Session session, int page, int element) {
        long revision = session.revision();
        if (!current(p, session, revision)) return;
        var item = session.draft().elements(page).get(element);
        var inputs = List.of("x", "y").stream().map(axis -> DialogInput.text(axis, Component.text(axis))
                .initial(Objects.toString(item.getOrDefault(axis, 0))).maxLength(4).build()).toList();
        var submit = new DialogButton(plugin.lang().component(p, "new-board.apply"), (who, response) -> {
            if (!current(who, session, revision)) return;
            try {
                if (session.draft().moveText(page, element, Integer.parseInt(response.getText("x")), Integer.parseInt(response.getText("y")))) session.revision++;
                else plugin.lang().send(who, "editor.invalid");
            } catch (NumberFormatException invalid) { plugin.lang().send(who, "editor.invalid"); }
            page(who, page);
        });
        core.dialogs().open(plugin.owner(), p, new DialogRequest(Component.text("X / Y"), List.of(), new ArrayList<>(inputs),
                List.of(submit), who -> current(who, session, revision), () -> page(p, page)));
    }

    void area(Player p, Session session, int page, String preset) {
        long revision = session.revision();
        if (!current(p, session, revision)) return;
        String example = switch (preset) { case "vote" -> "poll:yes"; case "guestbook" -> "welcome"; default -> "next"; };
        var inputs = new ArrayList<DialogInput>();
        String[] keys = {"target", "x", "y", "width", "height"};
        String[] defaults = {example, "0", "0", "48", "20"};
        for (int i = 0; i < keys.length; i++) inputs.add(DialogInput.text(keys[i], plugin.lang().component(p, "qol." + keys[i]))
                .initial(defaults[i]).maxLength(i == 0 ? 65 : 4).build());
        var submit = new DialogButton(plugin.lang().component(p, "new-board.apply"), (who, response) -> {
            if (!current(who, session, revision)) return;
            boolean ok = false;
            try {
                ok = session.draft().area(page, preset, Objects.toString(response.getText("target"), "").strip().toLowerCase(Locale.ROOT),
                        Integer.parseInt(response.getText("x")), Integer.parseInt(response.getText("y")),
                        Integer.parseInt(response.getText("width")), Integer.parseInt(response.getText("height")));
            } catch (NumberFormatException invalid) { /* report below */ }
            if (ok) session.revision++; else plugin.lang().send(who, "editor.invalid");
            page(who, page);
        });
        core.dialogs().open(plugin.owner(), p, new DialogRequest(plugin.lang().component(p, "qol." + preset), List.of(), inputs,
                List.of(submit), who -> current(who, session, revision), () -> page(p, page)));
    }

    void save(Player p) {
        Session expected = session(p); if (expected == null) return;
        long revision = expected.revision();
        p.closeInventory();
        plugin.choices(p, plugin.lang().component(p, "editor.save"), List.of(DialogBody.plainMessage(plugin.lang().component(p, "editor.confirm"))),
                List.of(plugin.choice(plugin.lang().component(p, "editor.save"), () -> handoff(p, expected, revision, "save", -1))),
                who -> current(who, expected, revision), () -> { if (current(p, expected, revision)) chest.open(p, -1); });
    }
    private boolean apply(Player p, Session expected) {
        if (session(p) != expected) return false;
        BoardDraft.Save result = expected.draft().save(core.data().files(), file);
        plugin.lang().send(p, "editor.save-" + result.name().toLowerCase(Locale.ROOT));
        if (result == BoardDraft.Save.SAVED) {
            sessions.remove(p.getUniqueId()); clearPreview(p.getUniqueId());
            if (panel != null) panel.forget(p.getUniqueId());
            plugin.reload(p);
            return true;
        }
        return false;
    }
    void preview(Player p, BoardDraft draft, int page) {
        preview(p, draft, page, -1);
    }

    void inspect(Player player, String name, int page, int tile) {
        Session s = session(player);
        if (s == null || !s.draft().name.equalsIgnoreCase(name) || page < 0 || page >= s.draft().count()) return;
        Board b = s.draft().board();
        if (tile < -1 || tile >= b.width * b.height) return;
        preview(player, s.draft(), page, tile);
    }

    private void preview(Player p, BoardDraft draft, int page, int tile) {
        Session active = session(p);
        if (previewReadOnly || active == null || active.draft() != draft) return;
        Integer id = previewIds.get(p.getUniqueId());
        boolean hasCopy = id != null && Arrays.stream(p.getInventory().getContents()).filter(Objects::nonNull).anyMatch(i -> i.getItemMeta() instanceof MapMeta m && m.hasMapView() && m.getMapView() != null && m.getMapView().getId() == id);
        if (!hasCopy && p.getInventory().firstEmpty() < 0) { plugin.lang().send(p, "editor.inventory-full"); return; }
        try {
            int mapId;
            if (id == null) {
                UUID retired = null;
                if (previewIds.size() >= 256) {
                    retired = inactiveReservation(System.currentTimeMillis());
                    if (retired == null) { plugin.lang().send(p, "preview-capacity"); return; }
                }
                // previews is a ConcurrentHashMap (Folia): never look it up or remove from it with a null id
                Integer retiredId = retired == null ? null : previewIds.get(retired);
                MapView map = retiredId == null ? null : Bukkit.getMap(retiredId);
                if (map == null) map = Bukkit.createMap(p.getWorld());
                mapId = map.getId();
                var reservations = reservations();
                reservations.remove(retired);
                reservations.put(p.getUniqueId(), mapId);
                YamlConfiguration y = new YamlConfiguration();
                reservations.forEach((owner, saved) -> y.set("maps." + owner, saved));
                core.data().files().write(previewFile, y);
                if (retired != null) {
                    clearPreview(retired);
                    Integer oldId = previewIds.remove(retired);
                    Preview old = oldId == null ? null : previews.remove(oldId);
                    if (old != null) map.removeRenderer(old);
                }
                previewIds.put(p.getUniqueId(), mapId);
                attach(map, p.getUniqueId());
            } else { mapId = id; attach(Bukkit.getMap(mapId), p.getUniqueId()); }
            Preview display = previews.get(mapId); if (display == null) throw new IllegalStateException("preview map unavailable");
            Board b = draft.board(); int[] rgb = plugin.editorPixels(b, p, page);
            display.show(tile < 0 ? PreviewImages.previewImage(b, rgb, page) : PreviewImages.tileImage(b, rgb, tile));
            long revision = display.version;
            BoardThreads.laterFor(plugin, p, 2400L, () -> {
                if (display.version == revision && previews.get(mapId) == display) clearPreview(p.getUniqueId());
            });
            if (!hasCopy) {
                ItemStack item = chest.item(p, Material.FILLED_MAP, "preview-item"); MapMeta meta = (MapMeta) item.getItemMeta(); meta.setMapView(Bukkit.getMap(mapId));
                meta.getPersistentDataContainer().set(ISSUED, org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
                item.setItemMeta(meta);
                if (!p.getInventory().addItem(item).isEmpty()) throw new IllegalStateException("inventory changed");
            }
            p.closeInventory(); p.sendMap(Bukkit.getMap(mapId)); plugin.lang().send(p, "editor.preview-ready");
            if (b.width * b.height > 1) {
                String cmd = "/boards edit " + draft.name + " " + (page + 1) + " ";
                Component controls = Component.empty();
                if (tile > 0) controls = controls.append(tileButton("←", cmd, tile - 1));
                if (tile >= 0) controls = controls.append(Component.text(" " + (tile % b.width + 1) + " × " + (tile / b.width + 1) + " "));
                if (tile + 1 < b.width * b.height) controls = controls.append(tileButton(tile < 0 ? "1:1" : "→", cmd, tile + 1));
                core.compat().platform().sendMessage(p, controls);
            }
        } catch (Exception failure) { plugin.getLogger().warning("Board preview failed: " + failure.getMessage()); plugin.lang().send(p, "editor.unavailable"); }
    }
    /** A copy of the reserved preview maps in reservation order, taken under the map's lock (Folia: other threads change it). */
    LinkedHashMap<UUID, Integer> reservations() {
        synchronized (previewIds) { return new LinkedHashMap<>(previewIds); }
    }
    UUID inactiveReservation(long now) {
        for (var entry : reservations().entrySet()) {
            Preview preview = previews.get(entry.getValue());
            if (preview == null || preview.image == null || preview.expires <= now) return entry.getKey();
        }
        return null;
    }

    private static Component tileButton(String label, String command, int tile) {
        return Component.text("[" + label + "]").clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand(command + (tile + 1)));
    }

    private void attach(MapView view, UUID owner) {
        if (view == null || previews.containsKey(view.getId())) return;
        for (MapRenderer renderer : new ArrayList<>(view.getRenderers())) view.removeRenderer(renderer);
        Preview renderer = new Preview(owner); previews.put(view.getId(), renderer); view.addRenderer(renderer);
    }
    /** The preview of {@code owner}'s reserved map, null when he has none (previews is concurrent: no null key). */
    private Preview previewOf(UUID owner) {
        Integer id = previewIds.get(owner);
        return id == null ? null : previews.get(id);
    }
    private void clearPreview(UUID owner) {
        Integer id = previewIds.get(owner);
        if (id == null) return;
        Player player = Bukkit.getPlayer(owner);
        // the issued map leaves the inventory only on the player's own thread (Folia); it stays dead without its preview
        if (player != null && BoardThreads.owns(plugin, player)) {
            if (issued(player.getItemOnCursor())) player.setItemOnCursor(null);
            var inventory = player.getInventory();
            for (int slot = 0; slot < inventory.getSize(); slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (issued(stack)) inventory.setItem(slot, null);
            }
        }
        Preview preview = previews.get(id);
        if (preview != null && preview.image != null) preview.show(null);
    }
    static boolean issued(ItemStack item) {
        return item != null && item.getType() == Material.FILLED_MAP && item.getItemMeta() instanceof MapMeta meta
                && meta.getPersistentDataContainer().has(ISSUED, org.bukkit.persistence.PersistentDataType.BYTE);
    }

    void previewEvents(Vystorm.vystorm_core._coreMethods.eventRegulator.EventStages stages) {
        var stage = Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.PROTECT;
        stages.handle(plugin.owner(), InventoryOpenEvent.class, stage, event -> {
            if (event.getPlayer() instanceof Player p) {
                Preview preview = previewOf(p.getUniqueId());
                if (preview != null && preview.image != null) clearPreview(p.getUniqueId());
            }
        });
        stages.handle(plugin.owner(), org.bukkit.event.player.PlayerDropItemEvent.class, stage, event -> {
            if (issued(event.getItemDrop().getItemStack())) event.getItemDrop().remove();
        });
        stages.handle(plugin.owner(), org.bukkit.event.entity.PlayerDeathEvent.class, stage,
                event -> event.getDrops().removeIf(BoardEditor::issued));
        stages.handle(plugin.owner(), org.bukkit.event.player.PlayerInteractEntityEvent.class, stage, event -> {
            if (issued(event.getPlayer().getInventory().getItem(event.getHand()))) event.setCancelled(true);
        });
        stages.handle(plugin.owner(), org.bukkit.event.player.PlayerInteractEvent.class, stage, event -> {
            if (event.getClickedBlock() != null && issued(event.getItem())) event.setUseItemInHand(org.bukkit.event.Event.Result.DENY);
        });
    }

    /** Editor switched off (page-editor.enabled): open drafts and previews end; boards.yml and saved map ids stay. */
    void endSessions() {
        checkpoints.clear();
        BoardThreads.eachPlayer(plugin, player -> {
            if (core.compat().inventory().top(player.getOpenInventory()).getHolder() instanceof EditorChest.Holder) player.closeInventory();
        });
        for (UUID owner : List.copyOf(sessions.keySet())) {
            Player online = Bukkit.getPlayer(owner);
            if (online == null || !BoardThreads.onThread(plugin, online, () -> clearPreview(owner))) clearPreview(owner);
            if (panel != null) panel.forget(owner);
        }
        sessions.clear();
    }
    void close() {
        if (panel != null) { panel.close(); panel = null; }
        BoardThreads.eachPlayer(plugin, player -> {
            if (core.compat().inventory().top(player.getOpenInventory()).getHolder() instanceof EditorChest.Holder) player.closeInventory();
        });
        List.copyOf(reservations().keySet()).forEach(this::clearPreview);
        sessions.clear(); previews.forEach((id, renderer) -> { MapView view = Bukkit.getMap(id); if (view != null) view.removeRenderer(renderer); }); previews.clear();
    }
    @EventHandler public void initialized(MapInitializeEvent e) { previewIds.forEach((owner, id) -> { if (id == e.getMap().getId()) attach(e.getMap(), owner); }); }
    boolean resumable(Player player) { return session(player) != null || checkpoints.containsKey(player.getUniqueId()); }

    private void checkpoint(Player player) {
        Session old = sessions.remove(player.getUniqueId());
        if (old != null && old.draft().changed()) checkpoints.put(player.getUniqueId(), old.draft());
    }

    @EventHandler public void quit(PlayerQuitEvent e) { if (panel != null) panel.forget(e.getPlayer().getUniqueId()); checkpoint(e.getPlayer()); clearPreview(e.getPlayer().getUniqueId()); previews.values().forEach(p -> p.sent.remove(e.getPlayer().getUniqueId())); }
    static final class Preview extends MapRenderer {
        final UUID owner; final Map<UUID, Long> sent = new HashMap<>(); BufferedImage image; long expires, version = 1;
        Preview(UUID owner) { super(true); this.owner = owner; }
        void show(BufferedImage image) { this.image = image; expires = System.currentTimeMillis() + 120_000; version++; }
        @Override public void render(MapView view, MapCanvas canvas, Player player) {
            boolean visible = image != null && player.getUniqueId().equals(owner) && player.hasPermission("vystormboards.admin") && System.currentTimeMillis() < expires;
            long state = visible ? version : 0; if (Objects.equals(sent.get(player.getUniqueId()), state)) return;
            if (visible) canvas.drawImage(0, 0, image); else canvas.drawImage(0, 0, new BufferedImage(128, 128, BufferedImage.TYPE_INT_RGB));
            sent.put(player.getUniqueId(), state);
        }
    }
}
