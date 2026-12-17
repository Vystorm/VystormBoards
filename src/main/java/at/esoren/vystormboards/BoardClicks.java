package at.esoren.vystormboards;

import Vystorm.vystorm_core.compat.dialog.*;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** Clicks on boards: which board a player aims at, the click areas and what they do (votes, pages, guestbooks, commands). Runs on the clicking player's thread (Folia: its region). */
final class BoardClicks {
    private final BoardsPlugin plugin;

    BoardClicks(BoardsPlugin plugin) { this.plugin = plugin; }

    /** The item-frame board whose frame the player looks at within reach, with nothing in front of it; else null. */
    BoardRuntime aimedAt(Player player) {
        World world = player.getWorld();
        boolean any = false;
        for (BoardRuntime runtime : plugin.boards.values()) {
            if (!runtime.board.clicks.isEmpty() && runtime.board.world.equals(world.getName()) && !shownAsPackets(runtime)) { any = true; break; }
        }
        if (!any) return null;
        var eye = player.getEyeLocation();
        Vector direction = eye.getDirection();
        var hit = world.rayTraceEntities(eye, direction, reach(player) + BoardsPlugin.SWING_TOLERANCE, entity -> entity != player);
        if (hit == null || !BoardsPlugin.boardFrame(plugin, hit.getHitEntity())) return null;
        BoardRuntime runtime = BoardsPlugin.boardOf(plugin, hit.getHitEntity());
        if (runtime == null || shownAsPackets(runtime)) return null;
        double distance = hit.getHitPosition().distance(eye.toVector());
        // the client aims at the block outline in front of a frame, not at the frame behind it
        if (distance > 1e-6 && world.rayTraceBlocks(eye, direction, distance, org.bukkit.FluidCollisionMode.NEVER, false) != null) return null;
        return runtime;
    }

    boolean shownAsPackets(BoardRuntime runtime) {
        return plugin.packetMode && plugin.packets != null && plugin.packets.has(runtime.board.name.toLowerCase(Locale.ROOT));
    }

    /** How far the player reaches for entities: the attribute where the server has it, else the vanilla values. */
    double reach(Player player) {
        try {
            var range = player.getAttribute(plugin.core.compat().server().attribute("ENTITY_INTERACTION_RANGE", "PLAYER_ENTITY_INTERACTION_RANGE"));
            if (range != null) return range.getValue();
        } catch (RuntimeException | LinkageError unknown) { /* older server or no attribute: vanilla values below */ }
        return player.getGameMode() == org.bukkit.GameMode.CREATIVE ? 5 : 3;
    }

    void click(Player player, BoardRuntime runtime) {
        if (runtime == null || runtime.board.clicks.isEmpty()) return;
        long now = System.currentTimeMillis();
        if (BoardsPlugin.off(plugin, player, Feature.CLICKS)) return;
        Board board = runtime.board;
        var eye = player.getEyeLocation();
        Vector direction = eye.getDirection();
        int[] pixel = Geometry.pixel(board.x, board.y, board.z, board.facingX, board.facingZ, board.width, board.height,
                new double[]{eye.getX(), eye.getY(), eye.getZ()}, new double[]{direction.getX(), direction.getY(), direction.getZ()});
        if (pixel == null) return;
        int tileIndex = pixel[0] / Geometry.TILE + board.width * (pixel[1] / Geometry.TILE);
        int visible = runtime.shownPage(player.getUniqueId(), tileIndex);
        int index = board.clickAtPage(pixel[0], pixel[1], visible, player::hasPermission);
        if (index < 0) return;
        BoardsPlugin.Hit last = plugin.lastClick.get(player.getUniqueId());
        if (last != null && last.runtime() == runtime && last.index() == index && now - last.time() < 300) return;
        plugin.lastClick.put(player.getUniqueId(), new BoardsPlugin.Hit(runtime, index, now));
        int[] tile = Geometry.tile(board.x, board.y, board.z, board.facingX, board.facingZ,
                pixel[0] / Geometry.TILE, pixel[1] / Geometry.TILE);
        Location clickedTile = new Location(eye.getWorld(), tile[0], tile[1], tile[2]);
        if (!BoardsPlugin.flags(plugin).allowed(BoardFlags.Key.CLICK, player, clickedTile, true)) return;
        Board.Click area = board.clicks.get(index);
        String key = area.storageKey(board.name);
        if (area.cooldown() > 0 && plugin.unreadable.contains(plugin.cooldownFile)) { plugin.lang.send(player, "action-unavailable"); return; }
        long wait = plugin.cooldowns.remaining(player.getUniqueId(), key, now);
        if (wait > 0) {
            plugin.core.compat().platform().sendActionBar(player, plugin.lang.component(player, "wait-time", "time", BoardFormats.duration(wait)));
            return;
        }
        if (!area.navigate().isBlank()) {
            if (!plugin.navigation.enabled()) { plugin.lang.send(player, "feature-off"); return; }
            for (Feature needed : List.of(Feature.PAGES, Feature.PER_PLAYER)) {
                if (!BoardsPlugin.on(plugin, needed)) {
                    if (plugin.badSources.add(needed.path)) plugin.getLogger().warning("Navigation requires " + needed.path);
                    plugin.lang.send(player, "action-unavailable");
                    return;
                }
            }
            if (!plugin.navigation.navigateFrom(board, player.getUniqueId(), area.navigate(), visible >= 0 ? visible : BoardsPlugin.page(plugin, board, player, now))) {
                plugin.lang.send(player, "navigation-invalid");
                return;
            }
            runtime.forget(player.getUniqueId());
            plugin.cooldowns.start(player.getUniqueId(), key, now, area.cooldown());
            if (area.cooldown() > 0) BoardsPlugin.scheduleSave(plugin);
            plugin.core.compat().platform().sendActionBar(player, plugin.lang.component(player, area.navigate().equals("auto") ? "navigation-auto" : "navigation-page",
                    "page", Integer.toString(BoardsPlugin.page(plugin, board, player, now) + 1), "pages", Integer.toString(board.pages.size())));
            return;
        }
        if (!area.guestbook().isBlank()) {
            if (!plugin.guestbooksOn()) { plugin.lang.send(player, "feature-off"); return; }
            if (plugin.unreadable.contains(plugin.guestbooksFile)) { plugin.lang.send(player, "failed"); return; }
            String book = area.guestbook();
            if (!Guestbooks.ID.matcher(book).matches()) { if (plugin.badSources.add("guestbook:" + book)) plugin.getLogger().warning("Invalid guestbook ID: " + book); plugin.lang.send(player, "action-unavailable"); return; }
            long bookWait = BoardsPlugin.guestbookWait(plugin, player, book, now);
            if (bookWait > 0) { plugin.lang.send(player, "guestbook.cooldown", "seconds", Long.toString(bookWait)); return; }
            signBook(player, book, key, area.cooldown(), "");
            return;
        }
        String[] vote = null;
        if (!area.vote().isBlank()) {
            if (!plugin.pollsOn) { plugin.lang.send(player, "feature-off"); return; }
            if (plugin.unreadable.contains(plugin.pollsFile)) { plugin.lang.send(player, "failed"); return; }
            vote = Polls.target(area.vote());
            if (vote == null) { plugin.lang.send(player, "poll-bad-id"); return; }
        }
        if (vote != null && !plugin.allowChange && plugin.polls.choice(vote[0], player.getUniqueId()) == null && !plugin.polls.closed(vote[0])) {
            String[] target = vote;
            java.util.function.Predicate<Player> valid = who -> who.isOnline() && plugin.pollsOn && BoardsPlugin.on(plugin, Feature.CLICKS)
                    && !plugin.unreadable.contains(plugin.pollsFile) && plugin.boards.get(board.name.toLowerCase(Locale.ROOT)) == runtime
                    && !plugin.polls.closed(target[0]) && plugin.polls.choice(target[0], who.getUniqueId()) == null
                    && (area.permission().isBlank() || BoardsPlugin.allowed(who, area.permission())) && BoardsPlugin.flags(plugin).allowed(BoardFlags.Key.CLICK, who, clickedTile, true)
                    && who.getWorld().equals(clickedTile.getWorld()) && who.getLocation().distanceSquared(clickedTile) <= Math.pow(reach(who) + 2, 2)
                    && plugin.cooldowns.remaining(who.getUniqueId(), key, System.currentTimeMillis()) == 0;
            plugin.choices(player, plugin.lang.component(player, "vote-confirm", "option", optionLabel(player, target[0], target[1])), List.of(),
                    List.of(plugin.choice(plugin.lang.component(player, "qol.confirm"), () -> {
                        if (valid.test(player)) activate(player, board, area, key, target, System.currentTimeMillis());
                    })), valid, () -> {});
            return;
        }
        activate(player, board, area, key, vote, now);
    }

    void activate(Player player, Board board, Board.Click area, String key, String[] vote, long now) {
        boolean runCommand = true;
        if (vote != null) {
            Polls.Result result = plugin.polls.vote(vote[0], vote[1], player.getUniqueId(), plugin.allowChange);
            switch (result) {
                case CLOSED -> { plugin.lang.send(player, "vote-closed", "poll", vote[0]); return; }
                case SAME -> {
                    if (!key.equals(plugin.polls.failedReward(vote[0], player.getUniqueId()))) {
                        plugin.lang.send(player, "vote-same", "option", optionLabel(player, vote[0], vote[1])); return;
                    }
                }
                case LOCKED -> { plugin.lang.send(player, "vote-locked", "option", optionLabel(player, vote[0], plugin.polls.choice(vote[0], player.getUniqueId()))); return; }
                case CAST, CHANGED -> {
                    if (area.message().isBlank()) plugin.lang.send(player, result == Polls.Result.CAST ? "vote-cast" : "vote-changed", "option", optionLabel(player, vote[0], vote[1]), "poll", vote[0]);
                    // commands (e.g. a reward) only run for the first vote, not when switching options
                    runCommand = result == Polls.Result.CAST;
                    for (BoardRuntime shown : plugin.boards.values()) {
                        if (shown.board.mentions("{votes:" + vote[0]) || shown.board.mentions("{vote:" + vote[0])) shown.invalidate();
                    }
                    BoardsPlugin.scheduleSave(plugin);
                }
            }
        }

        if (runCommand && !area.command().isBlank()) {
            String command = area.command().replace("{player}", player.getName());
            if (command.startsWith("/")) command = command.substring(1);
            java.util.concurrent.CompletableFuture<Boolean> ran;
            try { ran = BoardThreads.runCommand(plugin, player, command, area.console()); }
            catch (RuntimeException failure) { ran = java.util.concurrent.CompletableFuture.failedFuture(failure); }
            // on Paper the command has run already; on Folia the rest follows on the player's thread when it has
            ran.whenComplete((done, failure) -> BoardThreads.onThread(plugin, player, () -> {
                if (failure != null) plugin.getLogger().log(Level.WARNING, "Board command failed on " + board.name, failure);
                boolean success = failure == null && Boolean.TRUE.equals(done);
                if (vote != null) {
                    plugin.polls.failedReward(vote[0], player.getUniqueId(), success ? null : key);
                    BoardsPlugin.scheduleSave(plugin);
                }
                if (!success) { plugin.lang.send(player, "action-unavailable"); return; }
                clicked(player, board, area, key, now);
            }));
            return;
        }
        clicked(player, board, area, key, now);
    }

    /** After a click that did its job: the area's cooldown starts and its message is shown. */
    void clicked(Player player, Board board, Board.Click area, String key, long now) {
        plugin.cooldowns.start(player.getUniqueId(), key, now, area.cooldown());
        if (area.cooldown() > 0) BoardsPlugin.scheduleSave(plugin);
        if (!area.message().isBlank()) plugin.core.compat().platform().sendMessage(player, MiniMessage.miniMessage().deserialize(plugin.placeholders(area.message(), player, board)));
    }

    String optionLabel(CommandSender viewer, String poll, String option) {
        String label = plugin.optionLabels.get(poll + ":" + option);
        return label == null ? option : BoardsPlugin.rankings(plugin).text(viewer, label);
    }

    void signBook(Player player, String book, String key, int seconds, String initial) {
        plugin.input(player, "guestbook.title", "guestbook.question", initial, 1024, text -> {
            long now = System.currentTimeMillis();
            if (BoardsPlugin.guestbookWait(plugin, player, book, now) > 0 || plugin.cooldowns.remaining(player.getUniqueId(), key, now) > 0) return;
            if (Guestbooks.tooLong(text)) {
                plugin.lang.send(player, "guestbook-shorten");
                signBook(player, book, key, seconds, text);
                return;
            }
            if (!plugin.guestbooks.add(book, player.getUniqueId(), player.getName(), text, now)) { plugin.lang.send(player, "guestbook.empty"); return; }
            plugin.cooldowns.start(player.getUniqueId(), key, now, seconds);
            if (now >= plugin.nextGuestbookPrune) {
                plugin.guestbookCooldowns.values().removeIf(at -> at + 86_400_000L <= now);
                plugin.nextGuestbookPrune = now + 3_600_000L;
            }
            plugin.guestbookCooldowns.put(player.getUniqueId() + "/" + book, now);
            plugin.guestbookCooldowns.put(player.getUniqueId().toString(), now);
            plugin.core.compat().platform().sendMessage(player, plugin.lang.component(player, "guestbook.written").append(Component.space()).append(Component.text(Guestbooks.clean(text))));
            BoardsPlugin.refreshGuestbook(plugin, book);
        }, () -> {}, who -> who.isOnline() && plugin.guestbooksOn() && !plugin.unreadable.contains(plugin.guestbooksFile));
    }}
