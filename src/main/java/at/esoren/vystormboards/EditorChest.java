package at.esoren.vystormboards;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.compat.dialog.*;
import java.util.*;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;

/**
 * The page editor as 54-slot chests: page list, one page with its elements, and their buttons. The editor uses it where
 * Core's board panel is missing or fails. Server thread only (Folia: the editing player's thread).
 */
final class EditorChest {
    private final BoardEditor editor;
    private final BoardsPlugin plugin;
    private final API core;

    EditorChest(BoardEditor editor, BoardsPlugin plugin, API core) { this.editor = editor; this.plugin = plugin; this.core = core; }

    /** Opens the page list ({@code -1}) or one page ({@code >= 0}, {@code -2} = fixed elements). */
    void open(Player p, int index) { if (index == -1) pagesChest(p); else pageChest(p, index); }
    private void pagesChest(Player p) { pagesChest(p, 0); }
    private void pagesChest(Player p, int start) {
        BoardEditor.Session s = editor.session(p); if (s == null) return; BoardDraft d = s.draft();
        Holder h = holder(p, s, plugin.lang().component(p, "editor.title"));
        for (int i = start; i < Math.min(start + 45, d.count()); i++) {
            int at = i; h.set(i - start, item(Material.PAPER, plugin.lang().component(p, "editor.page", "page", i + 1),
                    plugin.lang().component(p, "editor.elements", "count", d.elements(i).size())), who -> editor.page(who, at));
        }
        if (start > 0) h.set(46, item(Material.ARROW, Component.text("←")), who -> pagesChest(who, start - 45));
        if (start + 45 < d.count()) h.set(48, item(Material.ARROW, Component.text("→")), who -> pagesChest(who, start + 45));
        h.set(50, item(Material.PAINTING, plugin.lang().component(p, "editor-fixed")), who -> pageChest(who, -2));
        h.set(45, item(p, Material.WRITABLE_BOOK, "add-page"), who -> { if (!d.addPage(-1)) plugin.lang().send(who, "editor.invalid"); editor.pages(who); });
        h.set(47, item(Material.ITEM_FRAME, plugin.lang().component(p, "new-board.title")), who -> { who.closeInventory(); BoardThreads.nextTick(plugin, who, () -> { if (who.isOnline()) plugin.openNewBoard(who); }); });
        h.set(49, item(Material.CLOCK, plugin.lang().component(p, "editor.interval", "seconds", d.interval())), who -> editor.prompt(who, -1, "interval-prompt", Integer.toString(d.interval()), text -> {
            try { d.interval(Integer.parseInt(text.strip())); } catch (RuntimeException invalid) { plugin.lang().send(who, "editor.invalid"); } editor.pages(who);
        }));
        h.set(51, item(p, Material.EMERALD, "save"), editor::save);
        h.set(53, item(p, Material.BARRIER, "discard"), who -> {
            long revision = s.revision();
            who.closeInventory();
            plugin.choices(who, plugin.lang().component(who, "editor.discard"),
                    List.of(DialogBody.plainMessage(plugin.lang().component(who, "panel.discard-confirm"))),
                    List.of(plugin.choice(plugin.lang().component(who, "editor.discard"),
                            () -> editor.handoff(who, s, revision, "discard", -1))), viewer -> editor.current(viewer, s, revision),
                    () -> { if (editor.current(who, s, revision)) pagesChest(who); });
        });
        p.openInventory(h.inventory);
    }
    private void pageChest(Player p, int index) { pageChest(p, index, 0); }
    private void pageChest(Player p, int index, int start) {
        BoardEditor.Session s = editor.session(p); if (s == null || (index < 0 && index != -2) || index >= s.draft().count()) return; BoardDraft d = s.draft();
        Holder h = holder(p, s, index == -2 ? plugin.lang().component(p, "editor-fixed") : plugin.lang().component(p, "editor.page", "page", index + 1)); h.page = index; h.start = start;
        var elements = d.elements(index);
        if (start == 0 && elements.size() > 45) plugin.lang().send(p, "editor-large", "page",
                index == -2 ? plugin.lang().plain(p, "editor-fixed") : plugin.lang().plain(p, "editor.page", "page", index + 1),
                "count", elements.size(), "limit", 45);
        for (int i = start; i < Math.min(start + 45, elements.size()); i++) {
            var e = elements.get(i); String type = Objects.toString(e.getOrDefault("type", "text"));
            h.inventory.setItem(i - start, item(type.equalsIgnoreCase("text") ? Material.NAME_TAG : Material.PAINTING,
                    Component.text(type), Component.text(Objects.toString(e.getOrDefault("text", e.getOrDefault("file", "")))), plugin.lang().component(p, "editor.element-hint")));
            h.elements.add(i - start);
        }
        h.set(45, item(p, Material.ARROW, "back"), editor::pages);
        h.set(46, item(p, Material.NAME_TAG, "add-text"), who -> editor.prompt(who, index, "text-prompt", "", text -> { if (!d.text(index, -1, text)) plugin.lang().send(who, "editor-no-row"); editor.page(who, index); }));
        if (index >= 0) {
            h.set(47, item(p, Material.PAPER, "duplicate"), who -> { if (!d.addPage(index)) plugin.lang().send(who, "editor.invalid"); editor.pages(who); });
            h.set(48, item(p, Material.ARROW, "earlier"), who -> { d.movePage(index, index - 1); editor.pages(who); });
            h.set(49, item(p, Material.ARROW, "later"), who -> { d.movePage(index, index + 1); editor.pages(who); });
            h.set(50, item(p, Material.BARRIER, "remove-page"), who -> { if (!d.removePage(index)) plugin.lang().send(who, "editor.invalid"); editor.pages(who); });
            h.set(51, item(p, Material.FILLED_MAP, "preview"), who -> editor.preview(who, d, index));
            h.set(53, item(Material.STONE_BUTTON, plugin.lang().component(p, "qol.areas")), who -> {
                var buttons = List.of("vote", "guestbook", "navigate").stream()
                        .map(preset -> plugin.choice(plugin.lang().component(who, "qol." + preset), () -> editor.area(who, s, index, preset))).toList();
                who.closeInventory();
                plugin.choices(who, plugin.lang().component(who, "qol.areas"), List.of(), buttons, viewer -> editor.session(viewer) == s,
                        () -> editor.page(who, index));
            });
        }
        if (elements.size() > 45) {
            h.set(48, item(Material.ARROW, Component.text("←")), who -> pageChest(who, index, Math.max(0, start - 45)));
            h.set(49, item(Material.ARROW, Component.text("→")), who -> pageChest(who, index, Math.min((elements.size() - 1) / 45 * 45, start + 45)));
        }
        h.set(52, item(p, Material.EMERALD, "save"), editor::save);
        p.openInventory(h.inventory);
    }
    /** A click into an editor chest: cancelled, then the action runs on the next tick on the player's thread. */
    void click(InventoryClickEvent event) {
        if (!(core.compat().inventory().top(event.getView()).getHolder() instanceof Holder h)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player p) || !h.viewer.equals(p.getUniqueId()) || editor.session(p) != h.session || event.getClickedInventory() != h.inventory) return;
        int slot = event.getSlot();
        boolean shift = event.isShiftClick();
        boolean move = !shift && event.isRightClick();
        BoardThreads.nextTick(plugin, p, () -> {
            if (editor.session(p) == h.session && core.compat().inventory().top(p.getOpenInventory()) == h.inventory)
                chestAction(p, h, slot, shift, move);
        });
    }

    private void chestAction(Player p, Holder h, int slot, boolean shift, boolean move) {
        var d = h.session.draft();
        h.session.touch();
        if (h.elements.contains(slot)) {
            int elementIndex = h.start + slot;
            if (move && "text".equalsIgnoreCase(Objects.toString(d.elements(h.page).get(elementIndex).getOrDefault("type", "text")))) { editor.moveText(p, h.session, h.page, elementIndex); return; }
            if (shift) { d.removeElement(h.page, elementIndex); editor.page(p, h.page); }
            else {
                var element = d.elements(h.page).get(elementIndex);
                if ("text".equalsIgnoreCase(Objects.toString(element.getOrDefault("type", "text")))) editor.prompt(p, h.page, "text-prompt", Objects.toString(element.get("text"), ""), text -> { if (!d.text(h.page, elementIndex, text)) plugin.lang().send(p, "editor.invalid"); editor.page(p, h.page); });
            }
        } else { var action = h.actions.get(slot); if (action != null) action.accept(p); }
    }
    /** Dragging never moves items in an editor chest. */
    void drag(InventoryDragEvent event) { if (core.compat().inventory().top(event.getView()).getHolder() instanceof Holder) event.setCancelled(true); }
    ItemStack item(Player p, Material type, String key) { return item(type, plugin.lang().component(p, "editor." + key)); }
    private ItemStack item(Material type, Component title, Component... lore) { var platform = core.compat().platform(); ItemStack i = new ItemStack(type); platform.editMeta(i, m -> { platform.displayName(m, title.decoration(TextDecoration.ITALIC, false)); platform.lore(m, Arrays.asList(lore)); }); return i; }
    private Holder holder(Player p, BoardEditor.Session s, Component title) { Holder h = new Holder(p.getUniqueId(), s); h.inventory = core.compat().platform().createInventory(h, 54, title); return h; }
    /** The chest of one editor view: its viewer, session, page and button actions. */
    static final class Holder implements InventoryHolder {
        final UUID viewer; final BoardEditor.Session session; final Map<Integer, Consumer<Player>> actions = new HashMap<>(); final Set<Integer> elements = new HashSet<>(); Inventory inventory; int page, start;
        Holder(UUID viewer, BoardEditor.Session session) { this.viewer = viewer; this.session = session; }
        void set(int at, ItemStack icon, Consumer<Player> action) { inventory.setItem(at, icon); actions.put(at, action); }
        @Override public Inventory getInventory() { return inventory; }
    }
}
