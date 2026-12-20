package at.esoren.vystormboards;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core._uiMethods.autoGui.GuiCallbacks;
import Vystorm.vystorm_core.panel.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * "New board" (1.22.0): the menu path of {@code /boards create NAME WIDTH HEIGHT}. A form with the name, the width and
 * the height, then the wall: with Core's world pick ({@code world-pick}, 0.71.0) the admin left-clicks the wall block
 * that becomes the top-left corner while an outline shows the board's size; without it the menu closes and a chat
 * button runs the command on the wall the admin looks at, as typing it does. The values live in the panel session (the
 * chest fallback writes into the same session), so a pick comes back to the form with them. New Core types stay in
 * {@link NewBoardPick}, which is only reached after {@code CoreApi.has("world-pick")}.
 */
final class NewBoardPanel {
    static final String NAME = "new-board";
    static final String PERMISSION = "vystormboards.admin";
    /** Session keys; the chest fallback uses the same ones. */
    static final String KEY_NAME = "name", KEY_WIDTH = "width", KEY_HEIGHT = "height";
    static final int MIN = 1, MAX = 16, DEFAULT_WIDTH = 2, DEFAULT_HEIGHT = 2;
    /** Chest slots (27). */
    static final int SLOT_STATUS = 4, SLOT_NAME = 10, SLOT_WIDTH = 12, SLOT_HEIGHT = 14, SLOT_PICK = 16, SLOT_HINT = 22;

    /** What the form holds; read from a panel session, missing values take the defaults. */
    record Form(String name, int width, int height) {
        static Form of(PanelSession session) {
            if (session == null) return new Form("", DEFAULT_WIDTH, DEFAULT_HEIGHT);
            Object name = session.get(KEY_NAME), width = session.get(KEY_WIDTH), height = session.get(KEY_HEIGHT);
            return new Form(name == null ? "" : name.toString(), size(width, DEFAULT_WIDTH), size(height, DEFAULT_HEIGHT));
        }
        private static int size(Object value, int fallback) {
            return value instanceof Number n ? Math.clamp(n.intValue(), MIN, MAX) : fallback;
        }
        /** The name as the command stores it. */
        String id() { return name.strip().toLowerCase(Locale.ROOT); }
        void into(PanelSession session) {
            session.put(KEY_NAME, name); session.put(KEY_WIDTH, width); session.put(KEY_HEIGHT, height);
        }
    }

    /** What the buttons do; separate so tests can render without a server. */
    interface Actions {
        Result set(PanelAction action, String key, Object value);
        Result pick(PanelAction action);
        /** "Edit a board" (1.27.0): the list of saved boards. */
        default Result boards(PanelAction action) { return Result.ok(); }
    }

    private final BoardsPlugin plugin;
    private final API core;
    private final Panels panels;
    /** Core 0.71.0 world pick present (asked once at start; a Core update needs a restart anyway). */
    private final boolean worldPick;

    private NewBoardPanel(BoardsPlugin plugin, API core, Panels panels, boolean worldPick) {
        this.plugin = plugin; this.core = core; this.panels = panels; this.worldPick = worldPick;
    }

    /** Registers the panel; the chest fallback gets the panel's session where Core offers it (0.71.0). */
    static NewBoardPanel register(BoardsPlugin plugin, API core) {
        NewBoardPanel panel = new NewBoardPanel(plugin, core, core.gui().panels().of(plugin.owner()), has("world-pick"));
        PanelSpec.Builder spec = PanelSpec.builder(plugin.lang().ref("new-board.title"))
                .dialogFallback(true)
                .access(player -> plugin.isEnabled() && player.hasPermission(PERMISSION))
                .render(panel::render);
        if (has("panel-fallback-context")) NewBoardPick.contextFallback(spec, panel);
        else spec.fallback(player -> panel.openChest(player, new MapSession(), null, null));
        panel.panels.register(NAME, spec.build());
        return panel;
    }

    static boolean has(String capability) {
        try { return CoreApi.has(capability); } catch (LinkageError | RuntimeException old) { return false; }
    }

    /** Opens the form by the normal route (screen, client mod, else the chest). False when nothing opened. */
    boolean open(Player player) {
        return panels.open(player, NAME) != PanelOpenResult.NONE;
    }

    void close() {
        BoardThreads.eachPlayer(plugin, player -> panels.close(player, NAME));
        panels.unregister(NAME);
    }

    Panel render(PanelContext ctx) {
        return panel(ctx, Form.of(ctx.session()), worldPick, new Actions() {
            @Override public Result set(PanelAction action, String key, Object value) { return NewBoardPanel.this.set(action, key, value); }
            @Override public Result pick(PanelAction action) { return NewBoardPanel.this.pick(action); }
            @Override public Result boards(PanelAction action) { return NewBoardPanel.this.boards(action); }
        }, !plugin.editorOff);
    }

    /** Pure layout used by production and PanelTesting. */
    static Panel panel(PanelContext ctx, Form form, boolean worldPick, Actions actions) {
        return panel(ctx, form, worldPick, actions, true);
    }

    /**
     * {@code edit}: the page editor is on, so "Edit a board" opens the saved boards (1.27.0; it replaces the line that
     * named the command).
     */
    static Panel panel(PanelContext ctx, Form form, boolean worldPick, Actions actions, boolean edit) {
        Panel panel = Panel.page(ctx.text("new-board.title")).subtitle(ctx.text("new-board.subtitle"))
                .icon(Ui.item(Material.ITEM_FRAME))
                .child(Ui.input(KEY_NAME, ctx.text("new-board.name")).value(form.name()).maxLength(32).submitOnEnter()
                        .onChange((a, value) -> actions.set(a, KEY_NAME, value)))
                .child(Ui.number(KEY_WIDTH, ctx.text("new-board.width")).range(MIN, MAX, 1).decimals(0).value(form.width())
                        .onChange((a, value) -> actions.set(a, KEY_WIDTH, value)))
                .child(Ui.number(KEY_HEIGHT, ctx.text("new-board.height")).range(MIN, MAX, 1).decimals(0).value(form.height())
                        .onChange((a, value) -> actions.set(a, KEY_HEIGHT, value)))
                .child(Ui.text(ctx.text(worldPick ? "new-board.pick-hint" : "new-board.look-hint")))
                .footer(Ui.button("pick").label(ctx.text("new-board.pick")).icon(Ui.item(Material.ITEM_FRAME)).primary()
                        .onClick(actions::pick));
        if (edit) panel.footer(Ui.button("edit-board").label(ctx.text("new-board.edit-board")).icon(Ui.item(Material.WRITABLE_BOOK)).ghost()
                .onClick(actions::boards));
        return panel;
    }

    /** "Edit a board": the saved boards, as {@code /boards} shows them. */
    Result boards(PanelAction action) {
        if (!allowed(action.player())) return Result.error(plugin.lang().ref("new-board.denied"));
        action.closeAndThen(next -> plugin.picker(next, "", 0));
        return Result.ok();
    }

    Result set(PanelAction action, String key, Object value) {
        if (!allowed(action.player())) return Result.error(plugin.lang().ref("new-board.denied"));
        PanelSession session = action.session();
        Form form = Form.of(session);
        Form next = switch (key) {
            case KEY_NAME -> new Form(value == null ? "" : value.toString().strip(), form.width(), form.height());
            case KEY_WIDTH, KEY_HEIGHT -> {
                if (!(value instanceof Number n) || !Double.isFinite(n.doubleValue()) || n.doubleValue() != Math.rint(n.doubleValue())
                        || n.intValue() < MIN || n.intValue() > MAX) yield null;
                yield key.equals(KEY_WIDTH) ? new Form(form.name(), n.intValue(), form.height()) : new Form(form.name(), form.width(), n.intValue());
            }
            default -> null;
        };
        if (next == null) return Result.error(plugin.lang().ref("bad-size"));
        if (session != null) next.into(session);
        action.refresh();
        return Result.ok();
    }

    /** "Choose wall" on the screen: the form is checked first, so a typo comes back at once and not after the click. */
    Result pick(PanelAction action) {
        Player player = action.player();
        if (!allowed(player)) return Result.error(plugin.lang().ref("new-board.denied"));
        Form form = Form.of(action.session());
        Outcome problem = plugin.newBoardProblem(form.id(), form.width(), form.height());
        if (problem != null) return Result.error(plugin.lang().plain(player, problem.key(), problem.values()));
        if (worldPick) return NewBoardPick.fromPanel(plugin, core, action, form);
        action.closeAndThen(next -> lookAtWall(next, form));
        return Result.ok();
    }

    /** Without Core's world pick: the command itself, run from a chat button while the admin looks at the wall. */
    void lookAtWall(Player player, Form form) {
        String command = "/boards create " + form.id() + " " + form.width() + " " + form.height();
        core.compat().platform().sendMessage(player, plugin.lang().component(player, "new-board.look-line", "size", form.width() + "x" + form.height())
                .append(Component.space())
                .append(plugin.lang().component(player, "new-board.create-here").clickEvent(ClickEvent.runCommand(command))));
    }

    private static boolean allowed(Player player) { return player != null && player.isOnline() && player.hasPermission(PERMISSION); }

    // ------------------------------------------------------------------ the chest fallback

    /**
     * The form as a 27-slot chest (Spigot, Paper 1.20.6, screens off, or for a moment in water). {@code session} is
     * the panel's session where Core hands it over, else the chest's own; {@code context} is Core's FallbackContext
     * (kept as Object so this class loads on older Cores), {@code status} a returning pick's message.
     */
    boolean openChest(Player player, PanelSession session, Object context, Result status) {
        if (!allowed(player)) return false;
        Form form = Form.of(session);
        Inventory inventory;
        try {
            inventory = core.gui().createInventory(plugin.owner(), null, player.getUniqueId(), 27, plugin.lang().plain(player, "new-board.title"), new GuiCallbacks() {
                @Override public void click(InventoryClickEvent event) {
                    event.setCancelled(true);
                    if (event.getClickedInventory() != core.compat().inventory().top(event.getView())) return;
                    int slot = event.getRawSlot();
                    boolean right = event.isRightClick();
                    // dialogs and picks open their own menus: never from inside the click event
                    BoardThreads.nextTick(plugin, player, () -> chestClick(player, session, context, slot, right));
                }
            });
        } catch (RuntimeException failure) {
            plugin.getLogger().warning("New board chest unavailable: " + failure);
            return false;
        }
        for (Map.Entry<Integer, ItemStack> item : chestItems(player, form, status).entrySet()) inventory.setItem(item.getKey(), item.getValue());
        player.openInventory(inventory);
        return true;
    }

    Map<Integer, ItemStack> chestItems(Player player, Form form, Result status) {
        Map<Integer, ItemStack> out = new HashMap<>();
        if (status != null && !status.message().isEmpty())
            out.put(SLOT_STATUS, item(status.success() ? Material.EMERALD : Material.REDSTONE, Component.text(status.message())));
        String name = form.name().isEmpty() ? plugin.lang().plain(player, "new-board.name-none") : form.name();
        out.put(SLOT_NAME, item(Material.NAME_TAG, text(player, "new-board.chest-name", "name", name), text(player, "new-board.chest-type")));
        out.put(SLOT_WIDTH, item(Material.PAPER, text(player, "new-board.chest-width", "width", form.width()), text(player, "new-board.chest-change")));
        out.put(SLOT_HEIGHT, item(Material.PAPER, text(player, "new-board.chest-height", "height", form.height()), text(player, "new-board.chest-change")));
        out.put(SLOT_PICK, item(Material.ITEM_FRAME, text(player, "new-board.pick"), text(player, worldPick ? "new-board.pick-hint" : "new-board.look-hint")));
        out.put(SLOT_HINT, item(Material.BOOK, text(player, "new-board.edit-hint")));
        return out;
    }

    /** One chest button; package-private for tests. */
    void chestClick(Player player, PanelSession session, Object context, int slot, boolean right) {
        if (!allowed(player)) return;
        Form form = Form.of(session);
        switch (slot) {
            case SLOT_NAME -> {
                player.closeInventory();
                plugin.input(player, "new-board.title", "new-board.name", form.name(), 32, text -> {
                    new Form(text.strip(), form.width(), form.height()).into(session);
                    openChest(player, session, context, null);
                }, () -> openChest(player, session, context, null), NewBoardPanel::allowed);
            }
            case SLOT_WIDTH, SLOT_HEIGHT -> {
                int step = right ? -1 : 1;
                Form next = slot == SLOT_WIDTH ? new Form(form.name(), Math.clamp(form.width() + step, MIN, MAX), form.height())
                        : new Form(form.name(), form.width(), Math.clamp(form.height() + step, MIN, MAX));
                next.into(session);
                openChest(player, session, context, null);
            }
            case SLOT_PICK -> {
                Outcome problem = plugin.newBoardProblem(form.id(), form.width(), form.height());
                if (problem != null) { openChest(player, session, context, Result.error(plugin.lang().plain(player, problem.key(), problem.values()))); return; }
                player.closeInventory();
                if (worldPick) NewBoardPick.fromChest(plugin, core, player, form, session, context, this);
                else lookAtWall(player, form);
            }
            default -> { }
        }
    }

    private Component text(Player player, String key, Object... values) {
        return plugin.lang().component(player, key, values).decoration(TextDecoration.ITALIC, false);
    }

    private ItemStack item(Material type, Component title, Component... lore) {
        var platform = core.compat().platform();
        ItemStack item = new ItemStack(type);
        platform.editMeta(item, meta -> {
            platform.displayName(meta, title.decoration(TextDecoration.ITALIC, false));
            List<Component> lines = new ArrayList<>();
            for (Component line : lore) lines.add(line.decoration(TextDecoration.ITALIC, false));
            platform.lore(meta, lines);
        });
        return item;
    }

    /** The chest's own session on a Core without FallbackContext: lives as long as the chest and its prompts. */
    static final class MapSession implements PanelSession {
        private final Map<String, Object> values = new HashMap<>();
        @Override public int id() { return 0; }
        @SuppressWarnings("unchecked") @Override public <T> T get(String key) { return (T) values.get(key); }
        @Override public void put(String key, Object value) { if (value == null) values.remove(key); else values.put(key, value); }
        @Override public void remove(String key) { values.remove(key); }
    }
}
