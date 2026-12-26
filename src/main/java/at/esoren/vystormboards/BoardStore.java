package at.esoren.vystormboards;

import Vystorm.vystorm_core.compat.dialog.*;
import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core.schedule.TaskGroup;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemFrame;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataType;

/** Loading and saving of Boards: boards.yml into running boards, the render mode, item frames in loaded chunks, and the data files (leaderboards, polls, guestbooks) with their retry after an unreadable read. Server thread; saves are written off the server thread. */
final class BoardStore {
    private final BoardsPlugin plugin;

    BoardStore(BoardsPlugin plugin) { this.plugin = plugin; }

    void load() {
        if (!plugin.readConfig() && plugin.configLoaded) return;
        plugin.boardsProblem = null;
        boolean readLayouts = Feature.Switches.read(plugin.getConfig()).on(Feature.BOARDS);
        YamlConfiguration yaml = readLayouts ? readBoards() : null;
        if (readLayouts && yaml == null) return;
        Map<String, Board> layouts = new LinkedHashMap<>();
        Set<String> invalidNames = new HashSet<>();
        ConfigurationSection replacement = yaml == null ? null : yaml.getConfigurationSection("boards");
        if (replacement != null) for (String name : replacement.getKeys(false)) {
            try { layouts.put(name.toLowerCase(Locale.ROOT), Board.read(name, replacement.getConfigurationSection(name))); }
            catch (RuntimeException invalid) {
                plugin.boardsProblem = name + ": " + invalid.getMessage();
                plugin.getLogger().warning("boards.yml: " + plugin.boardsProblem);
                if (plugin.configLoaded || !plugin.boards.isEmpty()) return;
                invalidNames.add(name.toLowerCase(Locale.ROOT));
            }
        }
        plugin.configLoaded = true;
        if (readLayouts) plugin.navigation.reconcile(plugin.savedLayouts, layouts);
        plugin.savedLayouts = layouts;
        plugin.invalidLayouts = invalidNames;
        retryUnreadable();
        if (plugin.lang != null) {
            plugin.lang.reload();
            plugin.flags = BoardFlags.load(CoreApi.has("area-flags"), plugin.core, plugin.owner, plugin.lang);
        }
        plugin.assets.clear();
        plugin.fps = Math.clamp(plugin.getConfig().getInt("animation-fps", 4), 1, 10);
        plugin.composer.maxFps(plugin.fps);
        plugin.composer.numberLocale = Locale.forLanguageTag(plugin.getConfig().getString("number-source-locale", "en-US").replace('_', '-'));
        Feature.Switches before = plugin.switches;
        plugin.switches = Feature.Switches.read(plugin.getConfig());
        plugin.composer.switches(plugin.switches);
        if (before != null && before.on(Feature.TUTORIAL) != BoardsPlugin.on(plugin, Feature.TUTORIAL)) {
            if (BoardsPlugin.on(plugin, Feature.TUTORIAL)) plugin.registerTutorial();
            else try { plugin.core.gui().unregisterMenu(plugin.owner, "tutorial"); }
            catch (LinkageError olderCore) { plugin.getLogger().warning("This Core version requires a restart to hide the tutorial."); }
        }
        boolean master = BoardsPlugin.on(plugin, Feature.BOARDS);
        plugin.rankingsOn = master && BoardsPlugin.on(plugin, Feature.RANKINGS);
        plugin.seedOffline = BoardsPlugin.on(plugin, Feature.OFFLINE_STATS);
        plugin.playerMenuOn = BoardsPlugin.on(plugin, Feature.RANKINGS_MENU);
        plugin.maxPlayers = Math.clamp(plugin.getConfig().getInt("leaderboards.max-players", 1000), 10, 100_000);
        plugin.pollsOn = master && BoardsPlugin.on(plugin, Feature.POLLS);
        if (plugin.polls.deadlinesOn() && !BoardsPlugin.on(plugin, Feature.POLL_DEADLINES) && !plugin.polls.reopening().isEmpty())
            plugin.getLogger().info("Disabling poll deadlines will reopen: " + String.join(", ", plugin.polls.reopening()));
        plugin.polls.deadlines(BoardsPlugin.on(plugin, Feature.POLL_DEADLINES));
        plugin.allowChange = BoardsPlugin.on(plugin, Feature.VOTE_CHANGE);
        plugin.clockOff = !BoardsPlugin.on(plugin, Feature.CLOCK);
        plugin.navigation.enabled(BoardsPlugin.on(plugin, Feature.NAVIGATION));
        plugin.editorOff = !master || !BoardsPlugin.on(plugin, Feature.EDITOR);
        plugin.photosOff = !BoardsPlugin.on(plugin, Feature.PHOTOS);
        if (plugin.editorOff && plugin.editor != null) plugin.editor.endSessions();
        saveData();
        plugin.tasks.cancel();
        plugin.savePending = false;
        plugin.seeding = null;
        plugin.objectiveCache.clear();
        plugin.badSources.clear();
        plugin.papi = null;
        if (BoardsPlugin.on(plugin, Feature.PLACEHOLDERAPI) && Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            try {
                plugin.papi = Class.forName("me.clip.placeholderapi.PlaceholderAPI", true, Bukkit.getPluginManager().getPlugin("PlaceholderAPI").getClass().getClassLoader())
                        .getMethod("setPlaceholders", OfflinePlayer.class, String.class);
            } catch (ReflectiveOperationException | RuntimeException failure) {
                plugin.getLogger().warning("PlaceholderAPI found but not usable: " + failure);
            }
        }
        for (var entry : plugin.tilesByMap.entrySet()) {
            MapView view = Bukkit.getMap(entry.getKey());
            if (view != null) view.removeRenderer(entry.getValue());
        }
        plugin.tilesByMap.clear();
        plugin.lastClick.clear();
        if (plugin.packets != null) plugin.packets.clear();
        plugin.boards.clear();
        plugin.rankingTops.clear();
        plugin.sampled.clear();
        // tests build the plugin without field initialisers: create the Minigames parts here when missing
        if (plugin.courseSources == null) plugin.courseSources = new HashSet<>();
        if (plugin.minigames == null) plugin.minigames = new MinigamesSource(Bukkit::getServicesManager, plugin::getLogger);
        if (plugin.rankingSources == null) plugin.rankingSources = new HashSet<>();
        if (plugin.coreCourses == null) plugin.coreCourses = Set.of();
        if (plugin.placeholderRankings == null) plugin.placeholderRankings = new PlaceholderRankings(BoardsPlugin.rankings(plugin)::rankingReader, plugin::getLogger);
        plugin.courseSources.clear();
        plugin.rankingSources.clear();
        plugin.boardPolls.clear();
        plugin.optionLabels = new HashMap<>();
        resolveRenderMode();
        double configuredDistance = plugin.getConfig().getDouble("packet-view-distance", 48);
        double viewDistance = Double.isFinite(configuredDistance) ? Math.clamp(configuredDistance, 8, 256) : 48;
        // boards.enabled off: no board is read, drawn or clickable; boards.yml and the item frames on the walls stay

        ConfigurationSection section = yaml == null ? null : yaml.getConfigurationSection("boards");
        boolean personal = BoardsPlugin.on(plugin, Feature.PER_PLAYER);
        // on Folia no thread may scan every world: frames are checked as their chunks load (onEntitiesLoad)
        if (plugin.tasks == null || !BoardThreads.taskParts(plugin).regionThreaded())
            for (World world : Bukkit.getWorlds()) reconcileFrames(world.getEntitiesByClass(ItemFrame.class));
        if (section != null) {
            for (String name : section.getKeys(false)) {
                try {
                    Board board = layouts.get(name.toLowerCase(Locale.ROOT));
                    if (board == null) continue;
                    BoardRuntime runtime = new BoardRuntime(board, BoardsPlugin.content(plugin)::sign, BoardsPlugin.content(plugin)::compose, (b, v) -> BoardsPlugin.content(plugin).page(b, v, System.currentTimeMillis()), BoardsPlugin.content(plugin).checkTicks(board), personal);
                    if (plugin.packetMode && plugin.packets.open(runtime, viewDistance, BoardsPlugin.clicks(plugin)::click)) {
                        // packet wall confirmed: the real frames go (they are re-hung from boards.yml in entity mode)
                        Board packetBoard = board;
                        boardChunks(packetBoard, chunk -> removeFrames(packetBoard, chunk));
                    } else {
                        if (plugin.packetMode) plugin.getLogger().warning("Board '" + name + "' could not be shown by packets; it keeps its item frames.");
                        if (board.maps.size() != board.width * board.height || board.maps.stream().anyMatch(id -> Bukkit.getMap(id) == null)) {
                            World world = Bukkit.getWorld(board.world);
                            if (world == null) throw new IllegalArgumentException("world '" + board.world + "' is not loaded");
                            List<Integer> maps = new ArrayList<>();
                            for (int i = 0; i < board.width * board.height; i++) {
                                Integer old = i < board.maps.size() ? board.maps.get(i) : null;
                                maps.add(old != null && Bukkit.getMap(old) != null ? old : Bukkit.createMap(world).getId());
                            }
                            section.set(name + ".maps", maps);
                            try { plugin.core.data().files().write(plugin.boardsFile.toPath(), yaml); }
                            catch (IOException failure) {
                                section.set(name + ".maps", board.maps);
                                throw new IllegalStateException("Could not save the new map ids to boards.yml", failure);
                            }
                            board = board.withMaps(maps);
                            runtime = new BoardRuntime(board, BoardsPlugin.content(plugin)::sign, BoardsPlugin.content(plugin)::compose, (b, v) -> BoardsPlugin.content(plugin).page(b, v, System.currentTimeMillis()), BoardsPlugin.content(plugin).checkTicks(board), personal);
                        }
                        for (int i = 0; i < board.maps.size(); i++) BoardsPlugin.attach(plugin, Bukkit.getMap(board.maps.get(i)), runtime, i);
                        Board framed = board;
                        boardChunks(framed, chunk -> restoreFrames(framed, chunk));
                    }
                    plugin.boards.put(name.toLowerCase(Locale.ROOT), runtime);
                    for (Board.Top top : board.tops()) {
                        String kind = Leaderboards.kind(top.source());
                        if (kind.isEmpty()) { plugin.getLogger().warning("Board '" + name + "': unknown ranking source '" + top.source() + "' (use stat:, placeholder:, objective:, minigames: or the namespace:key of another plugin's ranking)"); continue; }
                        plugin.rankingTops.putIfAbsent(top.source(), top);
                        if (kind.equals("objective") && !BoardThreads.taskParts(plugin).supports(TaskGroup.ServerFeature.SCOREBOARDS))
                            BoardThreads.taskParts(plugin).unsupported(plugin.owner, TaskGroup.ServerFeature.SCOREBOARDS, "Scoreboard rankings (objective:) on boards");
                        if (kind.equals("minigames")) plugin.courseSources.add(top.source());
                        else if (kind.equals("ranking")) plugin.rankingSources.add(top.source());
                        else if (!kind.equals("objective")) plugin.sampled.add(top.source());
                    }
                    for (Board.Click click : board.clicks) {
                        if (click.vote().isBlank()) continue;
                        String[] target = Polls.target(click.vote());
                        if (target == null) plugin.getLogger().warning("Board '" + name + "': vote '" + click.vote() + "' must look like poll:option (a-z, 0-9, _ and -)");
                        else {
                            plugin.boardPolls.add(target[0]);
                            if (!click.label().isBlank()) plugin.optionLabels.putIfAbsent(target[0] + ":" + target[1], click.label());
                        }
                    }
                } catch (RuntimeException broken) {
                    plugin.getLogger().log(Level.WARNING, "Board '" + name + "' in boards.yml is invalid and was skipped", broken);
                }
            }
        }
        if (plugin.packetMode && plugin.packets.count() > 0) plugin.tasks.timer(1, 1, () -> plugin.packets.tick((viewer, work) -> BoardThreads.onThread(plugin, viewer, work)));
        plugin.minigames.retain(plugin.courseSources);
        Set<String> viaCore = new HashSet<>(plugin.rankingSources);
        viaCore.addAll(plugin.courseSources);
        plugin.placeholderRankings.retain(viaCore);
        if (plugin.rankingsOn && (!plugin.sampled.isEmpty() || !plugin.courseSources.isEmpty() || !plugin.rankingSources.isEmpty())) {
            int seconds = Math.clamp(plugin.getConfig().getInt("leaderboards.sample-seconds", 60), 5, 3600);
            plugin.tasks.timer(40, seconds * 20L, BoardsPlugin.rankings(plugin)::sample);
            BoardsPlugin.rankings(plugin).seed();
        }
        // help and tab completion ask the switches live; only send online players their command list again
        if (before != null && !before.equals(plugin.switches)) {
            try { plugin.core.command().refresh(); }
            catch (RuntimeException failure) { plugin.getLogger().log(Level.WARNING, "Command list not sent again", failure); }
        }
    }

    /**
     * render-mode: auto (packets when Vystorm Core can show client-only map walls on this server, else item frames),
     * packets (same, with a warning when it falls back) or entities (always real item frames and maps).
     */
    void resolveRenderMode() {
        plugin.renderMode = plugin.getConfig().getString("render-mode", "auto").trim().toLowerCase(Locale.ROOT);
        if (!List.of("auto", "packets", "entities").contains(plugin.renderMode)) {
            plugin.getLogger().warning("render-mode '" + plugin.renderMode + "' is unknown (auto, packets or entities); using auto");
            plugin.renderMode = "auto";
        }
        plugin.packetMode = false;
        plugin.packetUnavailable = null;
        // packet-mode.enabled: false works like render-mode: entities
        if (plugin.renderMode.equals("entities") || !BoardsPlugin.on(plugin, Feature.PACKETS)) return;
        plugin.packetUnavailable = PacketBoards.unavailable(plugin.core.packages().clientDisplays());
        if (plugin.packetUnavailable == null) {
            if (plugin.packets == null) plugin.packets = new PacketBoards(plugin.owner, plugin.core.packages().clientDisplays());
            plugin.packetMode = true;
        }
        if (!plugin.packetMode && plugin.renderMode.equals("packets"))
            plugin.getLogger().warning("render-mode: packets is not available (" + plugin.packetUnavailable + "); boards use item frames.");
    }

    /** Packet mode: removes the board's real item frames (in loaded chunks, or in {@code only}). */
    int removeFrames(Board board, org.bukkit.Chunk only) {
        int removed = 0;
        for (List<ItemFrame> here : BoardFrames.frames(board, only, plugin.boardKey).values()) for (ItemFrame frame : here) { frame.remove(); removed++; }
        if (removed > 0) plugin.getLogger().info("Board '" + board.name + "' runs as packets: removed " + removed + " item frames (they come back with render-mode: entities).");
        return removed;
    }

    void restoreFrames(Board board, org.bukkit.Chunk only) {
        BoardFrames.restore(board, only, plugin.boardKey, plugin.getLogger(), BoardsPlugin.on(plugin, Feature.FRAME_PROTECTION));
    }

    void reconcileFrames(java.util.Collection<? extends Entity> entities) {
        for (Entity entity : entities) {
            if (!(entity instanceof ItemFrame frame)) continue;
            String name = frame.getPersistentDataContainer().get(plugin.boardKey, PersistentDataType.STRING);
            if (name == null) continue;
            boolean protect = BoardsPlugin.on(plugin, Feature.FRAME_PROTECTION);
            if (frame.isFixed() != protect) frame.setFixed(protect);
            if (frame.isInvulnerable() != protect) frame.setInvulnerable(protect);
            if (!BoardsPlugin.on(plugin, Feature.BOARDS)) continue;
            String key = name.toLowerCase(Locale.ROOT);
            if (plugin.invalidLayouts.contains(key)) continue;
            Board layout = plugin.savedLayouts.get(key);
            var pos = frame.getLocation();
            if (layout == null || !layout.world.equals(frame.getWorld().getName())
                    || layout.tileAt(pos.getBlockX(), pos.getBlockY(), pos.getBlockZ()) < 0) frame.remove();
        }
    }

    /**
     * Frame work for a board: here for all loaded chunks at once ({@code null}); on Folia once per loaded chunk of the
     * board, on the thread of that chunk's region.
     */
    void boardChunks(Board board, java.util.function.Consumer<org.bukkit.Chunk> work) {
        if (plugin.tasks == null || !BoardThreads.taskParts(plugin).regionThreaded()) { work.accept(null); return; }
        World world = Bukkit.getWorld(board.world);
        if (world == null) return;
        for (int[] chunk : BoardStore.chunksOf(board)) {
            int cx = chunk[0], cz = chunk[1];
            plugin.tasks.region(world, cx, cz, () -> { if (world.isChunkLoaded(cx, cz)) work.accept(world.getChunkAt(cx, cz)); });
        }
    }

    /**
     * Reads boards.yml; null (with a console error) when it has a YAML error. Callers must then not write it, otherwise
     * every board in it would be lost; the file is left in place so the admin can fix it and run /boards reload.
     */
    YamlConfiguration readBoards() {
        try { plugin.boardsProblem = null; return BoardStore.readStrict(plugin.boardsFile); }
        catch (IOException | org.bukkit.configuration.InvalidConfigurationException broken) {
            String syntax = plugin.core.data().yaml().problem(plugin.boardsFile);
            plugin.boardsProblem = syntax != null ? syntax : String.valueOf(broken.getMessage()).strip();
            plugin.getLogger().log(Level.SEVERE, "boards.yml could not be read; live boards are retained and /boards create|remove are refused"
                    + " so the file is not overwritten. Fix it and run /boards reload.", broken);
            return null;
        }
    }

    /** Reads a data file; null when it does not exist or is broken (then it is kept as it is and never overwritten). */
    YamlConfiguration readData(File file) {
        if (!file.exists()) return null;
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
            return yaml;
        } catch (IOException | org.bukkit.configuration.InvalidConfigurationException broken) {
            plugin.unreadable.add(file);
            plugin.getLogger().log(Level.SEVERE, file.getName() + " could not be read and will not be overwritten until it is fixed (run /boards reload after fixing)", broken);
            return null;
        }
    }

    void retryUnreadable() {
        for (File file : Set.copyOf(plugin.unreadable)) {
            var repaired = readData(file);
            if (repaired == null) continue;
            if (file.equals(plugin.cooldownFile)) plugin.cooldowns.load(repaired, System.currentTimeMillis());
            else if (file.equals(plugin.pollsFile)) plugin.polls.load(repaired);
            else if (file.equals(plugin.guestbooksFile)) plugin.guestbooks.load(repaired);
            else if (file.equals(plugin.leaderboardsFile)) plugin.leaderboards.load(repaired);
            plugin.unreadable.remove(file);
        }
    }

    void saveData() {
        if (plugin.cooldowns != null && plugin.cooldowns.dirty() && write(plugin.cooldownFile, plugin.cooldowns.save(System.currentTimeMillis()))) plugin.cooldowns.saved();
        if (plugin.leaderboards.dirty() && !write(plugin.leaderboardsFile, plugin.leaderboards.save())) plugin.leaderboards.markDirty();
        if (plugin.polls.dirty() && !write(plugin.pollsFile, plugin.polls.save())) plugin.polls.markDirty();
        if (plugin.guestbooks != null && plugin.guestbooks.dirty() && !write(plugin.guestbooksFile, plugin.guestbooks.save())) plugin.guestbooks.markDirty();
    }

    boolean write(File file, YamlConfiguration yaml) {
        if (file == null || plugin.unreadable.contains(file)) return false;
        try { plugin.core.data().files().write(file.toPath(), yaml); return true; }
        catch (IOException failure) { plugin.getLogger().log(Level.WARNING, "Could not save " + file.getName(), failure); return false; }
    }

    /** Saves changed rankings and votes a few seconds later (many changes in a row are written once). */
    void scheduleSave() {
        if (plugin.savePending || !(plugin.cooldowns != null && plugin.cooldowns.dirty() || plugin.leaderboards.dirty() || plugin.polls.dirty() || (plugin.guestbooks != null && plugin.guestbooks.dirty()))) return;
        plugin.savePending = true;
        plugin.tasks.later(100, () -> { plugin.savePending = false; saveData(); });
    }

    /** An empty configuration when the file does not exist; throws instead of returning empty when it is unreadable. */
    static YamlConfiguration readStrict(File file) throws IOException, org.bukkit.configuration.InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        if (file.exists()) yaml.load(file);
        return yaml;
    }

    /** The chunks (x, z) the frames of a board stand in. */
    static List<int[]> chunksOf(Board board) {
        Set<Long> seen = new HashSet<>();
        List<int[]> out = new ArrayList<>();
        for (int i = 0; i < board.width * board.height; i++) {
            int[] at = Geometry.tile(board.x, board.y, board.z, board.facingX, board.facingZ, i % board.width, i / board.width);
            int cx = at[0] >> 4, cz = at[2] >> 4;
            if (seen.add(((long) cx << 32) ^ (cz & 0xffffffffL))) out.add(new int[]{cx, cz});
        }
        return out;
    }
}
