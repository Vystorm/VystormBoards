package at.esoren.vystormboards;

import Vystorm.vystorm_core.compat.dialog.*;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** What a board shows: guestbooks, placeholders, sign lines, the composed map pixels and how often a board is checked. Render work runs off the server thread; guestbook actions on the acting player's thread. */
final class BoardContent {
    private final BoardsPlugin plugin;

    BoardContent(BoardsPlugin plugin) { this.plugin = plugin; }

    int page(Board board, Player viewer, long now) {
        if (!BoardsPlugin.on(plugin, Feature.PAGES)) return 0; // pages.enabled off: always the first page, no rotation
        return plugin.navigation.page(board, viewer == null ? null : viewer.getUniqueId(), now);
    }

    long guestbookWait(Player player, String book, long now) {
        long cooldown = Math.clamp(plugin.getConfig().getLong("guestbooks.cooldown-seconds", 60), 0, 86_400) * 1000L;
        long global = Math.clamp(plugin.getConfig().getLong("guestbooks.global-cooldown-seconds", 0), 0, 86_400) * 1000L;
        Long last = plugin.guestbookCooldowns.get(player.getUniqueId() + "/" + book);
        long end = Math.max(last == null ? 0 : last + cooldown, plugin.guestbookCooldowns.getOrDefault(player.getUniqueId().toString(), 0L) + global);
        return player.hasPermission("vystormboards.admin") ? 0 : Math.max(0, (end - now + 999) / 1000);
    }

    /** {@code /boards guestbook [id] [remove N|clear]}: list books, show entries with remove buttons, or clean up. */
    void guestbook(CommandSender sender, String id, String action, String number) {
        if (BoardsPlugin.off(plugin, sender, Feature.BOARDS, Feature.GUESTBOOKS)) return;
        if (id == null) {
            if (plugin.guestbooks.ids().isEmpty()) { plugin.lang.send(sender, "guestbook.none"); return; }
            for (String book : plugin.guestbooks.ids()) plugin.core.compat().platform().sendMessage(sender, plugin.lang.component(sender, "guestbook.list-entry", "book", book,
                    "count", plugin.guestbooks.entries(book).size()).clickEvent(ClickEvent.runCommand("/boards guestbook " + book)));
            return;
        }
        String book = id.toLowerCase(java.util.Locale.ROOT);
        var entries = plugin.guestbooks.entries(book);
        if ("clear".equals(action) || "remove".equals(action)) {
            boolean clear = "clear".equals(action);
            var entry = entries.stream().filter(e -> e.id().toString().equals(number)).findFirst().orElse(null);
            if (!clear && entry == null) { plugin.lang.send(sender, "guestbook.no-entry", "number", number == null ? "?" : number, "book", book); return; }
            Component detail = clear ? plugin.lang.component(sender, "qol.clear-book", "book", book, "count", entries.size())
                    : plugin.lang.component(sender, "guestbook.line", "number", entries.indexOf(entry) + 1, "player", entry.name(), "text", entry.text());
            BoardsPlugin.confirm(plugin, sender, detail, () -> {
                if (BoardsPlugin.off(plugin, sender, Feature.BOARDS, Feature.GUESTBOOKS) || plugin.unreadable.contains(plugin.guestbooksFile)) return;
                if (clear && entries.equals(plugin.guestbooks.entries(book))) {
                    plugin.lang.send(sender, "guestbook.cleared", "book", book, "count", plugin.guestbooks.clear(book));
                } else if (!clear && plugin.guestbooks.remove(book, entry.id())) {
                    plugin.lang.send(sender, "guestbook.removed", "book", book, "number", entries.indexOf(entry) + 1);
                } else { plugin.lang.send(sender, "qol.expired"); return; }
                refreshGuestbook(book);
            });
            return;
        }
        if (entries.isEmpty()) { plugin.lang.send(sender, "guestbook.empty-book", "book", book); return; }
        plugin.lang.send(sender, "guestbook.header", "book", book, "count", entries.size());
        int page = 1;
        if ("page".equals(action)) try { page = Math.clamp(Integer.parseInt(number), 1, (entries.size() - 1) / 8 + 1); }
        catch (NumberFormatException ignored) { }
        int start = (page - 1) * 8;
        for (int i = start; i < Math.min(start + 8, entries.size()); i++) {
            var e = entries.get(i);
            plugin.core.compat().platform().sendMessage(sender, plugin.lang.component(sender, "guestbook.line", "number", i + 1, "player", e.name(), "text", e.text())
                    .append(Component.space()).append(plugin.lang.component(sender, "guestbook.remove-button").clickEvent(ClickEvent.runCommand("/boards guestbook " + book + " remove " + e.id()))));
        }
        String cmd = "/boards guestbook " + book + " page ";
        if (page > 1) plugin.core.compat().platform().sendMessage(sender, Component.text("← " + (page - 1)).clickEvent(ClickEvent.runCommand(cmd + (page - 1))));
        if (start + 8 < entries.size()) plugin.core.compat().platform().sendMessage(sender, Component.text((page + 1) + " →").clickEvent(ClickEvent.runCommand(cmd + (page + 1))));
    }

    void refreshGuestbook(String book) {
        for (BoardRuntime shown : plugin.boards.values()) if (shown.board.mentions("{guestbook:" + book)) shown.invalidate();
        BoardsPlugin.scheduleSave(plugin);
    }

    String unavailableTokens(String text, java.util.regex.Pattern pattern, Player viewer) {
        var matcher = pattern.matcher(text);
        if (!matcher.find()) return text;
        return matcher.replaceAll(java.util.regex.Matcher.quoteReplacement(plugin.lang.plain(viewer, "action-unavailable")));
    }

    String placeholders(String text, Player viewer, Board board) {
        if (plugin.pollsOn) text = plugin.polls.apply(text, viewer == null ? null : viewer.getUniqueId(), (id, option) -> BoardsPlugin.clicks(plugin).optionLabel(viewer, id, option));
        String out = text;
        if (!plugin.pollsOn) out = unavailableTokens(out, BoardsPlugin.DISABLED_VOTE, viewer);
        if (!plugin.guestbooksOn()) out = unavailableTokens(out, BoardsPlugin.DISABLED_BOOK, viewer);
        if (!BoardsPlugin.on(plugin, Feature.COUNTDOWNS)) out = unavailableTokens(out, BoardsPlugin.DISABLED_COUNTDOWN, viewer);
        if (BoardsPlugin.on(plugin, Feature.PLACEHOLDERS)) out = out.replace("{online}", Integer.toString(Bukkit.getOnlinePlayers().size()))
                .replace("{max}", Integer.toString(Bukkit.getMaxPlayers()))
                .replace("{time}", LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")))
                .replace("{date}", LocalDate.now().toString())
                .replace("{board}", board.name)
                .replace("{page}", Integer.toString(page(board, viewer, System.currentTimeMillis()) + 1))
                .replace("{pages}", Integer.toString(Math.max(1, board.pages.size())));
        if (BoardsPlugin.on(plugin, Feature.COUNTDOWNS)) out = Countdown.apply(out, java.time.Instant.now(), java.time.ZoneId.systemDefault(),
                d -> plugin.lang.plain(viewer != null ? viewer : Bukkit.getConsoleSender(), "countdown-days", "days", Long.toString(d)));
        if (viewer != null) {
            if (BoardsPlugin.on(plugin, Feature.PLACEHOLDERS)) out = out.replace("{player}", MiniMessage.miniMessage().escapeTags(viewer.getName())).replace("{world}", viewer.getWorld().getName());
            out = WorldClock.apply(out, !plugin.clockOff, () -> viewer.getWorld().getTime());
            if (plugin.papi != null && out.indexOf('%') >= 0) {
                var matcher = BoardsPlugin.PAPI_TOKEN.matcher(out);
                out = matcher.replaceAll(match -> {
                    String token = match.group();
                    try {
                        String value = (String) plugin.papi.invoke(null, viewer, token);
                        return java.util.regex.Matcher.quoteReplacement(value == null ? token : value);
                    } catch (ReflectiveOperationException | RuntimeException failure) {
                        if (plugin.badSources.add(token)) plugin.getLogger().warning("Placeholder " + token + " failed: " + failure.getCause());
                        return java.util.regex.Matcher.quoteReplacement(token);
                    }
                });
            }
        } else if (!BoardsPlugin.on(plugin, Feature.PER_PLAYER)) {
            // per-player.enabled off: one picture for everyone, so the viewer's own values stay blank
            out = WorldClock.apply(out.replace("{player}", "").replace("{world}", ""), false, () -> 0L);
        }
        if (plugin.guestbooks != null && plugin.guestbooksOn()) out = plugin.guestbooks.apply(out);
        return out;
    }

    String sign(Board board, Player viewer, int page) {
        long now = System.currentTimeMillis();

        StringBuilder signature = new StringBuilder().append(page).append('\u0000');
        for (Board.Element element : board.visiblePage(page)) sign(signature, element, board, viewer, now);
        return signature.toString();
    }

    void sign(StringBuilder signature, Board.Element element, Board board, Player viewer, long now) {
        switch (element) {
            case Board.Text text -> signature.append(plugin.placeholders(text.text(), viewer, board));
            case Board.Head head -> signature.append(plugin.assets.face(head.player().isBlank() && viewer != null ? viewer.getName() : head.player()) != null);
            case Board.Progress bar -> signature.append(plugin.placeholders(bar.value(), viewer, board)).append('/').append(plugin.placeholders(bar.max(), viewer, board));
            case Board.Image image -> {
                if (BoardsPlugin.on(plugin, Feature.IMAGES) && BoardsPlugin.on(plugin, Feature.PHOTOS)) plugin.assets.refreshPhotos(image.file());
                signature.append(plugin.composer.frame(image.file(), now, plugin.fps));
            }
            case Board.Gated gated -> {
                signature.append(viewer != null && Board.shown(gated, viewer::hasPermission, text -> plugin.placeholders(text, viewer, board)));
                sign(signature, gated.element(), board, viewer, now);
            }
            case Board.Top written -> {
                Board.Top top = BoardsPlugin.rankings(plugin).effective(written);
                signature.append(top.format()).append(top.lowest()).append(';');
                var rows = BoardsPlugin.rankings(plugin).ranking(top.source(), top.lowest());
                if (rows.isEmpty()) signature.append(BoardsPlugin.rankings(plugin).emptyRanking(top.source()));
                for (Leaderboards.Ranked row : Composer.rows(rows, top, viewer == null ? "" : viewer.getName())) {
                    signature.append(row.rank()).append(row.name()).append('=').append(row.value()).append(top.heads() && plugin.assets.face(row.name()) != null).append(';');
                }
            }
            default -> { }
        }
        signature.append('\u0000');
    }

    byte[] compose(Board board, Player viewer, int page) {
        long now = System.currentTimeMillis();
        int[] rgb = plugin.composer.render(board, text -> plugin.placeholders(BoardsPlugin.on(plugin, Feature.PLACEHOLDERS) ? text.replace("{page}", Integer.toString(page + 1)) : text, viewer, board), viewer == null ? "" : viewer.getName(),
                permission -> viewer != null && viewer.hasPermission(permission), now, page);
        return plugin.colors.convert(rgb);
    }

    int[] editorPixels(Board board, Player viewer, int page) {
        return plugin.composer.render(board, text -> plugin.placeholders(text.replace("{page}", Integer.toString(page + 1)), viewer, board), viewer.getName(), viewer::hasPermission,
                System.currentTimeMillis(), page, true);
    }

    /** How often a board is checked: its refresh, faster while pages turn or images move. */
    int checkTicks(Board board) {
        int ticks = board.refreshTicks;
        if (!board.pages.isEmpty() && BoardsPlugin.on(plugin, Feature.PAGES)) ticks = Math.min(ticks, Math.max(20, board.pageSeconds * 20 / 2));
        if (!BoardsPlugin.on(plugin, Feature.IMAGES) || !BoardsPlugin.on(plugin, Feature.ANIMATIONS)) return ticks;
        List<Board.Element> all = new ArrayList<>(board.elements);
        board.pages.forEach(all::addAll);
        for (Board.Element element : all) {
            Board.Element inner = element instanceof Board.Gated gated ? gated.element() : element;
            if (inner instanceof Board.Image image && (SnapshotPhotos.source(image.file()) || plugin.assets.frames(image.file()) > 1)) ticks = Math.min(ticks, Math.max(2, 20 / plugin.fps));
        }
        return ticks;
    }}
