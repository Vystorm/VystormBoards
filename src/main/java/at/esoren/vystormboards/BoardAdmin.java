package at.esoren.vystormboards;

import Vystorm.vystorm_core.compat.dialog.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataType;

/** The admin actions of Boards: menus and pickers, create, edit, remove, rankings, deadlines, polls, photos and imports. Server thread unless a method says otherwise (Folia: the acting player's thread). */
final class BoardAdmin {
    private final BoardsPlugin plugin;

    BoardAdmin(BoardsPlugin plugin) { this.plugin = plugin; }

    /** Resume the current draft or browse saved boards. */
    void menu(Player player) {
        if (BoardsPlugin.off(plugin, player, Feature.BOARDS)) return;
        if (!plugin.editorOff && plugin.editor.resumable(player)) plugin.editor.open(player, null);
        else plugin.picker(player, "", 0);
    }

    List<String> savedNames() {
        var document = BoardsPlugin.readBoards(plugin);
        var saved = document == null ? null : document.getConfigurationSection("boards");
        return saved == null ? List.of() : saved.getKeys(false).stream().sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    void picker(Player player, String search, int requested) {
        if (!plugin.admin(player)) return;
        // 1.28.0: the saved boards with previews on an HTML screen (Core 0.90.0); the button list stays the fallback
        if (!plugin.editorOff && BoardsPlugin.on(plugin, Feature.HTML_PICKER) && PickerHtml.available()) {
            if (html == null) html = new PickerHtml(plugin);
            if (html.open(player, search, requested, p -> listPicker(p, search, requested))) return;
        }
        listPicker(player, search, requested);
    }

    private PickerHtml html;

    /** The picker as a dialog with one button per board, as before 1.28.0. */
    void listPicker(Player player, String search, int requested) {
        var matches = plugin.editorOff ? List.<String>of() : plugin.savedNames().stream()
                .filter(name -> name.toLowerCase(Locale.ROOT).contains(search.strip().toLowerCase(Locale.ROOT))).toList();
        var page = new MenuPage(matches.size(), requested);
        var buttons = new ArrayList<DialogButton>();
        for (String name : matches.subList(page.start(), page.end()))
            buttons.add(plugin.choice(plugin.lang.component(player, "qol.edit", "name", name), () -> plugin.edit(player, name)));
        // 1.27.0: "New board" before the search; paging says "Previous page"/"Next page" (it said "Move page earlier")
        buttons.add(plugin.choice(plugin.lang.component(player, "new-board.title"), () -> plugin.openNewBoard(player)));
        if (!plugin.editorOff) buttons.add(plugin.choice(plugin.lang.component(player, "qol.search"), () -> plugin.input(player, "qol.boards", "qol.search", search, 32,
                value -> listPicker(player, value, 0), () -> listPicker(player, search, requested), plugin::admin)));
        pageControls(player, page, buttons, index -> listPicker(player, search, index));
        plugin.choices(player, plugin.lang.component(player, "qol.boards"), List.of(), buttons, plugin::admin, () -> {});
    }

    void pageControls(Player player, MenuPage page, List<DialogButton> buttons, java.util.function.IntConsumer go) {
        if (page.start() > 0) buttons.add(plugin.choice(plugin.lang.component(player, "qol.previous"), () -> go.accept(page.index() - 1)));
        if (page.end() < page.size()) buttons.add(plugin.choice(plugin.lang.component(player, "qol.next"), () -> go.accept(page.index() + 1)));
    }

    void rankingMenu(Player viewer, String name, int requested, Runnable back) {
        if (!plugin.playerMenuOn() || !viewer.hasPermission(BoardsMenuEntries.PERMISSION)) return;
        var entries = List.copyOf(plugin.places(name).entrySet());
        var page = new MenuPage(entries.size(), requested);
        var lines = new ArrayList<DialogBody>();
        for (var entry : entries.subList(page.start(), page.end()))
            lines.add(DialogBody.plainMessage(plugin.lang.component(viewer, "menu-rankings-line", "name", plugin.label(viewer, entry.getKey()),
                    "rank", entry.getValue().rank(), "value", plugin.format(entry.getKey(), entry.getValue().value()))));
        if (lines.isEmpty()) lines.add(DialogBody.plainMessage(plugin.lang.component(viewer, "rankings-none")));
        var buttons = new ArrayList<DialogButton>();
        pageControls(viewer, page, buttons, index -> plugin.rankingMenu(viewer, name, index, back));
        buttons.add(plugin.choice(plugin.lang.component(viewer, "qol.back"), back));
        plugin.choices(viewer, plugin.lang.component(viewer, "menu-rankings", "player", name), lines, buttons,
                who -> who.isOnline() && plugin.playerMenuOn() && who.hasPermission(BoardsMenuEntries.PERMISSION), back);
    }

    /** The "New board" button of the page editor; the usage line of {@code /boards create} when the menu is unavailable. */
    void openNewBoard(Player player) {
        if (BoardsPlugin.off(plugin, player, Feature.BOARDS)) return;
        if (plugin.newBoard == null || !plugin.newBoard.open(player)) plugin.lang.send(player, "usage-create");
    }

    /** {@code /boards edit [NAME]}: the page editor, unless it is switched off (page-editor.enabled). */
    void edit(Player player, String name) {
        if (plugin.editorOff) { plugin.lang.send(player, "feature-off"); return; }
        if (BoardsPlugin.off(plugin, player, Feature.BOARDS, Feature.EDITOR)) return;
        plugin.editor.open(player, name);
    }

    void reload(CommandSender sender) {
        BoardsPlugin.load(plugin);
        if (plugin.configProblem != null) { plugin.lang.send(sender, "config-broken", "file", "config.yml", "problem", plugin.configProblem); return; }
        if (plugin.boardsProblem != null) { plugin.lang.send(sender, "config-broken", "file", "boards.yml", "problem", plugin.boardsProblem); return; }
        plugin.lang.send(sender, "reloaded", "count", Integer.toString(plugin.boards.size()));
    }

    void list(CommandSender sender) {
        if (BoardsPlugin.off(plugin, sender, Feature.BOARDS)) return;
        plugin.lang.send(sender, "list-header", "count", Integer.toString(plugin.boards.size()));
        for (BoardRuntime runtime : plugin.boards.values()) {
            Board b = runtime.board;
            plugin.lang.send(sender, "list-entry", "name", b.name, "size", b.width + "x" + b.height, "where", b.world + " " + b.x + " " + b.y + " " + b.z);
        }
    }

    /** Clickable chat button that runs {@code command}. */
    Component button(CommandSender sender, String key, String command) {
        return plugin.lang.component(sender, key).clickEvent(ClickEvent.runCommand(command));
    }

    /** Completion of /boards top: the sources on the boards, then the rankings other plugins declare in Core. */
    List<String> topSuggestions() {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>(plugin.rankingTops.keySet());
        if (plugin.placeholderRankings != null) for (RankingReader.Info info : plugin.placeholderRankings.declared()) out.add(info.id());
        return new ArrayList<>(out);
    }

    /** /boards top – rankings in use; /boards top SOURCE [reset] – first places, or forget the stored values. */
    void top(CommandSender sender, String[] args) {
        if (!plugin.rankingsOn) { plugin.lang.send(sender, "feature-off"); return; }
        if (args.length < 2) {
            plugin.lang.send(sender, "top-list-header", "count", plugin.rankingTops.size());
            for (Board.Top top : plugin.rankingTops.values()) {
                plugin.core.compat().platform().sendMessage(sender, plugin.lang.component(sender, "top-list-entry", "name", plugin.label(sender, top.source()), "source", top.source(),
                        "players", plugin.ranking(top.source(), BoardsPlugin.lowest(plugin, top.source())).size()).clickEvent(ClickEvent.runCommand("/boards top " + top.source())));
            }
            // rankings that other Vystorm plugins declare in Core (0.67.0), whether a board shows them or not
            List<RankingReader.Info> declared = plugin.placeholderRankings == null ? List.of() : plugin.placeholderRankings.declared();
            if (!declared.isEmpty()) {
                plugin.lang.send(sender, "top-registered-header", "count", declared.size());
                for (RankingReader.Info info : declared) {
                    plugin.core.compat().platform().sendMessage(sender, plugin.lang.component(sender, "top-registered-entry", "name", BoardsPlugin.text(plugin, sender, info.label()),
                            "source", info.id(), "plugin", info.plugin()).clickEvent(ClickEvent.runCommand("/boards top " + info.id())));
                }
            }
            return;
        }
        String source = args[1];
        if (Leaderboards.kind(source).isEmpty()) { plugin.lang.send(sender, "top-unknown", "source", source); return; }
        if (args.length > 2 && args[2].equalsIgnoreCase("reset")) {
            if (plugin.unreadable.contains(plugin.leaderboardsFile)) { plugin.lang.send(sender, "failed"); return; }
            if (Leaderboards.kind(source).equals("objective")) { plugin.lang.send(sender, "top-reset-objective"); return; }
            if (Leaderboards.kind(source).equals("minigames")) { plugin.lang.send(sender, "top-reset-minigames"); return; }
            if (Leaderboards.kind(source).equals("ranking")) { plugin.lang.send(sender, "top-reset-ranking"); return; }
            if (sender instanceof Player && (args.length < 4 || !args[3].equalsIgnoreCase("confirm"))) {
                plugin.core.compat().platform().sendMessage(sender, plugin.lang.component(sender, "top-reset-ask", "source", source).append(Component.space())
                        .append(button(sender, "button-confirm", "/boards top " + source + " reset confirm")));
                return;
            }
            plugin.leaderboards.clear(source);
            BoardsPlugin.scheduleSave(plugin);
            if (plugin.seeding == null) BoardsPlugin.seed(plugin);
            plugin.boards.values().forEach(BoardRuntime::invalidate);
            plugin.lang.send(sender, "top-reset", "source", source);
            return;
        }
        boolean lowest = BoardsPlugin.lowest(plugin, source);
        List<Leaderboards.Ranked> ranking = plugin.ranking(source, lowest);
        // a ranking of another plugin that no board shows is read at once (this runs on the server thread)
        if (ranking.isEmpty() && plugin.rankingsOn && Leaderboards.kind(source).equals("ranking") && !plugin.rankingTops.containsKey(source) && plugin.placeholderRankings != null)
            ranking = plugin.placeholderRankings.read(source, lowest, id -> { Player online = Bukkit.getPlayer(id); return online == null ? null : online.getName(); });
        plugin.lang.send(sender, "top-header", "name", plugin.label(sender, source), "source", source, "players", ranking.size());
        if (ranking.isEmpty()) plugin.lang.send(sender, "top-empty");
        for (Leaderboards.Ranked row : ranking.subList(0, Math.min(10, ranking.size()))) {
            plugin.lang.send(sender, "top-entry", "rank", row.rank(), "name", row.name(), "value", plugin.format(source, row.value()));
        }
    }

    /** Shows or changes the deadline of an existing poll, in the server time zone. */
    void deadline(CommandSender sender, String[] args) {
        if (!plugin.pollsOn) { plugin.lang.send(sender, "feature-off"); return; }
        if (BoardsPlugin.off(plugin, sender, Feature.POLL_DEADLINES)) return;
        String id = args[1].toLowerCase(Locale.ROOT);
        if (!Polls.ID.matcher(id).matches()) { plugin.lang.send(sender, "poll-bad-id"); return; }
        if (!plugin.polls.exists(id) && !plugin.boardPolls.contains(id)) { plugin.lang.send(sender, "poll-unknown", "poll", id); return; }
        if (args.length > 2) {
            if (plugin.unreadable.contains(plugin.pollsFile)) { plugin.lang.send(sender, "failed"); return; }
            if (args[2].equalsIgnoreCase("set") && sender instanceof Player player) {
                plugin.input(player, "qol.deadline", "qol.server-time", BoardFormats.deadlineExample(), 32,
                        value -> plugin.deadline(player, new String[]{"deadline", id, value.strip()}),
                        () -> plugin.poll(player, new String[]{"poll", id}), plugin::admin);
                return;
            }
            long millis = 0;
            if (!args[2].equalsIgnoreCase("clear")) {
                java.time.Instant target = Countdown.parse(args[2], java.time.ZoneId.systemDefault());
                if (target == null || !target.isAfter(java.time.Instant.now())) { plugin.lang.send(sender, "poll-deadline-invalid"); return; }
                try { millis = target.toEpochMilli(); }
                catch (ArithmeticException tooFar) { plugin.lang.send(sender, "poll-deadline-invalid"); return; }
            }
            plugin.polls.deadline(id, millis);
            BoardsPlugin.scheduleSave(plugin);
        }
        showDeadline(sender, id);
    }

    void showDeadline(CommandSender sender, String id) {
        long millis = plugin.polls.deadline(id);
        if (millis == 0) plugin.lang.send(sender, "poll-deadline-none", "poll", id);
        else plugin.lang.send(sender, plugin.polls.deadlinesOn() ? "poll-deadline" : "deadline-suspended", "poll", id, "time",
                java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toString());
    }

    /** /boards poll – all polls; /boards poll ID – results with buttons; ID close|open|reset [confirm]. */
    void poll(CommandSender sender, String[] args) {
        if (!plugin.pollsOn) { plugin.lang.send(sender, "feature-off"); return; }
        if (args.length < 2) {
            if (!plugin.polls.reopening().isEmpty()) plugin.lang.send(sender, "poll-reopening", "polls", String.join(", ", plugin.polls.reopening()));
            plugin.lang.send(sender, "poll-list-header", "count", plugin.pollIds().size());
            if (plugin.pollIds().isEmpty()) plugin.lang.send(sender, "poll-list-empty");
            for (String id : plugin.pollIds()) {
                plugin.core.compat().platform().sendMessage(sender, plugin.lang.component(sender, "poll-list-entry", "poll", id, "votes", plugin.polls.total(id),
                        "state", plugin.lang.plain(sender, plugin.polls.closed(id) ? "poll-state-closed" : "poll-state-open")).clickEvent(ClickEvent.runCommand("/boards poll " + id)));
            }
            return;
        }
        String id = args[1].toLowerCase(Locale.ROOT);
        if (!Polls.ID.matcher(id).matches()) { plugin.lang.send(sender, "poll-bad-id"); return; }
        String action = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
        if (!action.isEmpty() && plugin.unreadable.contains(plugin.pollsFile)) { plugin.lang.send(sender, "failed"); return; }
        var known = plugin.pollIds();
        if (!known.contains(id)) {
            plugin.lang.send(sender, "poll-unknown", "poll", id);
            var matches = known.stream().filter(candidate -> candidate.startsWith(id) || id.startsWith(candidate)).toList();
            for (String match : matches.isEmpty() ? known : matches)
                plugin.core.compat().platform().sendMessage(sender, Component.text(match).clickEvent(ClickEvent.runCommand("/boards poll " + match)));
            return;
        }
        switch (action) {
            case "close", "open" -> {
                boolean closing = action.equals("close");
                plugin.polls.setClosed(id, closing);
                BoardsPlugin.scheduleSave(plugin);
                plugin.lang.send(sender, closing ? "poll-closed" : "poll-opened", "poll", id);
                return;
            }
            case "reset" -> {
                if (sender instanceof Player && (args.length < 4 || !args[3].equalsIgnoreCase("confirm"))) {
                    plugin.core.compat().platform().sendMessage(sender, plugin.lang.component(sender, "poll-reset-ask", "poll", id, "votes", plugin.polls.total(id)).append(Component.space())
                            .append(button(sender, "button-confirm", "/boards poll " + id + " reset confirm")));
                    return;
                }
                int removed = plugin.polls.reset(id);
                BoardsPlugin.scheduleSave(plugin);
                for (BoardRuntime shown : plugin.boards.values()) if (shown.board.mentions("{vote")) shown.invalidate();
                plugin.lang.send(sender, "poll-reset", "poll", id, "votes", removed);
                return;
            }
            default -> { }
        }
        plugin.lang.send(sender, "poll-header", "poll", id, "votes", plugin.polls.total(id),
                "state", plugin.lang.plain(sender, plugin.polls.closed(id) ? "poll-state-closed" : "poll-state-open"));
        showDeadline(sender, id);
        var results = new LinkedHashMap<>(plugin.polls.results(id));
        for (var runtime : plugin.boards.values()) for (var click : runtime.board.clicks) {
            var target = Polls.target(click.vote());
            if (target != null && target[0].equals(id)) results.putIfAbsent(target[1], 0);
        }
        for (var result : results.entrySet()) {
            int percent = plugin.polls.percent(id, result.getKey());
            plugin.lang.send(sender, "poll-option", "option", BoardsPlugin.optionLabel(plugin, sender, id, result.getKey()), "count", result.getValue(), "percent", percent, "bar", BoardFormats.bar(percent));
        }
        if (BoardsPlugin.on(plugin, Feature.POLL_DEADLINES)) {
            String command = "/boards deadline " + id + " ";
            plugin.core.compat().platform().sendMessage(sender, plugin.lang.component(sender, "qol.set-deadline", "time", BoardFormats.deadlineExample())
                    .clickEvent(ClickEvent.runCommand(command + "set")).append(Component.space())
                    .append(button(sender, "qol.clear-deadline", command + "clear")));
        }
        plugin.core.compat().platform().sendMessage(sender, button(sender, plugin.polls.closed(id) ? "button-open" : "button-close", "/boards poll " + id + (plugin.polls.closed(id) ? " open" : " close"))
                .append(Component.space()).append(button(sender, "button-reset", "/boards poll " + id + " reset"))
                .append(Component.space()).append(button(sender, "button-refresh", "/boards poll " + id)));
    }

    /** /boards render – render mode in use and Core's packet counters. */
    void render(CommandSender sender) {
        if (BoardsPlugin.off(plugin, sender, Feature.BOARDS, Feature.RENDER_INFO)) return;
        String active = plugin.packetMode ? "packets" : "entities";
        plugin.lang.send(sender, "render-status", "mode", active, "configured", plugin.renderMode,
                "reason", plugin.packetMode || plugin.packetUnavailable == null ? "" : plugin.packetUnavailable);
        if (!plugin.packetMode) return;
        Map<String, Object> stats = PacketBoards.stats(plugin.core.packages().clientDisplays());
        List<Object> values = new ArrayList<>();
        stats.forEach((key, value) -> { values.add(key); values.add(value); });
        plugin.lang.send(sender, "render-stats", values.toArray());
    }

    /** Polls on the boards and polls with votes, sorted. */
    Set<String> pollIds() {
        Set<String> ids = new java.util.TreeSet<>(plugin.boardPolls);
        ids.addAll(plugin.polls.ids());
        return ids;
    }

    /** Why no board {@code name} can be made (bad name, taken, unreadable boards.yml); null when the name is free. */
    Outcome nameProblem(String name) {
        if (!name.matches("[a-z0-9_-]{1,32}")) return new Outcome("bad-name");
        if (plugin.boards.containsKey(name)) return new Outcome("exists", "name", name);
        YamlConfiguration yaml = BoardsPlugin.readBoards(plugin);
        if (yaml == null) return new Outcome("failed");
        ConfigurationSection savedBoards = yaml.getConfigurationSection("boards");
        if (savedBoards != null && savedBoards.getKeys(false).stream().anyMatch(name::equalsIgnoreCase)) return new Outcome("exists", "name", name);
        return null;
    }

    /** The checks of {@code /boards create} before the wall: switch, name and size (menu "New board"). Null when fine. */
    Outcome newBoardProblem(String name, int width, int height) {
        if (!BoardsPlugin.on(plugin, Feature.BOARDS)) return new Outcome("feature-off");
        Outcome bad = nameProblem(name);
        if (bad != null) return bad;
        if (width < 1 || height < 1 || width > 16 || height > 16) return new Outcome("bad-size");
        return null;
    }

    /** Whether a {@code width} x {@code height} board fits on {@code face} of {@code wall}; null when it does. */
    Outcome room(Block wall, BlockFace face, int width, int height) { return roomAt(wall, face, width, height); }

    Outcome roomAt(Block wall, BlockFace face, int width, int height) {
        if (wall == null || face == null || face.getModY() != 0 || face.getModX() != 0 && face.getModZ() != 0) return new Outcome("look-at-wall");
        int fx = face.getModX(), fz = face.getModZ();
        Block first = wall.getRelative(face);
        // the block you look at is the top-left corner
        for (int ty = 0; ty < height; ty++) for (int tx = 0; tx < width; tx++) {
            int[] at = Geometry.tile(first.getX(), first.getY(), first.getZ(), fx, fz, tx, ty);
            for (Board other : plugin.savedLayouts.values()) {
                if (other.world.equals(wall.getWorld().getName()) && other.tileAt(at[0], at[1], at[2]) >= 0)
                    return new Outcome("board-overlap", "name", other.name);
            }
            Block spot = wall.getWorld().getBlockAt(at[0], at[1], at[2]);
            Block behind = spot.getRelative(face.getOppositeFace());
            if (!spot.isPassable() || !behind.getType().isSolid() || !spot.getWorld().getNearbyEntities(org.bukkit.util.BoundingBox.of(spot).expand(-0.05), e -> e instanceof org.bukkit.entity.Hanging).isEmpty()) {
                return new Outcome("no-room", "x", Integer.toString(at[0]), "y", Integer.toString(at[1]), "z", Integer.toString(at[2]));
            }
        }
        return null;
    }

    void create(CommandSender sender, String[] args) {
        if (BoardsPlugin.off(plugin, sender, Feature.BOARDS)) return;
        Player player = sender instanceof Player p ? p : null;
        if (args.length > 4 && args.length < 9) { plugin.lang.send(sender, "usage-create-console"); return; }
        if (args.length < 4 || player == null && args.length < 9) { plugin.lang.send(sender, player == null ? "usage-create-console" : "usage-create"); return; }
        String name = args[1].toLowerCase(Locale.ROOT);
        Outcome bad = nameProblem(name);
        if (bad != null) { plugin.lang.send(sender, bad.key(), bad.values()); return; }
        int width, height;
        try { width = Integer.parseInt(args[2]); height = Integer.parseInt(args[3]); } catch (NumberFormatException wrong) { plugin.lang.send(sender, args.length >= 9 ? "usage-create-console" : "usage-create"); return; }
        if (width < 1 || height < 1 || width > 16 || height > 16) { plugin.lang.send(sender, "bad-size"); return; }
        Block wall;
        BlockFace face;
        if (args.length >= 9) {
            // create <name> <w> <h> <world> <x> <y> <z> <facing>: the wall block and the side the board faces
            World target = Bukkit.getWorld(args[4]);
            if (target == null) { plugin.lang.send(sender, "usage-create-console"); return; }
            try {
                wall = target.getBlockAt(Integer.parseInt(args[5]), Integer.parseInt(args[6]), Integer.parseInt(args[7]));
                face = BlockFace.valueOf(args[8].toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException wrong) { plugin.lang.send(sender, "usage-create-console"); return; }
        } else {
            wall = player.getTargetBlockExact(10);
            face = plugin.core.compat().platform().getTargetBlockFace(player, 10);
        }
        // the wall is checked on the thread that owns it (Folia: the console names any place)
        Block wallBlock = wall;
        BlockFace facing = face;
        Runnable create = () -> {
            Outcome outcome = writeBoard(player, name, width, height, wallBlock, facing, BoardsPlugin.readBoards(plugin));
            if (outcome != null) plugin.lang.send(sender, outcome.key(), outcome.values());
        };
        BoardThreads.atPlace(plugin, wall == null ? null : wall.getLocation(), create);
    }

    /**
     * Menu "New board" after the wall was picked: every check of {@code /boards create} again (another admin may have
     * taken the name or hung something there meanwhile), then the same board is written.
     */
    Outcome createBoard(Player player, String name, int width, int height, Block wall, BlockFace face) {
        Outcome bad = plugin.newBoardProblem(name, width, height);
        if (bad != null) return bad;
        return writeBoard(player, name, width, height, wall, face, BoardsPlugin.readBoards(plugin));
    }

    /** Returns null on an area denial, for which Core handles player feedback. */
    Outcome writeBoard(Player player, String name, int width, int height, Block wall, BlockFace face, YamlConfiguration yaml) {
        if (wall != null && !BoardsPlugin.flags(plugin).allowed(BoardFlags.Key.CREATE, player, wall.getLocation(), true)) return null;
        Outcome noRoom = roomAt(wall, face, width, height);
        if (noRoom != null) return noRoom;
        if (yaml == null) return new Outcome("failed");
        int fx = face.getModX(), fz = face.getModZ();
        Block first = wall.getRelative(face);
        World world = wall.getWorld();
        List<Integer> maps = new ArrayList<>();
        boolean glow = plugin.getConfig().getBoolean("defaults.glow", true);
        // packet mode needs neither item frames nor server maps; they are made if the board ever switches to entities
        if (!plugin.packetMode) for (int ty = 0; ty < height; ty++) for (int tx = 0; tx < width; tx++) {
            MapView view = Bukkit.createMap(world);
            maps.add(view.getId());
        }
        String base = "boards." + name;
        yaml.set(base + ".world", world.getName());
        yaml.set(base + ".x", first.getX());
        yaml.set(base + ".y", first.getY());
        yaml.set(base + ".z", first.getZ());
        yaml.set(base + ".facing", Board.facingName(fx, fz));
        yaml.set(base + ".width", width);
        yaml.set(base + ".height", height);
        yaml.set(base + ".glow", glow);
        yaml.set(base + ".background", plugin.getConfig().getString("defaults.background", "#252a33"));
        yaml.set(base + ".refresh-seconds", 5);
        yaml.set(base + ".maps", maps);
        var template = plugin.getConfig().getMapList("defaults.template");
        yaml.set(base + ".elements", plugin.getConfig().isList("defaults.template") ? template : starter(width, height));
        yaml.set(base + ".clicks", List.of());
        if (!BoardsPlugin.write(plugin, plugin.boardsFile, yaml)) return new Outcome("failed");
        BoardsPlugin.load(plugin);
        return new Outcome("created", "name", name, "size", width + "x" + height);
    }

    void info(CommandSender sender, String[] args) {
        if (BoardsPlugin.off(plugin, sender, Feature.BOARDS)) return;
        BoardRuntime runtime = args.length > 1 ? plugin.boards.get(args[1].toLowerCase(Locale.ROOT)) : null;
        if (runtime == null) { plugin.lang.send(sender, "unknown-board", "name", args.length > 1 ? args[1] : ""); return; }
        Board b = runtime.board;
        plugin.lang.send(sender, "info", "name", b.name, "size", b.width + "x" + b.height, "pixels", b.pixelWidth() + "×" + b.pixelHeight(),
                "where", b.world + " " + b.x + " " + b.y + " " + b.z + " " + Board.facingName(b.facingX, b.facingZ),
                "elements", Integer.toString(b.elements.size()), "pages", Integer.toString(b.pages.size()), "clicks", Integer.toString(b.clicks.size()),
                "mode", plugin.lang.plain(sender, runtime.perPlayer() ? "info-per-player" : "info-shared"), "maps", args.length > 2 && "maps".equalsIgnoreCase(args[2]) ? b.maps.toString() : Integer.toString(b.width * b.height));
    }

    /** {@code /boards photos NAME [gallery|newest|player:NAME]}: the board becomes a slideshow of Snapshot photos. */
    void photos(CommandSender sender, String rawName, String rawSource) {
        if (plugin.photosOff) { plugin.lang.send(sender, "feature-off"); return; }
        if (BoardsPlugin.off(plugin, sender, Feature.BOARDS)) return;
        String name = rawName == null ? "" : rawName.toLowerCase(Locale.ROOT);
        BoardRuntime runtime = plugin.boards.get(name);
        if (runtime == null) { plugin.lang.send(sender, "unknown-board", "name", name); return; }
        if ((rawSource == null || "all:".equals(rawSource)) && sender instanceof Player player) {
            String prefix = rawSource == null ? "" : "all:";
            var choices = new ArrayList<DialogButton>();
            if (prefix.isEmpty()) choices.add(plugin.choice(plugin.lang.component(player, "photos-choice-gallery"), () -> plugin.photos(player, name, "gallery")));
            choices.add(plugin.choice(plugin.lang.component(player, "photos-choice-newest"), () -> plugin.photos(player, name, prefix + "newest")));
            choices.add(plugin.choice(plugin.lang.component(player, "qol.player"), () -> plugin.input(player, "qol.photos", "qol.player", player.getName(), 16,
                    value -> plugin.photos(player, name, prefix + "player:" + value.strip()), () -> plugin.photos(player, name, rawSource), plugin::admin)));
            if (prefix.isEmpty()) choices.add(plugin.choice(plugin.lang.component(player, "include-private"), () -> plugin.photos(player, name, "all:")));
            plugin.choices(player, plugin.lang.component(player, prefix.isEmpty() ? "qol.photos" : "include-private"), List.of(), choices, plugin::admin, () -> {});
            return;
        }
        String source = rawSource == null || rawSource.isBlank() ? "gallery" : rawSource.strip();
        String file = SnapshotPhotos.PREFIX + source;
        if (!source.matches("(?i)(gallery|(all:)?(newest|player:.+))")) {
            plugin.lang.send(sender, "photos-usage"); return;
        }
        var directory = plugin.getDataFolder().toPath().getParent().resolve("VystormSnapshot/photos");
        if (!java.nio.file.Files.isDirectory(directory)) { plugin.lang.send(sender, "photo-missing"); return; }
        var album = YamlConfiguration.loadConfiguration(directory.resolve("album.yml").toFile());
        var gallery = YamlConfiguration.loadConfiguration(directory.resolve("gallery.yml").toFile());
        if (SnapshotPhotos.select(album, gallery, file, 120).stream().noneMatch(id -> java.nio.file.Files.isRegularFile(directory.resolve(id + ".png")))) {
            plugin.lang.send(sender, "photo-empty", "source", source); return;
        }
        YamlConfiguration yaml = BoardsPlugin.readBoards(plugin);
        if (yaml == null) { plugin.lang.send(sender, "failed"); return; }
        String base = "boards." + runtime.board.name;
        var detail = plugin.lang.component(sender, "qol.replace", "name", name, "source", source,
                "elements", yaml.getList(base + ".elements", List.of()).size(), "pages", yaml.getList(base + ".pages", List.of()).size());
        confirmBoard(sender, runtime, yaml, detail, fresh -> {
            if (!BoardsPlugin.off(plugin, sender, Feature.PHOTOS)) replacePhotos(sender, runtime, fresh, base, file, name, source);
        });
    }

    /**
     * {@code /boards ranking NAME [SOURCE]}: the board becomes a heading and a ranking. Without a source a player picks
     * one of the rankings the plugins on this server offer.
     */
    void showRanking(CommandSender sender, String rawName, String source) {
        if (!plugin.rankingsOn) { plugin.lang.send(sender, "feature-off"); return; }
        if (BoardsPlugin.off(plugin, sender, Feature.BOARDS)) return;
        String name = rawName == null ? "" : rawName.toLowerCase(Locale.ROOT);
        BoardRuntime runtime = plugin.boards.get(name);
        if (runtime == null) { plugin.lang.send(sender, "unknown-board", "name", name); return; }
        if (source == null) {
            List<RankingReader.Info> declared = plugin.placeholderRankings == null ? List.of() : plugin.placeholderRankings.declared();
            if (declared.isEmpty()) { plugin.lang.send(sender, "ranking-none"); return; }
            if (!(sender instanceof Player player)) { plugin.top(sender, new String[]{"top"}); return; }
            var choices = new ArrayList<DialogButton>();
            for (RankingReader.Info info : declared)
                choices.add(plugin.choice(plugin.lang.component(player, "ranking-choice", "name", BoardsPlugin.text(plugin, player, info.label()), "plugin", info.plugin()),
                        () -> plugin.showRanking(player, name, info.id())));
            plugin.choices(player, plugin.lang.component(player, "qol.ranking"), List.of(), choices, plugin::admin, () -> {});
            return;
        }
        if (Leaderboards.kind(source).isEmpty()) { plugin.lang.send(sender, "top-unknown", "source", source); return; }
        if (Leaderboards.kind(source).equals("ranking") && (plugin.placeholderRankings == null || plugin.placeholderRankings.declared(source).isEmpty())) {
            plugin.lang.send(sender, "ranking-unknown", "source", source); return;
        }
        YamlConfiguration yaml = BoardsPlugin.readBoards(plugin);
        if (yaml == null) { plugin.lang.send(sender, "failed"); return; }
        String base = "boards." + runtime.board.name;
        var detail = plugin.lang.component(sender, "qol.replace", "name", name, "source", source,
                "elements", yaml.getList(base + ".elements", List.of()).size(), "pages", yaml.getList(base + ".pages", List.of()).size());
        confirmBoard(sender, runtime, yaml, detail, fresh -> {
            fresh.set(base + ".elements", BoardFormats.rankingElements(runtime.board.pixelWidth(), runtime.board.pixelHeight(),
                    plugin.label(Bukkit.getConsoleSender(), source), source));
            fresh.set(base + ".pages", null);
            fresh.set(base + ".clicks", null);
            if (!BoardsPlugin.write(plugin, plugin.boardsFile, fresh)) { plugin.lang.send(sender, "failed"); return; }
            BoardsPlugin.load(plugin);
            plugin.lang.send(sender, "ranking-set", "name", name, "source", source);
        });
    }

    /** {@code /boards import BOARD decentholograms|fancyholograms HOLOGRAM}: replaces the board's content after a confirmation. */
    void importHologram(CommandSender sender, String name, String sourceName, String hologram) {
        if (BoardsPlugin.off(plugin, sender, Feature.BOARDS)) return;
        String key = name == null ? "" : name.toLowerCase(Locale.ROOT);
        BoardRuntime runtime = plugin.boards.get(key);
        if (runtime == null) { plugin.lang.send(sender, "unknown-board", "name", key); return; }
        HologramImport.Source source = HologramImport.Source.parse(sourceName);
        if (source == null || hologram == null || hologram.isBlank()) { plugin.lang.send(sender, "import-usage"); return; }
        HologramImport.Result result = HologramImport.read(plugin.getDataFolder().getParentFile(), source, hologram);
        if (result == null) { plugin.lang.send(sender, "import-missing", "source", source.folder, "hologram", hologram); return; }
        int lines = result.pages().stream().mapToInt(List::size).sum();
        if (lines == 0) { plugin.lang.send(sender, "import-empty", "hologram", hologram, "skipped", Integer.toString(result.skipped())); return; }
        Board board = runtime.board;
        YamlConfiguration yaml = BoardsPlugin.readBoards(plugin);
        if (yaml == null) { plugin.lang.send(sender, "failed"); return; }
        confirmBoard(sender, runtime, yaml, plugin.lang.component(sender, "qol.import", "name", key, "hologram", hologram, "source", source.folder),
                fresh -> {
                    String path = "boards." + board.name;
                    int w = board.pixelWidth(), h = board.pixelHeight();
                    if (result.pages().size() == 1) {
                        fresh.set(path + ".elements", HologramImport.elements(result.pages().get(0), w, h));
                        fresh.set(path + ".pages", null);
                    } else {
                        fresh.set(path + ".elements", List.of());
                        List<Object> pages = new ArrayList<>();
                        for (List<String> page : result.pages()) pages.add(HologramImport.elements(page, w, h));
                        fresh.set(path + ".pages", pages);
                    }
                    if (!BoardsPlugin.write(plugin, plugin.boardsFile, fresh)) { plugin.lang.send(sender, "failed"); return; }
                    BoardsPlugin.load(plugin);
                    plugin.lang.send(sender, "import-done", "name", key, "lines", Integer.toString(lines),
                            "pages", Integer.toString(result.pages().size()), "skipped", Integer.toString(result.skipped()));
                });
    }

    void remove(CommandSender sender, String[] args) {
        if (BoardsPlugin.off(plugin, sender, Feature.BOARDS)) return;
        if (args.length < 2) { plugin.lang.send(sender, "usage-remove"); return; }
        String name = args[1].toLowerCase(Locale.ROOT);
        BoardRuntime runtime = plugin.boards.get(name);
        if (runtime == null) { plugin.lang.send(sender, "unknown-board", "name", name); return; }
        Board board = runtime.board;
        YamlConfiguration yaml = BoardsPlugin.readBoards(plugin);
        if (yaml == null) { plugin.lang.send(sender, "failed"); return; }
        confirmBoard(sender, runtime, yaml, plugin.lang.component(sender, "qol.remove", "name", name, "world", board.world,
                "x", board.x, "y", board.y, "z", board.z), fresh -> deleteBoard(sender, board, name, fresh));
    }

    void deleteBoard(CommandSender sender, Board board, String name, YamlConfiguration yaml) {
        yaml.set("boards." + board.name, null);
        if (!BoardsPlugin.write(plugin, plugin.boardsFile, yaml)) { plugin.lang.send(sender, "failed"); return; }
        World world = Bukkit.getWorld(board.world);
        if (world == null || plugin.tasks == null || !BoardThreads.taskParts(plugin).regionThreaded()) {
            int removed = world == null ? 0 : deleteFrames(world, board, null);
            BoardsPlugin.load(plugin);
            plugin.lang.send(sender, "removed", "name", name, "frames", Integer.toString(removed));
            return;
        }
        BoardsPlugin.load(plugin);
        // Folia: the frames of each chunk go on that chunk's region thread; the count is told when the last chunk is done
        List<int[]> chunks = BoardStore.chunksOf(board);
        java.util.concurrent.atomic.AtomicInteger removed = new java.util.concurrent.atomic.AtomicInteger(), left = new java.util.concurrent.atomic.AtomicInteger(chunks.size());
        for (int[] chunk : chunks) {
            int cx = chunk[0], cz = chunk[1];
            plugin.tasks.region(world, cx, cz, () -> {
                try { if (world.isChunkLoaded(cx, cz)) removed.addAndGet(deleteFrames(world, board, world.getChunkAt(cx, cz))); }
                finally { if (left.decrementAndGet() == 0) plugin.lang.send(sender, "removed", "name", name, "frames", Integer.toString(removed.get())); }
            });
        }
    }

    /** Removes the item frames of a deleted board (in loaded chunks, or only in {@code only}). */
    int deleteFrames(World world, Board board, org.bukkit.Chunk only) {
        int removed = 0;
        for (int ty = 0; ty < board.height; ty++) for (int tx = 0; tx < board.width; tx++) {
            int[] at = Geometry.tile(board.x, board.y, board.z, board.facingX, board.facingZ, tx, ty);
            if (only != null && (only.getX() != at[0] >> 4 || only.getZ() != at[2] >> 4)) continue;
            Block spot = world.getBlockAt(at[0], at[1], at[2]);
            for (Entity entity : world.getNearbyEntities(org.bukkit.util.BoundingBox.of(spot).expand(0.05), e -> e instanceof ItemFrame)) {
                if (entity.isValid() && board.name.equals(entity.getPersistentDataContainer().get(plugin.boardKey, PersistentDataType.STRING))) { entity.remove(); removed++; }
            }
        }
        return removed;
    }

    /** Localized starter heading, greeting, player face and online counter. */
    List<Map<String, Object>> starter(int width, int height) {
        int w = width * Geometry.TILE, h = height * Geometry.TILE;
        List<Map<String, Object>> elements = new ArrayList<>();
        elements.add(new LinkedHashMap<>(Map.of("type", "rect", "x", 0, "y", 0, "width", w, "height", Math.max(18, h / 6), "color", "#e3b04b")));
        elements.add(new LinkedHashMap<>(Map.of("type", "text", "x", 0, "y", Math.max(1, h / 48), "size", Math.max(10, h / 9), "align", "center",
                "color", "#252a33", "shadow", false, "text", "<b>" + plugin.lang.plain(Bukkit.getConsoleSender(), "board-heading"))));
        if (h >= 128) elements.add(new LinkedHashMap<>(Map.of("type", "head", "x", 12, "y", h / 6 + 14, "size", Math.min(64, h / 3))));
        elements.add(new LinkedHashMap<>(Map.of("type", "text", "x", h >= 128 ? Math.min(64, h / 3) + 24 : 8, "y", h / 6 + 16, "size", Math.max(10, h / 12),
                "text", plugin.lang.plain(Bukkit.getConsoleSender(), "board-greeting") + " <gold>{player}</gold>!<br><gray>{online}/{max} · {time}")));
        return elements;
    }

    void confirmBoard(CommandSender sender, BoardRuntime runtime, YamlConfiguration original, Component detail,
                              java.util.function.Consumer<YamlConfiguration> apply) {
        String path = "boards." + runtime.board.name;
        var section = original.getConfigurationSection(path);
        if (section == null) { plugin.lang.send(sender, "qol.expired"); return; }
        String snapshot = BoardsPlugin.boardSnapshot(section);
        BoardsPlugin.confirm(plugin, sender, detail, () -> {
            if (BoardsPlugin.off(plugin, sender, Feature.BOARDS)) return;
            var fresh = BoardsPlugin.store(plugin).readBoards();
            if (fresh == null || plugin.boards.get(runtime.board.name.toLowerCase(Locale.ROOT)) != runtime || !snapshot.equals(BoardsPlugin.boardSnapshot(fresh.getConfigurationSection(path)))) {
                plugin.lang.send(sender, "qol.expired"); return;
            }
            apply.accept(fresh);
        });
    }

    void replacePhotos(CommandSender sender, BoardRuntime runtime, YamlConfiguration yaml, String base,
                               String file, String name, String source) {
        yaml.set(base + ".elements", List.of(new LinkedHashMap<>(Map.of("type", "image", "file", file, "x", 0, "y", 0,
                "width", runtime.board.pixelWidth(), "height", runtime.board.pixelHeight()))));
        yaml.set(base + ".pages", null);
        yaml.set(base + ".clicks", null);
        if (!BoardsPlugin.store(plugin).write(plugin.boardsFile, yaml)) { plugin.lang.send(sender, "failed"); return; }
        BoardsPlugin.store(plugin).load();
        plugin.lang.send(sender, "photos-set", "name", name, "source", source);
    }}
