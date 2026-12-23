package at.esoren.vystormboards;

import Vystorm.vystorm_core.screen.HtmlAction;
import Vystorm.vystorm_core.screen.HtmlScreen;
import Vystorm.vystorm_core.screen.HtmlScreenHandle;
import Vystorm.vystorm_core.screen.ScreenWidget;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import org.bukkit.entity.Player;

/**
 * The admins' board picker on Core's HTML screens (1.28.0, Core 0.90.0 with {@code screen-html}): saved boards with a
 * preview of their first page. Previews of the boards on the shown page are written to {@code previews/<name>.png}
 * when the page is drawn. The screen classes of Core are only touched after {@link #available()} said yes.
 * Player's thread.
 */
final class PickerHtml {
    private final BoardsPlugin plugin;

    /** What one open picker shows now. */
    static final class State {
        int page; String search; List<String> shown = List.of();
        State(int page, String search) { this.page = page; this.search = search; }
    }

    /** When each board's preview was last drawn; a preview younger than {@code maxAge} ms is used as it is (review fix). */
    static final class Previews {
        private final long maxAge;
        private final java.util.Map<String, Long> made = new java.util.concurrent.ConcurrentHashMap<>();
        Previews(long maxAge) { this.maxAge = maxAge; }
        boolean due(String name, long now) { Long at = made.get(name); return at == null || now - at > maxAge; }
        void made(String name, long now) { made.put(name, now); }
    }

    private final Previews previews = new Previews(30_000);

    PickerHtml(BoardsPlugin plugin) { this.plugin = plugin; }

    /** Whether this Core draws HTML screens. */
    static boolean available() {
        try { return Vystorm.vystorm_core.CoreApi.has("screen-html"); }
        catch (RuntimeException | LinkageError olderCore) { return false; }
    }

    /** Opens the picker; {@code fallback} is the dialog picker for clients that cannot show it. False = not opened. */
    boolean open(Player player, String search, int page, Consumer<Player> fallback) {
        State state = new State(Math.max(0, page), search == null ? "" : search);
        HtmlScreen screen = HtmlScreen.builder("boards-picker", render(player, state)).css(PickerPage.CSS)
                .grid(new ScreenWidget.MapGrid(6, 5))
                .onAction((handle, action) -> act(handle, action, state))
                .fallback(fallback)
                .build();
        try { return plugin.core.gui().screens().openHtml(plugin.owner, player, screen) != null; }
        catch (RuntimeException | LinkageError failure) { plugin.owner.getLogger().fine("HTML picker not available: " + failure); return false; }
    }

    String render(Player player, State state) {
        String needle = state.search.strip().toLowerCase(Locale.ROOT);
        List<String> names = plugin.savedNames().stream().filter(n -> n.toLowerCase(Locale.ROOT).contains(needle)).toList();
        int pages = Math.max(1, (names.size() + PickerPage.PER_PAGE - 1) / PickerPage.PER_PAGE);
        state.page = Math.min(state.page, pages - 1);
        List<PickerPage.Card> cards = new ArrayList<>();
        state.shown = List.copyOf(names.subList(state.page * PickerPage.PER_PAGE, Math.min(names.size(), (state.page + 1) * PickerPage.PER_PAGE)));
        for (String name : state.shown) {
            BoardRuntime runtime = plugin.boards.get(name.toLowerCase(Locale.ROOT));
            if (runtime == null) runtime = plugin.boards.get(name);
            Board b = runtime == null ? null : runtime.board;
            String size = b == null ? "" : b.width + "×" + b.height, where = b == null ? "" : b.world + " " + b.x + " " + b.y + " " + b.z;
            cards.add(new PickerPage.Card(name, size, where, plugin.lang.plain(player, "qol.edit", "name", name), b != null && preview(b, player)));
        }
        var labels = new PickerPage.Labels(plugin.lang.plain(player, "qol.boards"), plugin.lang.plain(player, "html-picker.empty"),
                plugin.lang.plain(player, "new-board.title"), plugin.lang.plain(player, "qol.search"),
                plugin.lang.plain(player, "qol.previous"), plugin.lang.plain(player, "qol.next"));
        return PickerPage.html(cards, state.page, pages, labels, state.search.isEmpty() ? null : state.search);
    }

    /** Writes the 128x128 preview of the board's first page as the viewer sees it; false when it cannot be made. */
    private boolean preview(Board board, Player viewer) {
        String file = board.name.toLowerCase(Locale.ROOT);
        if (!file.matches("[a-z0-9_-]{1,32}")) return false;   // a hand-written name never becomes a path
        long now = System.currentTimeMillis();
        if (!previews.due(file, now) && new File(new File(plugin.getDataFolder(), "previews"), file + ".png").isFile()) return true;
        try {
            int[] pixels = plugin.editorPixels(board, viewer, 0);
            File dir = new File(plugin.getDataFolder(), "previews");
            if (!dir.isDirectory() && !dir.mkdirs()) return false;
            if (!javax.imageio.ImageIO.write(PreviewImages.thumbnail(pixels, board.pixelWidth(), board.pixelHeight()), "png", new File(dir, file + ".png"))) return false;
            previews.made(file, now);
            return true;
        } catch (RuntimeException | java.io.IOException failure) {
            plugin.owner.getLogger().fine("Board preview " + board.name + " failed: " + failure);
            return false;
        }
    }

    void act(HtmlScreenHandle handle, HtmlAction action, State state) {
        Player player = handle.player();
        PickerPage.Click click = PickerPage.click(action.elementId());
        if (click == null || !plugin.admin(player)) return;
        switch (click.action()) {
            case "page" -> state.page = click.page();
            case "search" -> { state.search = action.form().getOrDefault("search", "").strip(); state.page = 0; }
            case "new" -> { handle.close(); plugin.openNewBoard(player); return; }
            case "edit" -> {
                if (click.page() < 0 || click.page() >= state.shown.size()) return;
                handle.close(); plugin.edit(player, state.shown.get(click.page())); return;
            }
            default -> { return; }
        }
        if (handle.isOpen()) handle.setHtml(render(player, state));
    }
}
