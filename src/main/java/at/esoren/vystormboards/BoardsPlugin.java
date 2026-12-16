package at.esoren.vystormboards;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.compat.dialog.*;
import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStages;
import Vystorm.vystorm_core.commands.Arg;
import Vystorm.vystorm_core.commands.CommandContext;
import Vystorm.vystorm_core.commands.CommandSpec;
import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.schedule.TaskGroup;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.MapInitializeEvent;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.util.Vector;

/**
 * Vystorm Boards: dynamic billboards made of item frames and maps. Boards show images, MiniMessage texts with
 * placeholders (built-in and PlaceholderAPI), player faces and coloured shapes, can differ per viewer and run
 * commands when clicked. Defined in boards.yml; {@code /boards create} hangs a new one on the wall you look at.
 */
public final class BoardsPlugin implements Listener {
    private final JavaPlugin owner;

    BoardsPlugin(JavaPlugin owner) { this.owner = owner; }
    JavaPlugin owner() { return owner; }
    java.util.logging.Logger getLogger() { return owner.getLogger(); }
    org.bukkit.configuration.file.FileConfiguration getConfig() { return owner.getConfig(); }
    File getDataFolder() { return owner.getDataFolder(); }
    boolean isEnabled() { return owner.isEnabled(); }
    void reloadConfig() { owner.reloadConfig(); }

    /** The Core hub; set first thing in onEnable. */
    private API core;
    private Lang lang;
    private BoardFlags flags;


    boolean admin(Player player) {
        return isEnabled() && player.isOnline() && player.hasPermission(NewBoardPanel.PERMISSION) && on(Feature.BOARDS);
    }

    DialogButton choice(Component label, Runnable action) {
        return new DialogButton(label, (who, response) -> action.run());
    }

    void choices(Player player, Component title, List<DialogBody> body, List<DialogButton> buttons,
                 java.util.function.Predicate<Player> valid, Runnable cancel) {
        core.dialogs().open(owner, player, new DialogRequest(title, body, List.of(), buttons, valid, cancel));
    }

    void input(Player player, String title, String label, String initial, int limit,
               java.util.function.Consumer<String> apply, Runnable cancel, java.util.function.Predicate<Player> valid) {
        var field = DialogInput.text("value", lang.component(player, label)).initial(initial).maxLength(limit).build();
        var submit = new DialogButton(lang.component(player, "new-board.apply"), (who, response) -> {
            if (valid.test(who)) apply.accept(java.util.Objects.toString(response.getText("value"), ""));
        });
        core.dialogs().open(owner, player, new DialogRequest(lang.component(player, title), List.of(), List.of(field),
                List.of(submit), valid, cancel));
    }

    private void confirm(CommandSender sender, Component detail, Runnable apply) {
        if (sender instanceof Player player) {
            choices(player, lang.component(player, "qol.confirm"), List.of(DialogBody.plainMessage(detail)),
                    List.of(choice(lang.component(player, "qol.confirm"), () -> { if (admin(player)) apply.run(); })),
                    this::admin, () -> {});
        } else {
            apply.run();
        }
    }

    void confirmPending(CommandSender sender) {
        lang.send(sender, "qol.expired"); // Compatibility with old chat buttons.
    }

    private BoardFlags flags() { return flags == null ? BoardFlags.NONE : flags; }
    private MapColors colors;
    private Assets assets;
    private Composer composer;
    private BoardEditor editor;
    /** Menu "New board" (1.22.0); null when Core refused the panel. */
    private NewBoardPanel newBoard;
    private File boardsFile;
    private NamespacedKey boardKey;
    // on Folia the boards are drawn and clicked on the threads of all players who see them: thread-safe maps; boards
    // keeps the boards.yml order (copy-on-write snapshot, changed only on load and edits)
    private final Map<String, BoardRuntime> boards = new CopyOnWriteMap<>();
    private final Map<Integer, BoardRuntime.Tile> tilesByMap = new java.util.concurrent.ConcurrentHashMap<>();
    record Hit(BoardRuntime runtime, int index, long time) {}
    private final Map<UUID, Hit> lastClick = java.util.Collections.synchronizedMap(new HashMap<>());
    /** When a player last dropped an item: the client swings its arm for that too, which is no click on a board. */
    private final Map<UUID, Long> lastDrop = java.util.Collections.synchronizedMap(new HashMap<>());
    private final ClickCooldowns cooldowns = new ClickCooldowns();
    private final PageNavigation navigation = new PageNavigation();
    private static final java.util.regex.Pattern PAPI_TOKEN = java.util.regex.Pattern.compile("%[^%\\s]+%");
    private Map<String, String> optionLabels = Map.of();
    private Map<String, Board> savedLayouts = Map.of();
    private Set<String> invalidLayouts = Set.of();
    private Method papi;
    private int fps = 4;
    private TaskGroup tasks;
    private final Leaderboards leaderboards = new Leaderboards();
    private final Polls polls = new Polls();
    private final Guestbooks guestbooks = new Guestbooks();
    private long nextGuestbookPrune;
    private final Map<String, Long> guestbookCooldowns = java.util.Collections.synchronizedMap(new HashMap<>());
    private File cooldownFile;
    private File leaderboardsFile, pollsFile, guestbooksFile;
    /** Data files that failed to load: never overwritten, so a typo cannot wipe rankings or votes. */
    private final Set<File> unreadable = java.util.Collections.synchronizedSet(new HashSet<>());
    private volatile boolean savePending;
    private boolean rankingsOn, pollsOn, allowChange, seedOffline, playerMenuOn;
    /** Feature switches read in load(): world-clock.enabled, page-editor.enabled and snapshot-photos.enabled set to false. */
    private boolean clockOff, editorOff, photosOff;
    private int maxPlayers = 1000;
    /** Ranking sources in use (first top element per source), stat/placeholder sources that get sampled. */
    private final Map<String, Board.Top> rankingTops = new LinkedHashMap<>();
    private final Set<String> sampled = new HashSet<>();
    /** minigames:COURSE sources in use: read from Vystorm Minigames on the same timer as the sampled ones. */
    private Set<String> courseSources = new HashSet<>();
    private MinigamesSource minigames = new MinigamesSource(Bukkit::getServicesManager, this::getLogger);
    /** namespace:key sources in use: rankings of other plugins, read through Vystorm Core's placeholders on the same timer. */
    private Set<String> rankingSources = new HashSet<>();
    /** minigames: sources that Vystorm Minigames declares as Core rankings at the last sample (read like namespace:key). */
    private Set<String> coreCourses = Set.of();
    private PlaceholderRankings placeholderRankings = new PlaceholderRankings(this::rankingReader, this::getLogger);
    private RankingReader rankingReader;
    private boolean rankingReaderChecked;
    private final Set<String> badSources = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Poll ids used by click areas on the boards (shown in /boards poll before the first vote). */
    private final Set<String> boardPolls = new java.util.TreeSet<>();
    private record Cached(List<Leaderboards.Ranked> ranking, long at) {}
    private final Map<String, Cached> objectiveCache = new java.util.concurrent.ConcurrentHashMap<>();
    private BukkitTask seeding;
    /** render-mode as configured (auto, packets, entities) and whether boards currently run as Core packet walls. */
    private String renderMode = "auto";
    private boolean packetMode;
    private String packetUnavailable;
    private PacketBoards packets;
    /** Every feature switch as read in load(); all on until the first load (and in tests that build the plugin by hand). */
    private Feature.Switches switches;

    void onEnable() {
        core = CoreApi.api().orElseThrow();

        core.admin().updates().spigot(owner, 140052);
        owner.saveDefaultConfig();
        lang = core.lang().register(owner);
        registerTutorial();
        boardKey = new NamespacedKey(owner, "board");
        colors = new MapColors();
        File images = new File(getDataFolder(), "images");
        if (!images.isDirectory() && images.mkdirs()) owner.saveResource("images/vystorm-logo.png", false);
        tasks = core.tasks().of(owner, "boards");
        TaskGroup assetTasks = tasks;
        assets = new Assets(owner, core.compat().platform(), images.toPath(), colors, () -> boards.values().forEach(BoardRuntime::invalidate),
                new Assets.Work() {
                    @Override public void async(Runnable work) { assetTasks.async(work); }
                    @Override public void now(Runnable work) { assetTasks.now(work); }
                });
        composer = new Composer(assets, assets::face);
        boardsFile = new File(getDataFolder(), "boards.yml");
        if (!boardsFile.exists()) owner.saveResource("boards.yml", false);
        leaderboardsFile = new File(getDataFolder(), "leaderboards.yml");
        pollsFile = new File(getDataFolder(), "polls.yml");
        YamlConfiguration saved = readData(leaderboardsFile);
        if (saved != null) leaderboards.load(saved);
        cooldownFile = new File(getDataFolder(), "cooldowns.yml");
        saved = readData(cooldownFile);
        if (saved != null) cooldowns.load(saved, System.currentTimeMillis());
        saved = readData(pollsFile);
        if (saved != null) polls.load(saved);
        guestbooksFile = new File(getDataFolder(), "guestbooks.yml");
        saved = readData(guestbooksFile);
        if (saved != null) guestbooks.load(saved);
        composer.rankings(new Composer.Rankings() {
            @Override public List<Leaderboards.Ranked> ranking(String source, boolean lowest) { return BoardsPlugin.this.ranking(source, lowest); }
            @Override public String empty(String source) { return emptyRanking(source); }
            @Override public Board.Top effective(Board.Top top) { return BoardsPlugin.this.effective(top); }
        });
        load();
        editor = new BoardEditor(this, core, boardsFile.toPath());
        editor.registerPanel();
        editor.previewEvents(core.priority().stages());
        try { newBoard = NewBoardPanel.register(this, core); }
        catch (RuntimeException failure) { getLogger().fine("New board menu unavailable; /boards create still works: " + failure); }
        owner.getServer().getPluginManager().registerEvents(editor, owner);
        owner.getServer().getPluginManager().registerEvents(this, owner);
        handleSharedEvents(core.priority().stages());
        core.settings().config().register(owner, "config.yml", this::load);
        core.settings().config().registerAll(owner, this::load);
        declareSwitches(core.settings().config(), owner, lang);
        try { registerPlaceholders(core.placeholders()); }
        catch (RuntimeException failure) { getLogger().log(Level.WARNING, "Placeholders not registered", failure); }
        registerCommands();
        BoardsMenuEntries.register(this, core);
    }

    // ------------------------------------------------------------------ threads (Folia: one thread per region)

    /** Work about a player or entity on its thread: inline when already there (always on Paper), without tasks (tests) also inline. */
    static boolean onThread(BoardsPlugin plugin, Entity entity, Runnable work) {
        TaskGroup group = plugin == null ? null : plugin.tasks;
        if (group == null) { work.run(); return true; }
        return group.runFor(entity, work);
    }

    /** Work for a player one tick later on his thread (menus open after the click event); inline without tasks (tests). */
    static void nextTick(BoardsPlugin plugin, Player player, Runnable work) {
        TaskGroup group = plugin == null ? null : plugin.tasks;
        if (group == null) { work.run(); return; }
        group.entity(player, work);
    }

    /** Whether this thread may touch the entity: always on Paper, on Folia only the thread of its region. */
    static boolean owns(Entity entity) { return !TaskGroup.regionThreaded() || TaskGroup.owns(entity); }

    /** Work for a player after {@code delay} ticks on his thread; when he has left by then, the same work without him. */
    static void laterFor(BoardsPlugin plugin, Player player, long delay, Runnable work) {
        TaskGroup group = plugin == null ? null : plugin.tasks;
        if (group != null) group.entityLater(player, delay, work, work);
    }

    /** Work about a place on the thread that owns it (Folia), else right here. */
    static void atPlace(BoardsPlugin plugin, Location at, Runnable work) {
        TaskGroup group = plugin == null ? null : plugin.tasks;
        if (group == null || at == null || !TaskGroup.regionThreaded() || TaskGroup.owns(at)) work.run();
        else group.region(at, work);
    }

    /** Every online player, on Folia each on his own thread; while disabling on Folia nobody (players cannot be touched then). */
    static void eachPlayer(BoardsPlugin plugin, java.util.function.Consumer<Player> work) {
        TaskGroup group = plugin == null ? null : plugin.tasks;
        if (group != null && TaskGroup.regionThreaded()) {
            if (plugin.owner.isEnabled()) group.eachPlayer(work);
            return;
        }
        for (Player player : List.copyOf(Bukkit.getOnlinePlayers())) work.accept(player);
    }

    /** A board click command through Core: the console on the global thread, a player's on his own (Folia). */
    static java.util.concurrent.CompletableFuture<Boolean> runCommand(BoardsPlugin plugin, Player player, String command, boolean console) {
        TaskGroup group = plugin == null ? null : plugin.tasks;
        if (group == null) return java.util.concurrent.CompletableFuture.completedFuture(
                console ? Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command) : player.performCommand(command));
        return console ? group.console(command) : group.command(player, command);
    }

    /**
     * Frame work for a board: here for all loaded chunks at once ({@code null}); on Folia once per loaded chunk of the
     * board, on the thread of that chunk's region.
     */
    private void boardChunks(Board board, java.util.function.Consumer<org.bukkit.Chunk> work) {
        if (tasks == null || !TaskGroup.regionThreaded()) { work.accept(null); return; }
        World world = Bukkit.getWorld(board.world);
        if (world == null) return;
        for (int[] chunk : chunksOf(board)) {
            int cx = chunk[0], cz = chunk[1];
            tasks.region(world, cx, cz, () -> { if (world.isChunkLoaded(cx, cz)) work.accept(world.getChunkAt(cx, cz)); });
        }
    }

    /** The chunks (x, z) the frames of a board stand in. */
    private static List<int[]> chunksOf(Board board) {
        Set<Long> seen = new HashSet<>();
        List<int[]> out = new ArrayList<>();
        for (int i = 0; i < board.width * board.height; i++) {
            int[] at = Geometry.tile(board.x, board.y, board.z, board.facingX, board.facingZ, i % board.width, i / board.width);
            int cx = at[0] >> 4, cz = at[2] >> 4;
            if (seen.add(((long) cx << 32) ^ (cz & 0xffffffffL))) out.add(new int[]{cx, cz});
        }
        return out;
    }

    /** Adds the owner-scoped tutorial entry in Core. */
    void registerTutorial() {
        if (!getConfig().getBoolean(Feature.TUTORIAL.path, true)) return;
        try { core.registerTutorial(owner()); } catch (RuntimeException noTutorial) { getLogger().fine("Tutorial not registered: " + noTutorial); }
    }

    /** Every switch in /vadmin features with its one-line description in the admin's language. */
    static void declareSwitches(Vystorm.vystorm_core._uiMethods.settings.ConfigEditorInterface config, org.bukkit.plugin.Plugin plugin, Lang lang) {
        config.label(plugin, "number-source-locale", lang.ref("number-locale-name"), lang.ref("number-locale-help"));
        config.label(plugin, "guestbooks.global-cooldown-seconds", lang.ref("book-global-name"), lang.ref("book-global-help"));
        config.label(plugin, "animated-images.overflow", lang.ref("gif-limit-name"), lang.ref("gif-limit-help"));
        for (Feature feature : Feature.values()) {
            config.feature(plugin, feature.path, lang.ref(feature.label()), lang.ref(feature.description()));
        }
    }

    /** Registers /boards once; the subcommands of switched-off features stay out of help and tab completion (asked live). */
    private void registerCommands() {
        core.command().register(owner, lang, commandSpec(this));
    }

    /** The namespace {@code boards} with the values of polls, guestbooks and rankings (server thread; empty when switched off). */
    void registerPlaceholders(Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderInterface registry) {
        BoardsPlaceholders.register(registry, owner, new BoardsPlaceholders.Source() {
            @Override public boolean on(Feature feature) { return BoardsPlugin.this.on(feature); }
            @Override public Polls polls() { return polls; }
            @Override public Guestbooks guestbooks() { return guestbooks; }
            @Override public java.util.Collection<String> rankingSources() { return rankingTops.keySet(); }
            @Override public List<Leaderboards.Ranked> ranking(String source) { return BoardsPlugin.this.ranking(source, lowest(source)); }
            @Override public String format(String source, double value) { return BoardsPlugin.this.format(source, value); }
            @Override public int boards() { return boards.size(); }
        }, key -> lang == null ? key : lang.ref(key));
    }

    // ------------------------------------------------------------------ feature switches

    private Feature.Switches switches() { return switches == null ? Feature.Switches.without() : switches; }

    private boolean on(Feature feature) { return switches().on(feature); }

    /** True (and the shared off message sent) when {@code feature} or one it depends on is switched off. */
    private boolean off(CommandSender sender, Feature... features) {
        for (Feature feature : features) {
            if (on(feature)) continue;
            lang.send(sender, "feature-off");
            return true;
        }
        return false;
    }

    public void onDisable() {
        if (editor != null) editor.close();
        if (newBoard != null) { try { newBoard.close(); } catch (RuntimeException ignored) { } newBoard = null; }
        if (tasks != null) tasks.close();
        saveData();
        if (packets != null) packets.clear();
        for (var entry : tilesByMap.entrySet()) {
            MapView view = Bukkit.getMap(entry.getKey());
            if (view != null) view.removeRenderer(entry.getValue());
        }
        tilesByMap.clear();
        boards.clear();
    }

    /** The YAML error of config.yml found by the last load ("line L, column C: ..."), null when it parsed. */
    private String configProblem, boardsProblem;
    private boolean configLoaded;

    /**
     * Reads config.yml for start and reload. A file with a YAML error is left byte-identical and the error logged once;
     * false is returned so that a reload keeps the last good settings and boards (Bukkit would hand back the jar defaults).
     */
    boolean readConfig() {
        configProblem = YamlCheck.problem(new File(getDataFolder(), "config.yml"));
        if (configProblem != null) {
            getLogger().severe("config.yml has a YAML error at " + configProblem + ". The file was left unchanged; "
                    + (configLoaded ? "the last working settings stay in use." : "the default settings are used.") + " Fix it and run /boards reload.");
            return false;
        }
        reloadConfig();
        return true;
    }

    private void load() {
        if (!readConfig() && configLoaded) return;
        boardsProblem = null;
        boolean readLayouts = Feature.Switches.read(getConfig()).on(Feature.BOARDS);
        YamlConfiguration yaml = readLayouts ? readBoards() : null;
        if (readLayouts && yaml == null) return;
        Map<String, Board> layouts = new LinkedHashMap<>();
        Set<String> invalidNames = new HashSet<>();
        ConfigurationSection replacement = yaml == null ? null : yaml.getConfigurationSection("boards");
        if (replacement != null) for (String name : replacement.getKeys(false)) {
            try { layouts.put(name.toLowerCase(Locale.ROOT), Board.read(name, replacement.getConfigurationSection(name))); }
            catch (RuntimeException invalid) {
                boardsProblem = name + ": " + invalid.getMessage();
                getLogger().warning("boards.yml: " + boardsProblem);
                if (configLoaded || !boards.isEmpty()) return;
                invalidNames.add(name.toLowerCase(Locale.ROOT));
            }
        }
        configLoaded = true;
        if (readLayouts) navigation.reconcile(savedLayouts, layouts);
        savedLayouts = layouts;
        invalidLayouts = invalidNames;
        retryUnreadable();
        if (lang != null) {
            lang.reload();
            flags = BoardFlags.load(CoreApi.has("area-flags"), core, owner, lang);
        }
        assets.clear();
        fps = Math.clamp(getConfig().getInt("animation-fps", 4), 1, 10);
        composer.maxFps(fps);
        composer.numberLocale = Locale.forLanguageTag(getConfig().getString("number-source-locale", "en-US").replace('_', '-'));
        Feature.Switches before = switches;
        switches = Feature.Switches.read(getConfig());
        composer.switches(switches);
        if (before != null && before.on(Feature.TUTORIAL) != on(Feature.TUTORIAL)) {
            if (on(Feature.TUTORIAL)) registerTutorial();
            else try { core.gui().unregisterMenu(owner, "tutorial"); }
            catch (LinkageError olderCore) { getLogger().warning("This Core version requires a restart to hide the tutorial."); }
        }
        boolean master = on(Feature.BOARDS);
        rankingsOn = master && on(Feature.RANKINGS);
        seedOffline = on(Feature.OFFLINE_STATS);
        playerMenuOn = on(Feature.RANKINGS_MENU);
        maxPlayers = Math.clamp(getConfig().getInt("leaderboards.max-players", 1000), 10, 100_000);
        pollsOn = master && on(Feature.POLLS);
        if (polls.deadlinesOn() && !on(Feature.POLL_DEADLINES) && !polls.reopening().isEmpty())
            getLogger().info("Disabling poll deadlines will reopen: " + String.join(", ", polls.reopening()));
        polls.deadlines(on(Feature.POLL_DEADLINES));
        allowChange = on(Feature.VOTE_CHANGE);
        clockOff = !on(Feature.CLOCK);
        navigation.enabled(on(Feature.NAVIGATION));
        editorOff = !master || !on(Feature.EDITOR);
        photosOff = !on(Feature.PHOTOS);
        if (editorOff && editor != null) editor.endSessions();
        saveData();
        tasks.cancel();
        savePending = false;
        seeding = null;
        objectiveCache.clear();
        badSources.clear();
        papi = null;
        if (on(Feature.PLACEHOLDERAPI) && Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            try {
                papi = Class.forName("me.clip.placeholderapi.PlaceholderAPI", true, Bukkit.getPluginManager().getPlugin("PlaceholderAPI").getClass().getClassLoader())
                        .getMethod("setPlaceholders", OfflinePlayer.class, String.class);
            } catch (ReflectiveOperationException | RuntimeException failure) {
                getLogger().warning("PlaceholderAPI found but not usable: " + failure);
            }
        }
        for (var entry : tilesByMap.entrySet()) {
            MapView view = Bukkit.getMap(entry.getKey());
            if (view != null) view.removeRenderer(entry.getValue());
        }
        tilesByMap.clear();
        lastClick.clear();
        if (packets != null) packets.clear();
        boards.clear();
        rankingTops.clear();
        sampled.clear();
        // tests build the plugin without field initialisers: create the Minigames parts here when missing
        if (courseSources == null) courseSources = new HashSet<>();
        if (minigames == null) minigames = new MinigamesSource(Bukkit::getServicesManager, this::getLogger);
        if (rankingSources == null) rankingSources = new HashSet<>();
        if (coreCourses == null) coreCourses = Set.of();
        if (placeholderRankings == null) placeholderRankings = new PlaceholderRankings(this::rankingReader, this::getLogger);
        courseSources.clear();
        rankingSources.clear();
        boardPolls.clear();
        optionLabels = new HashMap<>();
        resolveRenderMode();
        double configuredDistance = getConfig().getDouble("packet-view-distance", 48);
        double viewDistance = Double.isFinite(configuredDistance) ? Math.clamp(configuredDistance, 8, 256) : 48;
        // boards.enabled off: no board is read, drawn or clickable; boards.yml and the item frames on the walls stay

        ConfigurationSection section = yaml == null ? null : yaml.getConfigurationSection("boards");
        boolean personal = on(Feature.PER_PLAYER);
        // on Folia no thread may scan every world: frames are checked as their chunks load (onEntitiesLoad)
        if (tasks == null || !TaskGroup.regionThreaded())
            for (World world : Bukkit.getWorlds()) reconcileFrames(world.getEntitiesByClass(ItemFrame.class));
        if (section != null) {
            for (String name : section.getKeys(false)) {
                try {
                    Board board = layouts.get(name.toLowerCase(Locale.ROOT));
                    if (board == null) continue;
                    BoardRuntime runtime = new BoardRuntime(board, this::sign, this::compose, (b, v) -> page(b, v, System.currentTimeMillis()), checkTicks(board), personal);
                    if (packetMode && packets.open(runtime, viewDistance, this::click)) {
                        // packet wall confirmed: the real frames go (they are re-hung from boards.yml in entity mode)
                        Board packetBoard = board;
                        boardChunks(packetBoard, chunk -> removeFrames(packetBoard, chunk));
                    } else {
                        if (packetMode) getLogger().warning("Board '" + name + "' could not be shown by packets; it keeps its item frames.");
                        if (board.maps.size() != board.width * board.height || board.maps.stream().anyMatch(id -> Bukkit.getMap(id) == null)) {
                            World world = Bukkit.getWorld(board.world);
                            if (world == null) throw new IllegalArgumentException("world '" + board.world + "' is not loaded");
                            List<Integer> maps = new ArrayList<>();
                            for (int i = 0; i < board.width * board.height; i++) {
                                Integer old = i < board.maps.size() ? board.maps.get(i) : null;
                                maps.add(old != null && Bukkit.getMap(old) != null ? old : Bukkit.createMap(world).getId());
                            }
                            section.set(name + ".maps", maps);
                            try { core.data().files().write(boardsFile.toPath(), yaml); }
                            catch (IOException failure) {
                                section.set(name + ".maps", board.maps);
                                throw new IllegalStateException("Could not save the new map ids to boards.yml", failure);
                            }
                            board = board.withMaps(maps);
                            runtime = new BoardRuntime(board, this::sign, this::compose, (b, v) -> page(b, v, System.currentTimeMillis()), checkTicks(board), personal);
                        }
                        for (int i = 0; i < board.maps.size(); i++) attach(Bukkit.getMap(board.maps.get(i)), runtime, i);
                        Board framed = board;
                        boardChunks(framed, chunk -> restoreFrames(framed, chunk));
                    }
                    boards.put(name.toLowerCase(Locale.ROOT), runtime);
                    for (Board.Top top : board.tops()) {
                        String kind = Leaderboards.kind(top.source());
                        if (kind.isEmpty()) { getLogger().warning("Board '" + name + "': unknown ranking source '" + top.source() + "' (use stat:, placeholder:, objective:, minigames: or the namespace:key of another plugin's ranking)"); continue; }
                        rankingTops.putIfAbsent(top.source(), top);
                        if (kind.equals("objective") && !TaskGroup.supports(TaskGroup.ServerFeature.SCOREBOARDS))
                            TaskGroup.unsupported(owner, TaskGroup.ServerFeature.SCOREBOARDS, "Scoreboard rankings (objective:) on boards");
                        if (kind.equals("minigames")) courseSources.add(top.source());
                        else if (kind.equals("ranking")) rankingSources.add(top.source());
                        else if (!kind.equals("objective")) sampled.add(top.source());
                    }
                    for (Board.Click click : board.clicks) {
                        if (click.vote().isBlank()) continue;
                        String[] target = Polls.target(click.vote());
                        if (target == null) getLogger().warning("Board '" + name + "': vote '" + click.vote() + "' must look like poll:option (a-z, 0-9, _ and -)");
                        else {
                            boardPolls.add(target[0]);
                            if (!click.label().isBlank()) optionLabels.putIfAbsent(target[0] + ":" + target[1], click.label());
                        }
                    }
                } catch (RuntimeException broken) {
                    getLogger().log(Level.WARNING, "Board '" + name + "' in boards.yml is invalid and was skipped", broken);
                }
            }
        }
        if (packetMode && packets.count() > 0) tasks.timer(1, 1, () -> packets.tick((viewer, work) -> onThread(this, viewer, work)));
        minigames.retain(courseSources);
        Set<String> viaCore = new HashSet<>(rankingSources);
        viaCore.addAll(courseSources);
        placeholderRankings.retain(viaCore);
        if (rankingsOn && (!sampled.isEmpty() || !courseSources.isEmpty() || !rankingSources.isEmpty())) {
            int seconds = Math.clamp(getConfig().getInt("leaderboards.sample-seconds", 60), 5, 3600);
            tasks.timer(40, seconds * 20L, this::sample);
            seed();
        }
        // help and tab completion ask the switches live; only send online players their command list again
        if (before != null && !before.equals(switches)) {
            try { core.command().refresh(); }
            catch (RuntimeException failure) { getLogger().log(Level.WARNING, "Command list not sent again", failure); }
        }
    }

    // ------------------------------------------------------------------ render mode (item frames or Core packets)

    /**
     * render-mode: auto (packets when Vystorm Core can show client-only map walls on this server, else item frames),
     * packets (same, with a warning when it falls back) or entities (always real item frames and maps).
     */
    private void resolveRenderMode() {
        renderMode = getConfig().getString("render-mode", "auto").trim().toLowerCase(Locale.ROOT);
        if (!List.of("auto", "packets", "entities").contains(renderMode)) {
            getLogger().warning("render-mode '" + renderMode + "' is unknown (auto, packets or entities); using auto");
            renderMode = "auto";
        }
        packetMode = false;
        packetUnavailable = null;
        // packet-mode.enabled: false works like render-mode: entities
        if (renderMode.equals("entities") || !on(Feature.PACKETS)) return;
        packetUnavailable = PacketBoards.unavailable(core.packages().clientDisplays());
        if (packetUnavailable == null) {
            if (packets == null) packets = new PacketBoards(owner, core.packages().clientDisplays());
            packetMode = true;
        }
        if (!packetMode && renderMode.equals("packets"))
            getLogger().warning("render-mode: packets is not available (" + packetUnavailable + "); boards use item frames.");
    }

    /** Packet mode: removes the board's real item frames (in loaded chunks, or in {@code only}). */
    private int removeFrames(Board board, org.bukkit.Chunk only) {
        int removed = 0;
        for (List<ItemFrame> here : BoardFrames.frames(board, only, boardKey).values()) for (ItemFrame frame : here) { frame.remove(); removed++; }
        if (removed > 0) getLogger().info("Board '" + board.name + "' runs as packets: removed " + removed + " item frames (they come back with render-mode: entities).");
        return removed;
    }

    private void restoreFrames(Board board, org.bukkit.Chunk only) {
        BoardFrames.restore(board, only, boardKey, getLogger(), on(Feature.FRAME_PROTECTION));
    }

    private void reconcileFrames(java.util.Collection<? extends Entity> entities) {
        for (Entity entity : entities) {
            if (!(entity instanceof ItemFrame frame)) continue;
            String name = frame.getPersistentDataContainer().get(boardKey, PersistentDataType.STRING);
            if (name == null) continue;
            boolean protect = on(Feature.FRAME_PROTECTION);
            if (frame.isFixed() != protect) frame.setFixed(protect);
            if (frame.isInvulnerable() != protect) frame.setInvulnerable(protect);
            if (!on(Feature.BOARDS)) continue;
            String key = name.toLowerCase(Locale.ROOT);
            if (invalidLayouts.contains(key)) continue;
            Board layout = savedLayouts.get(key);
            var pos = frame.getLocation();
            if (layout == null || !layout.world.equals(frame.getWorld().getName())
                    || layout.tileAt(pos.getBlockX(), pos.getBlockY(), pos.getBlockZ()) < 0) frame.remove();
        }
    }

    /** Chunks loading later: drop board frames in packet mode, re-hang missing ones in entity mode (next tick). */
    @EventHandler
    public void onEntitiesLoad(org.bukkit.event.world.EntitiesLoadEvent event) {
        org.bukkit.Chunk chunk = event.getChunk();
        List<BoardRuntime> here = new ArrayList<>();
        for (BoardRuntime runtime : boards.values()) {
            Board b = runtime.board;
            if (!b.world.equals(chunk.getWorld().getName())) continue;
            for (int i = 0; i < b.width * b.height; i++) {
                int[] at = Geometry.tile(b.x, b.y, b.z, b.facingX, b.facingZ, i % b.width, i / b.width);
                if (at[0] >> 4 == chunk.getX() && at[2] >> 4 == chunk.getZ()) { here.add(runtime); break; }
            }
        }
        if (configLoaded) reconcileFrames(event.getEntities());
        if (here.isEmpty()) return;
        tasks.regionLater(new Location(chunk.getWorld(), chunk.getX() << 4, 0, chunk.getZ() << 4), 1, () -> {
            if (!chunk.isLoaded()) return;
            for (BoardRuntime runtime : here) {
                if (boards.get(runtime.board.name.toLowerCase(Locale.ROOT)) != runtime) continue; // reloaded meanwhile
                if (packetMode && packets.has(runtime.board.name.toLowerCase(Locale.ROOT))) removeFrames(runtime.board, chunk);
                else restoreFrames(runtime.board, chunk);
            }
        });
    }

    // ------------------------------------------------------------------ saved data (leaderboards.yml, polls.yml)

    /**
     * Reads boards.yml; null (with a console error) when it has a YAML error. Callers must then not write it, otherwise
     * every board in it would be lost; the file is left in place so the admin can fix it and run /boards reload.
     */
    private YamlConfiguration readBoards() {
        try { boardsProblem = null; return readStrict(boardsFile); }
        catch (IOException | org.bukkit.configuration.InvalidConfigurationException broken) {
            boardsProblem = YamlCheck.describe(broken.getMessage());
            getLogger().log(Level.SEVERE, "boards.yml could not be read; live boards are retained and /boards create|remove are refused"
                    + " so the file is not overwritten. Fix it and run /boards reload.", broken);
            return null;
        }
    }

    /** An empty configuration when the file does not exist; throws instead of returning empty when it is unreadable. */
    static YamlConfiguration readStrict(File file) throws IOException, org.bukkit.configuration.InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        if (file.exists()) yaml.load(file);
        return yaml;
    }

    /** Reads a data file; null when it does not exist or is broken (then it is kept as it is and never overwritten). */
    private YamlConfiguration readData(File file) {
        if (!file.exists()) return null;
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.load(file);
            return yaml;
        } catch (IOException | org.bukkit.configuration.InvalidConfigurationException broken) {
            unreadable.add(file);
            getLogger().log(Level.SEVERE, file.getName() + " could not be read and will not be overwritten until it is fixed (run /boards reload after fixing)", broken);
            return null;
        }
    }

    private void retryUnreadable() {
        for (File file : Set.copyOf(unreadable)) {
            var repaired = readData(file);
            if (repaired == null) continue;
            if (file.equals(cooldownFile)) cooldowns.load(repaired, System.currentTimeMillis());
            else if (file.equals(pollsFile)) polls.load(repaired);
            else if (file.equals(guestbooksFile)) guestbooks.load(repaired);
            else if (file.equals(leaderboardsFile)) leaderboards.load(repaired);
            unreadable.remove(file);
        }
    }

    private void saveData() {
        if (cooldowns != null && cooldowns.dirty() && write(cooldownFile, cooldowns.save(System.currentTimeMillis()))) cooldowns.saved();
        if (leaderboards.dirty() && !write(leaderboardsFile, leaderboards.save())) leaderboards.markDirty();
        if (polls.dirty() && !write(pollsFile, polls.save())) polls.markDirty();
        if (guestbooks != null && guestbooks.dirty() && !write(guestbooksFile, guestbooks.save())) guestbooks.markDirty();
    }

    private boolean write(File file, YamlConfiguration yaml) {
        if (file == null || unreadable.contains(file)) return false;
        try { core.data().files().write(file.toPath(), yaml); return true; }
        catch (IOException failure) { getLogger().log(Level.WARNING, "Could not save " + file.getName(), failure); return false; }
    }

    /** Saves changed rankings and votes a few seconds later (many changes in a row are written once). */
    private void scheduleSave() {
        if (savePending || !(cooldowns != null && cooldowns.dirty() || leaderboards.dirty() || polls.dirty() || (guestbooks != null && guestbooks.dirty()))) return;
        savePending = true;
        tasks.later(100, () -> { savePending = false; saveData(); });
    }

    // ------------------------------------------------------------------ rankings

    /** Sorted ranking for a source: stored values for stat/placeholder sources, the live scoreboard for objectives. */
    List<Leaderboards.Ranked> ranking(String source, boolean lowest) {
        if (!rankingsOn) return List.of();
        return switch (Leaderboards.kind(source)) {
            case "stat", "placeholder" -> leaderboards.ranking(source, lowest);
            case "objective" -> objective(source, lowest);
            case "minigames" -> coreCourses != null && coreCourses.contains(source) && placeholderRankings != null
                    ? placeholderRankings.ranking(source, lowest)
                    : minigames == null ? List.of() : minigames.ranking(source, lowest);
            case "ranking" -> placeholderRankings == null ? List.of() : placeholderRankings.ranking(source, lowest);
            default -> List.of();
        };
    }

    /**
     * Rankings of other plugins through Vystorm Core's placeholders, or null on a Core without them (asked once). The
     * class that names Core's ranking types is first loaded here, after the capability check.
     */
    RankingReader rankingReader() {
        if (rankingReaderChecked) return rankingReader;
        rankingReaderChecked = true;
        if (core == null) return null;
        rankingReader = rankingReader(CoreApi.has("placeholder-rankings"), core::placeholders, getLogger());
        return rankingReader;
    }

    /** The reader for {@code coreHasRankings}; null without the capability, or when Core refuses (logged once). */
    static RankingReader rankingReader(boolean coreHasRankings, java.util.function.Supplier<Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderInterface> placeholders,
                                       java.util.logging.Logger log) {
        if (!coreHasRankings) return null;
        try { return CoreRankings.of(placeholders.get()); }
        catch (RuntimeException | LinkageError refused) {
            if (log != null) log.warning("Rankings of other plugins cannot be read: " + refused);
            return null;
        }
    }

    /** Whether a source is read through Core's placeholder rankings (namespace:key, or a minigames: course Minigames declares). */
    private boolean viaCore(String source) {
        String kind = Leaderboards.kind(source);
        return kind.equals("ranking") || (kind.equals("minigames") && coreCourses != null && coreCourses.contains(source));
    }

    /** The element with the order and format its ranking describes, where the element set none. */
    Board.Top effective(Board.Top top) {
        if (top == null || placeholderRankings == null || !viaCore(top.source())) return top;
        return placeholderRankings.info(top.source()).map(info -> top.defaults(info.lowest(), info.format())).orElse(top);
    }

    /** The first top element of a source as drawn (order and format filled in), null if no board shows it. */
    private String emptyRanking(String source) {
        if (!rankingsOn) return "";
        boolean unavailable = switch (Leaderboards.kind(source)) {
            case "placeholder" -> papi == null;
            case "minigames" -> coreCourses.contains(source) ? placeholderRankings.unavailable(source) : minigames.unavailable(source);
            case "ranking" -> placeholderRankings.unavailable(source);
            case "objective" -> Bukkit.getScoreboardManager() == null || Bukkit.getScoreboardManager().getMainScoreboard().getObjective(Leaderboards.argument(source)) == null;
            case "stat" -> badSources.contains(source);
            default -> true;
        };
        return lang.plain(Bukkit.getConsoleSender(), unavailable ? "action-unavailable" : "ranking-empty");
    }

    private Board.Top topOf(String source) { return effective(rankingTops.get(source)); }

    /** Smallest value first for this source: the element's order, the ranking's own, else the kind's default. */
    private boolean lowest(String source) {
        Board.Top top = topOf(source);
        if (top != null) return top.lowest();
        if (Leaderboards.kind(source).equals("ranking") && placeholderRankings != null)
            return placeholderRankings.declared(source).map(RankingReader.Info::lowest).orElse(false);
        return Board.lowestFirst(null, source);
    }

    private List<Leaderboards.Ranked> objective(String source, boolean lowest) {
        String key = source + lowest;
        long now = System.currentTimeMillis();
        Cached cached = objectiveCache.get(key);
        if (cached != null && now - cached.at() < 1000) return cached.ranking();
        List<Leaderboards.Entry> entries = new ArrayList<>();
        var manager = Bukkit.getScoreboardManager();
        Objective objective = manager == null ? null : manager.getMainScoreboard().getObjective(Leaderboards.argument(source));
        if (objective != null) {
            for (String entry : manager.getMainScoreboard().getEntries()) {
                if (entry.startsWith("#")) continue; // fake players used by datapacks
                Score score = objective.getScore(entry);
                if (score.isScoreSet()) entries.add(new Leaderboards.Entry(null, entry, score.getScore(), 0));
            }
        }
        List<Leaderboards.Ranked> ranking = Leaderboards.rank(entries, lowest);
        objectiveCache.put(key, new Cached(ranking, now));
        return ranking;
    }

    /** Takes the current values of all online players for the sampled sources. */
    private void sample() {
        long now = System.currentTimeMillis();
        // statistics and placeholders of a player are read on his own thread (Folia)
        if (!sampled.isEmpty()) eachPlayer(this, player -> sample(player, now));
        java.util.function.Function<UUID, String> onlineName = id -> { Player online = Bukkit.getPlayer(id); return online == null ? null : online.getName(); };
        // a minigames: course that Vystorm Minigames declares as a Core ranking is read through Core; the rest by reflection
        coreCourses = courseSources.isEmpty() || !placeholderRankings.available() ? Set.of() : Set.copyOf(placeholderRankings.declaredAmong(courseSources));
        Set<String> throughCore = new HashSet<>(rankingSources);
        throughCore.addAll(coreCourses);
        placeholderRankings.sample(throughCore, onlineName);
        Set<String> reflective = new HashSet<>(courseSources);
        reflective.removeAll(coreCourses);
        minigames.sample(reflective, onlineName);
        scheduleSave();
    }

    private void sample(Player player, long now) {
        for (String source : sampled) {
            Double value = value(player, source);
            if (value != null) leaderboards.put(source, player.getUniqueId(), player.getName(), value, now, maxPlayers, 50, lowest(source));
        }
    }

    /** A player's value in a stat or placeholder source; null if it cannot be read (unknown statistic, no PlaceholderAPI). */
    private Double value(OfflinePlayer player, String source) {
        String argument = Leaderboards.argument(source);
        try {
            if (Leaderboards.kind(source).equals("stat")) return (double) statistic(player, argument);
            if (papi == null || !(player instanceof Player online)) return null;
            String resolved = (String) papi.invoke(null, online, argument);
            if (resolved == null || resolved.equals(argument) || !resolved.matches(".*[0-9].*")) return null;
            return Board.number(resolved, composer.numberLocale);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            if (badSources.add(source)) getLogger().warning("Ranking source '" + source + "' cannot be read: " + failure);
            return null;
        }
    }

    /** {@code NAME} or {@code NAME:MATERIAL} / {@code NAME:ENTITY}, e.g. PLAY_ONE_MINUTE, MINE_BLOCK:DIAMOND_ORE, KILL_ENTITY:ZOMBIE. */
    private static int statistic(OfflinePlayer player, String argument) {
        String[] parts = argument.split(":", 2);
        Statistic statistic = Statistic.valueOf(parts[0].trim().toUpperCase(Locale.ROOT));
        return switch (statistic.getType()) {
            case UNTYPED -> player.getStatistic(statistic);
            case BLOCK, ITEM -> {
                Material material = parts.length < 2 ? null : Material.matchMaterial(parts[1].trim());
                if (material == null) throw new IllegalArgumentException(statistic + " needs a block or item, e.g. " + statistic + ":DIAMOND_ORE");
                yield player.getStatistic(statistic, material);
            }
            case ENTITY -> {
                if (parts.length < 2) throw new IllegalArgumentException(statistic + " needs a mob, e.g. " + statistic + ":ZOMBIE");
                yield player.getStatistic(statistic, EntityType.valueOf(parts[1].trim().toUpperCase(Locale.ROOT)));
            }
        };
    }

    /**
     * Reads the saved statistics of players who were offline when a stat source was first used (most recently seen first,
     * up to max-players), so playtime and kill rankings are complete from the start. The stats files are read and parsed
     * on an async thread (OfflinePlayer#getStatistic would load each file on the server thread); the values are put into
     * the rankings back on the server thread.
     */
    private void seed() {
        if (!seedOffline || seeding != null) return;
        List<String> pending = sampled.stream().filter(s -> Leaderboards.kind(s).equals("stat") && !leaderboards.seeded(s)).toList();
        if (pending.isEmpty()) return;
        BukkitTask[] self = new BukkitTask[1];
        self[0] = tasks.later(60, () -> {
            if (seeding != self[0]) return;
            Map<String, OfflineStats.Key> keys = new LinkedHashMap<>();
            for (String source : pending) {
                try { keys.put(source, OfflineStats.key(Leaderboards.argument(source))); }
                catch (RuntimeException failure) { if (badSources.add(source)) getLogger().warning("Ranking source '" + source + "' cannot be read: " + failure); }
            }
            List<OfflinePlayer> players = new ArrayList<>(List.of(Bukkit.getOfflinePlayers()));
            players.removeIf(p -> p.getName() == null || p.isOnline());
            players.sort(Comparator.comparingLong(OfflinePlayer::getLastPlayed).reversed());
            record Seed(UUID id, String name, long lastSeen) {}
            List<Seed> queue = players.subList(0, Math.min(players.size(), maxPlayers)).stream()
                    .map(p -> new Seed(p.getUniqueId(), p.getName(), p.getLastPlayed())).toList();
            java.nio.file.Path folder = Bukkit.getWorlds().isEmpty() ? null : OfflineStats.folder(Bukkit.getWorlds().getFirst().getWorldFolder().toPath());
            tasks.async(() -> {
                record Found(String source, Seed player, long value) {}
                List<Found> found = new ArrayList<>();
                int unreadable = 0;
                if (folder != null && !keys.isEmpty()) {
                    for (Seed player : queue) {
                        try {
                            Map<OfflineStats.Key, Long> values = OfflineStats.read(folder, player.id(), keys.values());
                            for (var entry : keys.entrySet()) {
                                Long value = values.get(entry.getValue());
                                if (value != null && value > 0) found.add(new Found(entry.getKey(), player, value));
                            }
                        } catch (IOException failure) { unreadable++; }
                    }
                }
                int skipped = unreadable;
                if (!isEnabled()) return;
                try { tasks.now(() -> {
                    if (seeding != self[0]) return;
                    seeding = null;
                    for (Found f : found) leaderboards.put(f.source(), f.player().id(), f.player().name(), f.value(), f.player().lastSeen(), maxPlayers, 50, lowest(f.source()));
                    pending.forEach(leaderboards::markSeeded);
                    getLogger().info("Rankings: read saved statistics of " + queue.size() + " players for " + pending
                            + (skipped > 0 ? " (" + skipped + " stats files could not be read)" : ""));
                    boards.values().forEach(BoardRuntime::invalidate);
                    scheduleSave();
                }); } catch (org.bukkit.plugin.IllegalPluginAccessException disabledMeanwhile) { }
            });
        });
        seeding = self[0];
    }

    Lang lang() { return lang; }

    boolean playerMenuOn() { return rankingsOn && playerMenuOn && !rankingTops.isEmpty(); }

    /** Name of a ranking in chat and menus: the element's label or a readable form of the source. */
    String label(String source) { return label(null, source); }

    /** The same for {@code viewer}: a ranking of another plugin without an element label shows its own label in the viewer's language. */
    String label(CommandSender viewer, String source) {
        Board.Top top = rankingTops.get(source);
        if (top != null && !top.label().isBlank()) return top.label();
        if (viaCore(source) && placeholderRankings != null) {
            var info = placeholderRankings.info(source).or(() -> placeholderRankings.declared(source));
            if (info.isPresent() && !info.get().label().isBlank()) return text(viewer, info.get().label());
        }
        return Leaderboards.label(source);
    }

    /** A plain text or a language reference of another plugin, for {@code viewer}. */
    private String text(CommandSender viewer, String textOrRef) {
        try { return core == null ? textOrRef : core.lang().resolve(viewer, textOrRef); }
        catch (RuntimeException failure) { return textOrRef; }
    }

    /** The places of a player in every ranking in use (label → place), for the player menu and chat. */
    Map<String, Leaderboards.Ranked> places(String player) {
        Map<String, Leaderboards.Ranked> places = new LinkedHashMap<>();
        for (Board.Top top : rankingTops.values()) {
            Leaderboards.Ranked place = Leaderboards.find(ranking(top.source(), lowest(top.source())), player);
            if (place != null) places.put(top.source(), place);
        }
        return places;
    }

    String format(String source, double value) {
        Board.Top top = topOf(source);
        if (top != null) return Leaderboards.format(value, top.format());
        String format = Leaderboards.kind(source).equals("ranking") && placeholderRankings != null
                ? placeholderRankings.declared(source).map(RankingReader.Info::format).orElse("number") : "number";
        return Leaderboards.format(value, format);
    }

    private void attach(MapView view, BoardRuntime runtime, int index) {
        if (view == null) return;
        for (var renderer : new ArrayList<>(view.getRenderers())) view.removeRenderer(renderer);
        view.setTrackingPosition(false);
        view.setUnlimitedTracking(false);
        view.setLocked(true);
        BoardRuntime.Tile tile = runtime.tile(index);
        view.addRenderer(tile);
        tilesByMap.put(view.getId(), tile);
    }

    @EventHandler
    public void onMapLoad(MapInitializeEvent event) {
        int id = event.getMap().getId();
        if (tilesByMap.containsKey(id)) return;
        for (BoardRuntime runtime : boards.values()) {
            if (packetMode && packets.has(runtime.board.name.toLowerCase(Locale.ROOT))) continue;
            int index = runtime.board.maps.indexOf(id);
            if (index >= 0) { attach(event.getMap(), runtime, index); return; }
        }
    }

    // ------------------------------------------------------------------ content

    private int page(Board board, Player viewer, long now) {
        if (!on(Feature.PAGES)) return 0; // pages.enabled off: always the first page, no rotation
        return navigation.page(board, viewer == null ? null : viewer.getUniqueId(), now);
    }

    boolean guestbooksOn() { return on(Feature.BOARDS) && on(Feature.GUESTBOOKS); }

    private long guestbookWait(Player player, String book, long now) {
        long cooldown = Math.clamp(getConfig().getLong("guestbooks.cooldown-seconds", 60), 0, 86_400) * 1000L;
        long global = Math.clamp(getConfig().getLong("guestbooks.global-cooldown-seconds", 0), 0, 86_400) * 1000L;
        Long last = guestbookCooldowns.get(player.getUniqueId() + "/" + book);
        long end = Math.max(last == null ? 0 : last + cooldown, guestbookCooldowns.getOrDefault(player.getUniqueId().toString(), 0L) + global);
        return player.hasPermission("vystormboards.admin") ? 0 : Math.max(0, (end - now + 999) / 1000);
    }

    /** {@code /boards guestbook [id] [remove N|clear]}: list books, show entries with remove buttons, or clean up. */
    void guestbook(CommandSender sender, String id, String action, String number) {
        if (off(sender, Feature.BOARDS, Feature.GUESTBOOKS)) return;
        if (id == null) {
            if (guestbooks.ids().isEmpty()) { lang.send(sender, "guestbook.none"); return; }
            for (String book : guestbooks.ids()) core.compat().platform().sendMessage(sender, lang.component(sender, "guestbook.list-entry", "book", book,
                    "count", guestbooks.entries(book).size()).clickEvent(ClickEvent.runCommand("/boards guestbook " + book)));
            return;
        }
        String book = id.toLowerCase(java.util.Locale.ROOT);
        var entries = guestbooks.entries(book);
        if ("clear".equals(action) || "remove".equals(action)) {
            boolean clear = "clear".equals(action);
            var entry = entries.stream().filter(e -> e.id().toString().equals(number)).findFirst().orElse(null);
            if (!clear && entry == null) { lang.send(sender, "guestbook.no-entry", "number", number == null ? "?" : number, "book", book); return; }
            Component detail = clear ? lang.component(sender, "qol.clear-book", "book", book, "count", entries.size())
                    : lang.component(sender, "guestbook.line", "number", entries.indexOf(entry) + 1, "player", entry.name(), "text", entry.text());
            confirm(sender, detail, () -> {
                if (off(sender, Feature.BOARDS, Feature.GUESTBOOKS) || unreadable.contains(guestbooksFile)) return;
                if (clear && entries.equals(guestbooks.entries(book))) {
                    lang.send(sender, "guestbook.cleared", "book", book, "count", guestbooks.clear(book));
                } else if (!clear && guestbooks.remove(book, entry.id())) {
                    lang.send(sender, "guestbook.removed", "book", book, "number", entries.indexOf(entry) + 1);
                } else { lang.send(sender, "qol.expired"); return; }
                refreshGuestbook(book);
            });
            return;
        }
        if (entries.isEmpty()) { lang.send(sender, "guestbook.empty-book", "book", book); return; }
        lang.send(sender, "guestbook.header", "book", book, "count", entries.size());
        int page = 1;
        if ("page".equals(action)) try { page = Math.clamp(Integer.parseInt(number), 1, (entries.size() - 1) / 8 + 1); }
        catch (NumberFormatException ignored) { }
        int start = (page - 1) * 8;
        for (int i = start; i < Math.min(start + 8, entries.size()); i++) {
            var e = entries.get(i);
            core.compat().platform().sendMessage(sender, lang.component(sender, "guestbook.line", "number", i + 1, "player", e.name(), "text", e.text())
                    .append(Component.space()).append(lang.component(sender, "guestbook.remove-button").clickEvent(ClickEvent.runCommand("/boards guestbook " + book + " remove " + e.id()))));
        }
        String cmd = "/boards guestbook " + book + " page ";
        if (page > 1) core.compat().platform().sendMessage(sender, Component.text("← " + (page - 1)).clickEvent(ClickEvent.runCommand(cmd + (page - 1))));
        if (start + 8 < entries.size()) core.compat().platform().sendMessage(sender, Component.text((page + 1) + " →").clickEvent(ClickEvent.runCommand(cmd + (page + 1))));
    }

    private void refreshGuestbook(String book) {
        for (BoardRuntime shown : boards.values()) if (shown.board.mentions("{guestbook:" + book)) shown.invalidate();
        scheduleSave();
    }

    /**
     * Fills a board text for one viewer. Guestbook lines are written by players, so they are put in LAST: no later
     * pass (built-in tokens, countdowns, the clock, PlaceholderAPI) ever reads them, and {@link Guestbooks#clean}
     * already removed {@code <}, {@code >} and {@code §}, so they cannot carry MiniMessage either.
     */
    private static final java.util.regex.Pattern DISABLED_VOTE = java.util.regex.Pattern.compile("(?i)\\{votes?:[^}]*}");
    private static final java.util.regex.Pattern DISABLED_BOOK = java.util.regex.Pattern.compile("(?i)\\{guestbook:[^}]*}");
    private static final java.util.regex.Pattern DISABLED_COUNTDOWN = java.util.regex.Pattern.compile("(?i)\\{countdown:[^}]*}");

    private String unavailableTokens(String text, java.util.regex.Pattern pattern, Player viewer) {
        var matcher = pattern.matcher(text);
        if (!matcher.find()) return text;
        return matcher.replaceAll(java.util.regex.Matcher.quoteReplacement(lang.plain(viewer, "action-unavailable")));
    }

    String placeholders(String text, Player viewer, Board board) {
        if (pollsOn) text = polls.apply(text, viewer == null ? null : viewer.getUniqueId(), (id, option) -> optionLabel(viewer, id, option));
        String out = text;
        if (!pollsOn) out = unavailableTokens(out, DISABLED_VOTE, viewer);
        if (!guestbooksOn()) out = unavailableTokens(out, DISABLED_BOOK, viewer);
        if (!on(Feature.COUNTDOWNS)) out = unavailableTokens(out, DISABLED_COUNTDOWN, viewer);
        if (on(Feature.PLACEHOLDERS)) out = out.replace("{online}", Integer.toString(Bukkit.getOnlinePlayers().size()))
                .replace("{max}", Integer.toString(Bukkit.getMaxPlayers()))
                .replace("{time}", LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")))
                .replace("{date}", LocalDate.now().toString())
                .replace("{board}", board.name)
                .replace("{page}", Integer.toString(page(board, viewer, System.currentTimeMillis()) + 1))
                .replace("{pages}", Integer.toString(Math.max(1, board.pages.size())));
        if (on(Feature.COUNTDOWNS)) out = Countdown.apply(out, java.time.Instant.now(), java.time.ZoneId.systemDefault(),
                d -> lang.plain(viewer != null ? viewer : Bukkit.getConsoleSender(), "countdown-days", "days", Long.toString(d)));
        if (viewer != null) {
            if (on(Feature.PLACEHOLDERS)) out = out.replace("{player}", MiniMessage.miniMessage().escapeTags(viewer.getName())).replace("{world}", viewer.getWorld().getName());
            out = WorldClock.apply(out, !clockOff, () -> viewer.getWorld().getTime());
            if (papi != null && out.indexOf('%') >= 0) {
                var matcher = PAPI_TOKEN.matcher(out);
                out = matcher.replaceAll(match -> {
                    String token = match.group();
                    try {
                        String value = (String) papi.invoke(null, viewer, token);
                        return java.util.regex.Matcher.quoteReplacement(value == null ? token : value);
                    } catch (ReflectiveOperationException | RuntimeException failure) {
                        if (badSources.add(token)) getLogger().warning("Placeholder " + token + " failed: " + failure.getCause());
                        return java.util.regex.Matcher.quoteReplacement(token);
                    }
                });
            }
        } else if (!on(Feature.PER_PLAYER)) {
            // per-player.enabled off: one picture for everyone, so the viewer's own values stay blank
            out = WorldClock.apply(out.replace("{player}", "").replace("{world}", ""), false, () -> 0L);
        }
        if (guestbooks != null && guestbooksOn()) out = guestbooks.apply(out);
        return out;
    }

    private String sign(Board board, Player viewer, int page) {
        long now = System.currentTimeMillis();

        StringBuilder signature = new StringBuilder().append(page).append('\u0000');
        for (Board.Element element : board.visiblePage(page)) sign(signature, element, board, viewer, now);
        return signature.toString();
    }

    private void sign(StringBuilder signature, Board.Element element, Board board, Player viewer, long now) {
        switch (element) {
            case Board.Text text -> signature.append(placeholders(text.text(), viewer, board));
            case Board.Head head -> signature.append(assets.face(head.player().isBlank() && viewer != null ? viewer.getName() : head.player()) != null);
            case Board.Progress bar -> signature.append(placeholders(bar.value(), viewer, board)).append('/').append(placeholders(bar.max(), viewer, board));
            case Board.Image image -> {
                if (on(Feature.IMAGES) && on(Feature.PHOTOS)) assets.refreshPhotos(image.file());
                signature.append(composer.frame(image.file(), now, fps));
            }
            case Board.Gated gated -> {
                signature.append(viewer != null && Board.shown(gated, viewer::hasPermission, text -> placeholders(text, viewer, board)));
                sign(signature, gated.element(), board, viewer, now);
            }
            case Board.Top written -> {
                Board.Top top = effective(written);
                signature.append(top.format()).append(top.lowest()).append(';');
                var rows = ranking(top.source(), top.lowest());
                if (rows.isEmpty()) signature.append(emptyRanking(top.source()));
                for (Leaderboards.Ranked row : Composer.rows(rows, top, viewer == null ? "" : viewer.getName())) {
                    signature.append(row.rank()).append(row.name()).append('=').append(row.value()).append(top.heads() && assets.face(row.name()) != null).append(';');
                }
            }
            default -> { }
        }
        signature.append('\u0000');
    }

    private static boolean allowed(Player viewer, String permission) { return Board.permitted(permission, viewer::hasPermission); }

    private byte[] compose(Board board, Player viewer, int page) {
        long now = System.currentTimeMillis();
        int[] rgb = composer.render(board, text -> placeholders(on(Feature.PLACEHOLDERS) ? text.replace("{page}", Integer.toString(page + 1)) : text, viewer, board), viewer == null ? "" : viewer.getName(),
                permission -> viewer != null && viewer.hasPermission(permission), now, page);
        return colors.convert(rgb);
    }

    int[] editorPixels(Board board, Player viewer, int page) {
        return composer.render(board, text -> placeholders(text.replace("{page}", Integer.toString(page + 1)), viewer, board), viewer.getName(), viewer::hasPermission,
                System.currentTimeMillis(), page, true);
    }

    /** How often a board is checked: its refresh, faster while pages turn or images move. */
    private int checkTicks(Board board) {
        int ticks = board.refreshTicks;
        if (!board.pages.isEmpty() && on(Feature.PAGES)) ticks = Math.min(ticks, Math.max(20, board.pageSeconds * 20 / 2));
        if (!on(Feature.IMAGES) || !on(Feature.ANIMATIONS)) return ticks;
        List<Board.Element> all = new ArrayList<>(board.elements);
        board.pages.forEach(all::addAll);
        for (Board.Element element : all) {
            Board.Element inner = element instanceof Board.Gated gated ? gated.element() : element;
            if (inner instanceof Board.Image image && (SnapshotPhotos.source(image.file()) || assets.frames(image.file()) > 1)) ticks = Math.min(ticks, Math.max(2, 20 / fps));
        }
        return ticks;
    }

    // ------------------------------------------------------------------ frames and clicks

    private BoardRuntime boardOf(Entity entity) {
        if (!(entity instanceof ItemFrame frame)) return null;
        String name = frame.getPersistentDataContainer().get(boardKey, PersistentDataType.STRING);
        return name == null ? null : boards.get(name.toLowerCase(Locale.ROOT));
    }

    /**
     * The frames of a board go through Core's stages, so Core decides when they run among all Vystorm plugins. Nobody
     * breaks, turns, empties or hits a frame of a board (PROTECT): that also keeps the protections of other Vystorm
     * plugins quiet, which skip a cancelled event. The click on the board is the plugin's own feature (ACT); it takes
     * the cancelled event, because the board itself cancelled it and a board is clickable in protected places too.
     */
    void handleSharedEvents(EventStages stages) {
        stages.handle(owner(), HangingBreakEvent.class, EventStage.PROTECT, this::onBreak);
        stages.handle(owner(), PlayerInteractEntityEvent.class, EventStage.PROTECT, this::onFrameUse);
        stages.handle(owner(), PlayerInteractEntityEvent.class, EventStage.ACT, true, this::onRightClick);
        stages.handle(owner(), EntityDamageByEntityEvent.class, EventStage.PROTECT, this::onFrameHit);
        stages.handle(owner(), EntityDamageByEntityEvent.class, EventStage.ACT, true, this::onLeftClick);
        stages.handle(owner(), PlayerAnimationEvent.class, EventStage.ACT, true, this::onArmSwing);
    }

    private boolean boardFrame(Entity entity) {
        return entity instanceof ItemFrame frame && frame.getPersistentDataContainer().has(boardKey, PersistentDataType.STRING);
    }

    /** frame-protection.enabled: board frames cannot be broken, hit, turned or emptied (also while boards.enabled is off). */
    private boolean protectedFrame(Entity entity, Entity actor) {
        if (!on(Feature.FRAME_PROTECTION) || !boardFrame(entity)) return false;
        Player player = actor instanceof Player p ? p : null;
        if (actor instanceof Projectile shot && shot.getShooter() instanceof Player shooter) player = shooter;
        return flags().allowed(BoardFlags.Key.FRAME, player, entity.getLocation(), false);
    }

    /** Stage PROTECT, registered in {@link #handleSharedEvents}. */
    public void onBreak(HangingBreakEvent event) {
        Entity actor = event instanceof HangingBreakByEntityEvent broken ? broken.getRemover() : null;
        if (protectedFrame(event.getEntity(), actor)) event.setCancelled(true);
    }

    /** Stage PROTECT, registered in {@link #handleSharedEvents}: the map stays in the frame and is not turned. */
    public void onFrameUse(PlayerInteractEntityEvent event) {
        if (protectedFrame(event.getRightClicked(), event.getPlayer())) event.setCancelled(true);
    }

    /** Stage ACT, registered in {@link #handleSharedEvents} for cancelled clicks too: the right-click on a board. */
    public void onRightClick(PlayerInteractEntityEvent event) {
        if (!boardFrame(event.getRightClicked())) return;
        if (event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND) click(event.getPlayer(), boardOf(event.getRightClicked()));
    }

    /** Stage PROTECT, registered in {@link #handleSharedEvents}: the frame takes no damage. */
    public void onFrameHit(EntityDamageByEntityEvent event) {
        if (protectedFrame(event.getEntity(), event.getDamager())) event.setCancelled(true);
    }

    /** Stage ACT, registered in {@link #handleSharedEvents} for cancelled hits too: the left-click on a board. */
    public void onLeftClick(EntityDamageByEntityEvent event) {
        if (!boardFrame(event.getEntity())) return;
        if (event.getDamager() instanceof Player player) click(player, boardOf(event.getEntity()));
    }

    /** Extra reach for the arm swing: the server knows the player's place a little later than the client aimed. */
    private static final double SWING_TOLERANCE = 0.25;

    /**
     * Stage ACT, registered in {@link #handleSharedEvents} for cancelled swings too: the left-click on a board that
     * hangs as real item frames. A hit on a fixed frame raises no damage event, so the click is read from the arm
     * swing: the board frame must be the first thing in the player's line of sight within reach. A swing that follows
     * a click already handled (right click, a hit that did raise a damage event) is stopped by the click guard.
     */
    public void onArmSwing(PlayerAnimationEvent event) {
        if (event.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
        Player player = event.getPlayer();
        Long dropped = lastDrop.get(player.getUniqueId());
        if (dropped != null && System.currentTimeMillis() - dropped < 150) return;
        BoardRuntime runtime = aimedAt(player);
        if (runtime != null) click(player, runtime);
    }

    /** Dropping an item swings the arm as well (the drop arrives first): remembered so it is not taken for a click. */
    @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
    public void onDrop(PlayerDropItemEvent event) { lastDrop.put(event.getPlayer().getUniqueId(), System.currentTimeMillis()); }

    /** The item-frame board whose frame the player looks at within reach, with nothing in front of it; else null. */
    private BoardRuntime aimedAt(Player player) {
        World world = player.getWorld();
        boolean any = false;
        for (BoardRuntime runtime : boards.values()) {
            if (!runtime.board.clicks.isEmpty() && runtime.board.world.equals(world.getName()) && !shownAsPackets(runtime)) { any = true; break; }
        }
        if (!any) return null;
        var eye = player.getEyeLocation();
        Vector direction = eye.getDirection();
        var hit = world.rayTraceEntities(eye, direction, reach(player) + SWING_TOLERANCE, entity -> entity != player);
        if (hit == null || !boardFrame(hit.getHitEntity())) return null;
        BoardRuntime runtime = boardOf(hit.getHitEntity());
        if (runtime == null || shownAsPackets(runtime)) return null;
        double distance = hit.getHitPosition().distance(eye.toVector());
        // the client aims at the block outline in front of a frame, not at the frame behind it
        if (distance > 1e-6 && world.rayTraceBlocks(eye, direction, distance, org.bukkit.FluidCollisionMode.NEVER, false) != null) return null;
        return runtime;
    }

    private boolean shownAsPackets(BoardRuntime runtime) {
        return packetMode && packets != null && packets.has(runtime.board.name.toLowerCase(Locale.ROOT));
    }

    /** How far the player reaches for entities: the attribute where the server has it, else the vanilla values. */
    private double reach(Player player) {
        try {
            var range = player.getAttribute(core.compat().server().attribute("ENTITY_INTERACTION_RANGE", "PLAYER_ENTITY_INTERACTION_RANGE"));
            if (range != null) return range.getValue();
        } catch (RuntimeException | LinkageError unknown) { /* older server or no attribute: vanilla values below */ }
        return player.getGameMode() == org.bukkit.GameMode.CREATIVE ? 5 : 3;
    }

    private void click(Player player, BoardRuntime runtime) {
        if (runtime == null || runtime.board.clicks.isEmpty()) return;
        long now = System.currentTimeMillis();
        if (off(player, Feature.CLICKS)) return;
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
        Hit last = lastClick.get(player.getUniqueId());
        if (last != null && last.runtime() == runtime && last.index() == index && now - last.time() < 300) return;
        lastClick.put(player.getUniqueId(), new Hit(runtime, index, now));
        int[] tile = Geometry.tile(board.x, board.y, board.z, board.facingX, board.facingZ,
                pixel[0] / Geometry.TILE, pixel[1] / Geometry.TILE);
        Location clickedTile = new Location(eye.getWorld(), tile[0], tile[1], tile[2]);
        if (!flags().allowed(BoardFlags.Key.CLICK, player, clickedTile, true)) return;
        Board.Click area = board.clicks.get(index);
        String key = area.storageKey(board.name);
        if (area.cooldown() > 0 && unreadable.contains(cooldownFile)) { lang.send(player, "action-unavailable"); return; }
        long wait = cooldowns.remaining(player.getUniqueId(), key, now);
        if (wait > 0) {
            core.compat().platform().sendActionBar(player, lang.component(player, "wait-time", "time", duration(wait)));
            return;
        }
        if (!area.navigate().isBlank()) {
            if (!navigation.enabled()) { lang.send(player, "feature-off"); return; }
            for (Feature needed : List.of(Feature.PAGES, Feature.PER_PLAYER)) {
                if (!on(needed)) {
                    if (badSources.add(needed.path)) getLogger().warning("Navigation requires " + needed.path);
                    lang.send(player, "action-unavailable");
                    return;
                }
            }
            if (!navigation.navigateFrom(board, player.getUniqueId(), area.navigate(), visible >= 0 ? visible : page(board, player, now))) {
                lang.send(player, "navigation-invalid");
                return;
            }
            runtime.forget(player.getUniqueId());
            cooldowns.start(player.getUniqueId(), key, now, area.cooldown());
            if (area.cooldown() > 0) scheduleSave();
            core.compat().platform().sendActionBar(player, lang.component(player, area.navigate().equals("auto") ? "navigation-auto" : "navigation-page",
                    "page", Integer.toString(page(board, player, now) + 1), "pages", Integer.toString(board.pages.size())));
            return;
        }
        if (!area.guestbook().isBlank()) {
            if (!guestbooksOn()) { lang.send(player, "feature-off"); return; }
            if (unreadable.contains(guestbooksFile)) { lang.send(player, "failed"); return; }
            String book = area.guestbook();
            if (!Guestbooks.ID.matcher(book).matches()) { if (badSources.add("guestbook:" + book)) getLogger().warning("Invalid guestbook ID: " + book); lang.send(player, "action-unavailable"); return; }
            long bookWait = guestbookWait(player, book, now);
            if (bookWait > 0) { lang.send(player, "guestbook.cooldown", "seconds", Long.toString(bookWait)); return; }
            signBook(player, book, key, area.cooldown(), "");
            return;
        }
        String[] vote = null;
        if (!area.vote().isBlank()) {
            if (!pollsOn) { lang.send(player, "feature-off"); return; }
            if (unreadable.contains(pollsFile)) { lang.send(player, "failed"); return; }
            vote = Polls.target(area.vote());
            if (vote == null) { lang.send(player, "poll-bad-id"); return; }
        }
        if (vote != null && !allowChange && polls.choice(vote[0], player.getUniqueId()) == null && !polls.closed(vote[0])) {
            String[] target = vote;
            java.util.function.Predicate<Player> valid = who -> who.isOnline() && pollsOn && on(Feature.CLICKS)
                    && !unreadable.contains(pollsFile) && boards.get(board.name.toLowerCase(Locale.ROOT)) == runtime
                    && !polls.closed(target[0]) && polls.choice(target[0], who.getUniqueId()) == null
                    && (area.permission().isBlank() || allowed(who, area.permission())) && flags().allowed(BoardFlags.Key.CLICK, who, clickedTile, true)
                    && who.getWorld().equals(clickedTile.getWorld()) && who.getLocation().distanceSquared(clickedTile) <= Math.pow(reach(who) + 2, 2)
                    && cooldowns.remaining(who.getUniqueId(), key, System.currentTimeMillis()) == 0;
            choices(player, lang.component(player, "vote-confirm", "option", optionLabel(player, target[0], target[1])), List.of(),
                    List.of(choice(lang.component(player, "qol.confirm"), () -> {
                        if (valid.test(player)) activate(player, board, area, key, target, System.currentTimeMillis());
                    })), valid, () -> {});
            return;
        }
        activate(player, board, area, key, vote, now);
    }

    static String duration(long seconds) {
        if (seconds >= 3600) return "%dh %02dm".formatted(seconds / 3600, seconds / 60 % 60);
        if (seconds >= 60) return "%dm %02ds".formatted(seconds / 60, seconds % 60);
        return seconds + "s";
    }

    private void activate(Player player, Board board, Board.Click area, String key, String[] vote, long now) {
        boolean runCommand = true;
        if (vote != null) {
            Polls.Result result = polls.vote(vote[0], vote[1], player.getUniqueId(), allowChange);
            switch (result) {
                case CLOSED -> { lang.send(player, "vote-closed", "poll", vote[0]); return; }
                case SAME -> {
                    if (!key.equals(polls.failedReward(vote[0], player.getUniqueId()))) {
                        lang.send(player, "vote-same", "option", optionLabel(player, vote[0], vote[1])); return;
                    }
                }
                case LOCKED -> { lang.send(player, "vote-locked", "option", optionLabel(player, vote[0], polls.choice(vote[0], player.getUniqueId()))); return; }
                case CAST, CHANGED -> {
                    if (area.message().isBlank()) lang.send(player, result == Polls.Result.CAST ? "vote-cast" : "vote-changed", "option", optionLabel(player, vote[0], vote[1]), "poll", vote[0]);
                    // commands (e.g. a reward) only run for the first vote, not when switching options
                    runCommand = result == Polls.Result.CAST;
                    for (BoardRuntime shown : boards.values()) {
                        if (shown.board.mentions("{votes:" + vote[0]) || shown.board.mentions("{vote:" + vote[0])) shown.invalidate();
                    }
                    scheduleSave();
                }
            }
        }

        if (runCommand && !area.command().isBlank()) {
            String command = area.command().replace("{player}", player.getName());
            if (command.startsWith("/")) command = command.substring(1);
            java.util.concurrent.CompletableFuture<Boolean> ran;
            try { ran = runCommand(this, player, command, area.console()); }
            catch (RuntimeException failure) { ran = java.util.concurrent.CompletableFuture.failedFuture(failure); }
            // on Paper the command has run already; on Folia the rest follows on the player's thread when it has
            ran.whenComplete((done, failure) -> onThread(this, player, () -> {
                if (failure != null) getLogger().log(Level.WARNING, "Board command failed on " + board.name, failure);
                boolean success = failure == null && Boolean.TRUE.equals(done);
                if (vote != null) {
                    polls.failedReward(vote[0], player.getUniqueId(), success ? null : key);
                    scheduleSave();
                }
                if (!success) { lang.send(player, "action-unavailable"); return; }
                clicked(player, board, area, key, now);
            }));
            return;
        }
        clicked(player, board, area, key, now);
    }

    /** After a click that did its job: the area's cooldown starts and its message is shown. */
    private void clicked(Player player, Board board, Board.Click area, String key, long now) {
        cooldowns.start(player.getUniqueId(), key, now, area.cooldown());
        if (area.cooldown() > 0) scheduleSave();
        if (!area.message().isBlank()) core.compat().platform().sendMessage(player, MiniMessage.miniMessage().deserialize(placeholders(area.message(), player, board)));
    }

    private String optionLabel(CommandSender viewer, String poll, String option) {
        String label = optionLabels.get(poll + ":" + option);
        return label == null ? option : text(viewer, label);
    }

    private void signBook(Player player, String book, String key, int seconds, String initial) {
        input(player, "guestbook.title", "guestbook.question", initial, 1024, text -> {
            long now = System.currentTimeMillis();
            if (guestbookWait(player, book, now) > 0 || cooldowns.remaining(player.getUniqueId(), key, now) > 0) return;
            if (Guestbooks.tooLong(text)) {
                lang.send(player, "guestbook-shorten");
                signBook(player, book, key, seconds, text);
                return;
            }
            if (!guestbooks.add(book, player.getUniqueId(), player.getName(), text, now)) { lang.send(player, "guestbook.empty"); return; }
            cooldowns.start(player.getUniqueId(), key, now, seconds);
            if (now >= nextGuestbookPrune) {
                guestbookCooldowns.values().removeIf(at -> at + 86_400_000L <= now);
                nextGuestbookPrune = now + 3_600_000L;
            }
            guestbookCooldowns.put(player.getUniqueId() + "/" + book, now);
            guestbookCooldowns.put(player.getUniqueId().toString(), now);
            core.compat().platform().sendMessage(player, lang.component(player, "guestbook.written").append(Component.space()).append(Component.text(Guestbooks.clean(text))));
            refreshGuestbook(book);
        }, () -> {}, who -> who.isOnline() && guestbooksOn() && !unreadable.contains(guestbooksFile));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) { assets.forgetFace(event.getPlayer().getUniqueId(), event.getPlayer().getName()); }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (rankingsOn && !sampled.isEmpty()) { sample(event.getPlayer(), System.currentTimeMillis()); scheduleSave(); }
        lastClick.remove(id);
        lastDrop.remove(id);

        cooldowns.prune(id, System.currentTimeMillis());
        for (BoardRuntime runtime : boards.values()) runtime.disconnect(id);
        for (BoardRuntime.Tile tile : tilesByMap.values()) tile.forget(id);
        if (packets != null) packets.forget(id);
    }

    // ------------------------------------------------------------------ commands

    /**
     * {@code /boards} as a Vystorm Core command tree: names, aliases, usage and help come from {@code commands.boards.*}
     * in the language files (e.g. {@code /anschlagtafeln liste}, {@code /公告板 列表}); English always works.
     * {@code p} may be {@code null} in tests that only inspect names and help.
     */
    static CommandSpec commandSpec(BoardsPlugin p) {
        return CommandSpec.command("boards").aliases("vboards")
                .permission("vystormboards.admin")
                .executes(ctx -> { if (ctx.sender() instanceof Player player) {
                    if ("vboards".equalsIgnoreCase(ctx.label())) p.picker(player, "", 0);
                    else p.menu(player);
                } else p.list(ctx.sender()); })
                .sub("confirm", s -> s.visibleWhen(sender -> !(sender instanceof Player) && (p == null || p.on(Feature.BOARDS)))
                        .executes(ctx -> p.confirmPending(ctx.sender())))
                .sub("edit", s -> gate(s, p, Feature.BOARDS, Feature.EDITOR).playerOnly().arg(Arg.word("name").optional().suggests((ctx, prefix) -> p.savedNames()))
                        .arg(Arg.word("page").optional()).arg(Arg.word("tile").optional())
                        .executes(ctx -> {
                            if (ctx.get("tile") == null) p.edit(ctx.player(), ctx.get("name"));
                            else try { p.editor.inspect(ctx.player(), ctx.get("name"), Integer.parseInt(ctx.get("page")) - 1, Integer.parseInt(ctx.get("tile")) - 1); }
                            catch (NumberFormatException invalid) { p.lang.send(ctx.player(), "editor.invalid"); }
                        }))
                .sub("create", s -> gate(s, p, Feature.BOARDS)
                        .arg(Arg.word("name").suggests(List.of("board")))
                        .arg(Arg.word("width").suggests(List.of("1", "2", "3", "4")))
                        .arg(Arg.word("height").suggests(List.of("1", "2", "3")))
                        .arg(Arg.word("world").optional().suggests((ctx, prefix) -> Bukkit.getWorlds().stream().map(World::getName).toList()))
                        .arg(Arg.word("x").optional().suggests((ctx, prefix) -> List.of(ctx.sender() instanceof Player who ? Integer.toString(who.getLocation().getBlockX()) : "0")))
                        .arg(Arg.word("y").optional().suggests((ctx, prefix) -> List.of(ctx.sender() instanceof Player who ? Integer.toString(who.getLocation().getBlockY()) : "0")))
                        .arg(Arg.word("z").optional().suggests((ctx, prefix) -> List.of(ctx.sender() instanceof Player who ? Integer.toString(who.getLocation().getBlockZ()) : "0")))
                        .arg(Arg.word("facing").optional().suggests(List.of("north", "east", "south", "west")))
                        .executes(ctx -> p.create(ctx.sender(), legacy(ctx, "create"))))
                .sub("info", s -> gate(s, p, Feature.BOARDS).arg(Arg.word("name").suggests((ctx, prefix) -> new ArrayList<>(p.boards.keySet())))
                        .arg(Arg.choice("detail", "maps").optional())
                        .executes(ctx -> p.info(ctx.sender(), legacy(ctx, "info"))))
                .sub("list", s -> gate(s, p, Feature.BOARDS).executes(ctx -> p.list(ctx.sender())))
                .sub("deadline", s -> gate(s, p, Feature.BOARDS, Feature.POLLS, Feature.POLL_DEADLINES).arg(Arg.word("id").suggests((ctx, prefix) -> new ArrayList<>(p.pollIds())))
                        .arg(Arg.word("time").optional().suggests((ctx, prefix) -> ctx.sender() instanceof Player ? List.of(deadlineExample(), "set", "clear") : List.of(deadlineExample(), "clear")))
                        .executes(ctx -> p.deadline(ctx.sender(), legacy(ctx, "deadline"))))
                .sub("poll", s -> gate(s, p, Feature.BOARDS, Feature.POLLS).arg(Arg.word("id").optional().suggests((ctx, prefix) -> new ArrayList<>(p.pollIds())))
                        .arg(Arg.choice("action", "close", "open", "reset").optional())
                        .arg(Arg.choice("confirm", "confirm").optional())
                        .executes(ctx -> p.poll(ctx.sender(), legacy(ctx, "poll"))))
                .sub("guestbook", s -> gate(s, p, Feature.BOARDS, Feature.GUESTBOOKS).arg(Arg.word("id").optional().suggests((ctx, prefix) -> new ArrayList<>(p.guestbooks.ids())))
                        .arg(Arg.choice("action", "remove", "clear", "page").optional())
                        .arg(Arg.word("number").optional().suggests((ctx, prefix) ->
                                p.guestbooks.entries(java.util.Objects.toString(ctx.get("id"), "").toLowerCase(Locale.ROOT)).stream()
                                        .map(entry -> entry.id().toString()).toList()))
                        .executes(ctx -> p.guestbook(ctx.sender(), ctx.get("id"), ctx.get("action"), ctx.get("number"))))
                .sub("photos", s -> gate(s, p, Feature.BOARDS, Feature.PHOTOS).arg(Arg.word("name").suggests((ctx, prefix) -> new ArrayList<>(p.boards.keySet())))
                        .arg(Arg.word("source").optional().suggests((ctx, prefix) -> {
                            var sources = new ArrayList<>(List.of("gallery", "newest", "player:", "all:newest", "all:player:"));
                            Bukkit.getOnlinePlayers().forEach(who -> sources.add("player:" + who.getName()));
                            return sources;
                        }))
                        .executes(ctx -> p.photos(ctx.sender(), ctx.get("name"), ctx.get("source"))))
                .sub("import", s -> gate(s, p, Feature.BOARDS).arg(Arg.word("name").suggests((ctx, prefix) -> new ArrayList<>(p.boards.keySet())))
                        .arg(Arg.word("source").suggests((ctx, prefix) -> List.of("decentholograms", "fancyholograms")))
                        .arg(Arg.word("hologram"))
                        .executes(ctx -> p.importHologram(ctx.sender(), ctx.get("name"), ctx.get("source"), ctx.get("hologram"))))
                .sub("reload", s -> s.executes(ctx -> p.reload(ctx.sender())))
                .sub("remove", s -> gate(s, p, Feature.BOARDS).arg(Arg.word("name").suggests((ctx, prefix) -> new ArrayList<>(p.boards.keySet())))
                        .executes(ctx -> p.remove(ctx.sender(), legacy(ctx, "remove"))))
                .sub("render", s -> gate(s, p, Feature.BOARDS, Feature.RENDER_INFO).executes(ctx -> p.render(ctx.sender())))
                .sub("top", s -> gate(s, p, Feature.BOARDS, Feature.RANKINGS).arg(Arg.word("source").optional().suggests((ctx, prefix) -> p.topSuggestions()))
                        .arg(Arg.choice("action", "reset").optional())
                        .arg(Arg.choice("confirm", "confirm").optional())
                        .executes(ctx -> p.top(ctx.sender(), legacy(ctx, "top"))))
                .build();
    }

    /**
     * Keeps a subcommand out of help and tab completion while one of its switches is off (asked at every completion,
     * so a switch applies at once; the command still answers the off message).
     */
    static CommandSpec.Builder gate(CommandSpec.Builder sub, BoardsPlugin p, Feature... features) {
        if (p == null) return sub;
        Feature[] needed = features.clone();
        return sub.visibleWhen(() -> {
            for (Feature feature : needed) if (!p.on(feature)) return false;
            return true;
        });
    }

    /** The old argument array ({@code sub} first, then the typed arguments; keywords as their English keys). */
    static String[] legacy(CommandContext ctx, String sub) {
        List<String> out = new ArrayList<>();
        out.add(sub);
        for (Arg<?> arg : ctx.node().args()) {
            Object value = ctx.get(arg.id());
            if (value == null) break;
            out.add(value.toString());
        }
        return out.toArray(String[]::new);
    }

    /** Resume the current draft or browse saved boards. */
    void menu(Player player) {
        if (off(player, Feature.BOARDS)) return;
        if (!editorOff && editor.resumable(player)) editor.open(player, null);
        else picker(player, "", 0);
    }

    List<String> savedNames() {
        var document = readBoards();
        var saved = document == null ? null : document.getConfigurationSection("boards");
        return saved == null ? List.of() : saved.getKeys(false).stream().sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    void picker(Player player, String search, int requested) {
        if (!admin(player)) return;
        var matches = editorOff ? List.<String>of() : savedNames().stream()
                .filter(name -> name.toLowerCase(Locale.ROOT).contains(search.strip().toLowerCase(Locale.ROOT))).toList();
        var page = new MenuPage(matches.size(), requested);
        var buttons = new ArrayList<DialogButton>();
        for (String name : matches.subList(page.start(), page.end()))
            buttons.add(choice(lang.component(player, "qol.edit", "name", name), () -> edit(player, name)));
        if (!editorOff) buttons.add(choice(lang.component(player, "qol.search"), () -> input(player, "qol.boards", "qol.search", search, 32,
                value -> picker(player, value, 0), () -> picker(player, search, requested), this::admin)));
        buttons.add(choice(lang.component(player, "new-board.title"), () -> openNewBoard(player)));
        pageControls(player, page, buttons, index -> picker(player, search, index));
        choices(player, lang.component(player, "qol.boards"), List.of(), buttons, this::admin, () -> {});
    }

    record MenuPage(int size, int index) {
        static final int LIMIT = 6;
        MenuPage { index = Math.clamp(index, 0, Math.max(0, (size - 1) / LIMIT)); }
        int start() { return index * LIMIT; }
        int end() { return Math.min(size, start() + LIMIT); }
    }

    private void pageControls(Player player, MenuPage page, List<DialogButton> buttons, java.util.function.IntConsumer go) {
        if (page.start() > 0) buttons.add(choice(lang.component(player, "editor.earlier"), () -> go.accept(page.index() - 1)));
        if (page.end() < page.size()) buttons.add(choice(lang.component(player, "editor.later"), () -> go.accept(page.index() + 1)));
    }

    void rankingMenu(Player viewer, String name, int requested, Runnable back) {
        if (!playerMenuOn() || !viewer.hasPermission(BoardsMenuEntries.PERMISSION)) return;
        var entries = List.copyOf(places(name).entrySet());
        var page = new MenuPage(entries.size(), requested);
        var lines = new ArrayList<DialogBody>();
        for (var entry : entries.subList(page.start(), page.end()))
            lines.add(DialogBody.plainMessage(lang.component(viewer, "menu-rankings-line", "name", label(viewer, entry.getKey()),
                    "rank", entry.getValue().rank(), "value", format(entry.getKey(), entry.getValue().value()))));
        if (lines.isEmpty()) lines.add(DialogBody.plainMessage(lang.component(viewer, "rankings-none")));
        var buttons = new ArrayList<DialogButton>();
        pageControls(viewer, page, buttons, index -> rankingMenu(viewer, name, index, back));
        buttons.add(choice(lang.component(viewer, "editor.back"), back));
        choices(viewer, lang.component(viewer, "menu-rankings", "player", name), lines, buttons,
                who -> who.isOnline() && playerMenuOn() && who.hasPermission(BoardsMenuEntries.PERMISSION), back);
    }

    /** The "New board" button of the page editor; the usage line of {@code /boards create} when the menu is unavailable. */
    void openNewBoard(Player player) {
        if (off(player, Feature.BOARDS)) return;
        if (newBoard == null || !newBoard.open(player)) lang.send(player, "usage-create");
    }

    /** {@code /boards edit [NAME]}: the page editor, unless it is switched off (page-editor.enabled). */
    void edit(Player player, String name) {
        if (editorOff) { lang.send(player, "feature-off"); return; }
        if (off(player, Feature.BOARDS, Feature.EDITOR)) return;
        editor.open(player, name);
    }

    void reload(CommandSender sender) {
        load();
        if (configProblem != null) { lang.send(sender, "config-broken", "file", "config.yml", "problem", configProblem); return; }
        if (boardsProblem != null) { lang.send(sender, "config-broken", "file", "boards.yml", "problem", boardsProblem); return; }
        lang.send(sender, "reloaded", "count", Integer.toString(boards.size()));
    }

    void list(CommandSender sender) {
        if (off(sender, Feature.BOARDS)) return;
        lang.send(sender, "list-header", "count", Integer.toString(boards.size()));
        for (BoardRuntime runtime : boards.values()) {
            Board b = runtime.board;
            lang.send(sender, "list-entry", "name", b.name, "size", b.width + "x" + b.height, "where", b.world + " " + b.x + " " + b.y + " " + b.z);
        }
    }

    /** Clickable chat button that runs {@code command}. */
    private Component button(CommandSender sender, String key, String command) {
        return lang.component(sender, key).clickEvent(ClickEvent.runCommand(command));
    }

    /** Completion of /boards top: the sources on the boards, then the rankings other plugins declare in Core. */
    List<String> topSuggestions() {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>(rankingTops.keySet());
        if (placeholderRankings != null) for (RankingReader.Info info : placeholderRankings.declared()) out.add(info.id());
        return new ArrayList<>(out);
    }

    /** /boards top – rankings in use; /boards top SOURCE [reset] – first places, or forget the stored values. */
    void top(CommandSender sender, String[] args) {
        if (!rankingsOn) { lang.send(sender, "feature-off"); return; }
        if (args.length < 2) {
            lang.send(sender, "top-list-header", "count", rankingTops.size());
            for (Board.Top top : rankingTops.values()) {
                core.compat().platform().sendMessage(sender, lang.component(sender, "top-list-entry", "name", label(sender, top.source()), "source", top.source(),
                        "players", ranking(top.source(), lowest(top.source())).size()).clickEvent(ClickEvent.runCommand("/boards top " + top.source())));
            }
            // rankings that other Vystorm plugins declare in Core (0.67.0), whether a board shows them or not
            List<RankingReader.Info> declared = placeholderRankings == null ? List.of() : placeholderRankings.declared();
            if (!declared.isEmpty()) {
                lang.send(sender, "top-registered-header", "count", declared.size());
                for (RankingReader.Info info : declared) {
                    core.compat().platform().sendMessage(sender, lang.component(sender, "top-registered-entry", "name", text(sender, info.label()),
                            "source", info.id(), "plugin", info.plugin()).clickEvent(ClickEvent.runCommand("/boards top " + info.id())));
                }
            }
            return;
        }
        String source = args[1];
        if (Leaderboards.kind(source).isEmpty()) { lang.send(sender, "top-unknown", "source", source); return; }
        if (args.length > 2 && args[2].equalsIgnoreCase("reset")) {
            if (unreadable.contains(leaderboardsFile)) { lang.send(sender, "failed"); return; }
            if (Leaderboards.kind(source).equals("objective")) { lang.send(sender, "top-reset-objective"); return; }
            if (Leaderboards.kind(source).equals("minigames")) { lang.send(sender, "top-reset-minigames"); return; }
            if (Leaderboards.kind(source).equals("ranking")) { lang.send(sender, "top-reset-ranking"); return; }
            if (sender instanceof Player && (args.length < 4 || !args[3].equalsIgnoreCase("confirm"))) {
                core.compat().platform().sendMessage(sender, lang.component(sender, "top-reset-ask", "source", source).append(Component.space())
                        .append(button(sender, "button-confirm", "/boards top " + source + " reset confirm")));
                return;
            }
            leaderboards.clear(source);
            scheduleSave();
            if (seeding == null) seed();
            boards.values().forEach(BoardRuntime::invalidate);
            lang.send(sender, "top-reset", "source", source);
            return;
        }
        boolean lowest = lowest(source);
        List<Leaderboards.Ranked> ranking = ranking(source, lowest);
        // a ranking of another plugin that no board shows is read at once (this runs on the server thread)
        if (ranking.isEmpty() && rankingsOn && Leaderboards.kind(source).equals("ranking") && !rankingTops.containsKey(source) && placeholderRankings != null)
            ranking = placeholderRankings.read(source, lowest, id -> { Player online = Bukkit.getPlayer(id); return online == null ? null : online.getName(); });
        lang.send(sender, "top-header", "name", label(sender, source), "source", source, "players", ranking.size());
        if (ranking.isEmpty()) lang.send(sender, "top-empty");
        for (Leaderboards.Ranked row : ranking.subList(0, Math.min(10, ranking.size()))) {
            lang.send(sender, "top-entry", "rank", row.rank(), "name", row.name(), "value", format(source, row.value()));
        }
    }

    /** Shows or changes the deadline of an existing poll, in the server time zone. */
    void deadline(CommandSender sender, String[] args) {
        if (!pollsOn) { lang.send(sender, "feature-off"); return; }
        if (off(sender, Feature.POLL_DEADLINES)) return;
        String id = args[1].toLowerCase(Locale.ROOT);
        if (!Polls.ID.matcher(id).matches()) { lang.send(sender, "poll-bad-id"); return; }
        if (!polls.exists(id) && !boardPolls.contains(id)) { lang.send(sender, "poll-unknown", "poll", id); return; }
        if (args.length > 2) {
            if (unreadable.contains(pollsFile)) { lang.send(sender, "failed"); return; }
            if (args[2].equalsIgnoreCase("set") && sender instanceof Player player) {
                input(player, "qol.deadline", "qol.server-time", deadlineExample(), 32,
                        value -> deadline(player, new String[]{"deadline", id, value.strip()}),
                        () -> poll(player, new String[]{"poll", id}), this::admin);
                return;
            }
            long millis = 0;
            if (!args[2].equalsIgnoreCase("clear")) {
                java.time.Instant target = Countdown.parse(args[2], java.time.ZoneId.systemDefault());
                if (target == null || !target.isAfter(java.time.Instant.now())) { lang.send(sender, "poll-deadline-invalid"); return; }
                try { millis = target.toEpochMilli(); }
                catch (ArithmeticException tooFar) { lang.send(sender, "poll-deadline-invalid"); return; }
            }
            polls.deadline(id, millis);
            scheduleSave();
        }
        showDeadline(sender, id);
    }

    private static String deadlineExample() {
        return LocalDate.now().plusDays(1) + "T18:00";
    }

    private void showDeadline(CommandSender sender, String id) {
        long millis = polls.deadline(id);
        if (millis == 0) lang.send(sender, "poll-deadline-none", "poll", id);
        else lang.send(sender, polls.deadlinesOn() ? "poll-deadline" : "deadline-suspended", "poll", id, "time",
                java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toString());
    }

    /** /boards poll – all polls; /boards poll ID – results with buttons; ID close|open|reset [confirm]. */
    void poll(CommandSender sender, String[] args) {
        if (!pollsOn) { lang.send(sender, "feature-off"); return; }
        if (args.length < 2) {
            if (!polls.reopening().isEmpty()) lang.send(sender, "poll-reopening", "polls", String.join(", ", polls.reopening()));
            lang.send(sender, "poll-list-header", "count", pollIds().size());
            if (pollIds().isEmpty()) lang.send(sender, "poll-list-empty");
            for (String id : pollIds()) {
                core.compat().platform().sendMessage(sender, lang.component(sender, "poll-list-entry", "poll", id, "votes", polls.total(id),
                        "state", lang.plain(sender, polls.closed(id) ? "poll-state-closed" : "poll-state-open")).clickEvent(ClickEvent.runCommand("/boards poll " + id)));
            }
            return;
        }
        String id = args[1].toLowerCase(Locale.ROOT);
        if (!Polls.ID.matcher(id).matches()) { lang.send(sender, "poll-bad-id"); return; }
        String action = args.length > 2 ? args[2].toLowerCase(Locale.ROOT) : "";
        if (!action.isEmpty() && unreadable.contains(pollsFile)) { lang.send(sender, "failed"); return; }
        var known = pollIds();
        if (!known.contains(id)) {
            lang.send(sender, "poll-unknown", "poll", id);
            var matches = known.stream().filter(candidate -> candidate.startsWith(id) || id.startsWith(candidate)).toList();
            for (String match : matches.isEmpty() ? known : matches)
                core.compat().platform().sendMessage(sender, Component.text(match).clickEvent(ClickEvent.runCommand("/boards poll " + match)));
            return;
        }
        switch (action) {
            case "close", "open" -> {
                boolean closing = action.equals("close");
                polls.setClosed(id, closing);
                scheduleSave();
                lang.send(sender, closing ? "poll-closed" : "poll-opened", "poll", id);
                return;
            }
            case "reset" -> {
                if (sender instanceof Player && (args.length < 4 || !args[3].equalsIgnoreCase("confirm"))) {
                    core.compat().platform().sendMessage(sender, lang.component(sender, "poll-reset-ask", "poll", id, "votes", polls.total(id)).append(Component.space())
                            .append(button(sender, "button-confirm", "/boards poll " + id + " reset confirm")));
                    return;
                }
                int removed = polls.reset(id);
                scheduleSave();
                for (BoardRuntime shown : boards.values()) if (shown.board.mentions("{vote")) shown.invalidate();
                lang.send(sender, "poll-reset", "poll", id, "votes", removed);
                return;
            }
            default -> { }
        }
        lang.send(sender, "poll-header", "poll", id, "votes", polls.total(id),
                "state", lang.plain(sender, polls.closed(id) ? "poll-state-closed" : "poll-state-open"));
        showDeadline(sender, id);
        var results = new LinkedHashMap<>(polls.results(id));
        for (var runtime : boards.values()) for (var click : runtime.board.clicks) {
            var target = Polls.target(click.vote());
            if (target != null && target[0].equals(id)) results.putIfAbsent(target[1], 0);
        }
        for (var result : results.entrySet()) {
            int percent = polls.percent(id, result.getKey());
            lang.send(sender, "poll-option", "option", optionLabel(sender, id, result.getKey()), "count", result.getValue(), "percent", percent, "bar", bar(percent));
        }
        if (on(Feature.POLL_DEADLINES)) {
            String command = "/boards deadline " + id + " ";
            core.compat().platform().sendMessage(sender, lang.component(sender, "qol.set-deadline", "time", deadlineExample())
                    .clickEvent(ClickEvent.runCommand(command + "set")).append(Component.space())
                    .append(button(sender, "qol.clear-deadline", command + "clear")));
        }
        core.compat().platform().sendMessage(sender, button(sender, polls.closed(id) ? "button-open" : "button-close", "/boards poll " + id + (polls.closed(id) ? " open" : " close"))
                .append(Component.space()).append(button(sender, "button-reset", "/boards poll " + id + " reset"))
                .append(Component.space()).append(button(sender, "button-refresh", "/boards poll " + id)));
    }

    /** /boards render – render mode in use and Core's packet counters. */
    void render(CommandSender sender) {
        if (off(sender, Feature.BOARDS, Feature.RENDER_INFO)) return;
        String active = packetMode ? "packets" : "entities";
        lang.send(sender, "render-status", "mode", active, "configured", renderMode,
                "reason", packetMode || packetUnavailable == null ? "" : packetUnavailable);
        if (!packetMode) return;
        Map<String, Object> stats = PacketBoards.stats(core.packages().clientDisplays());
        List<Object> values = new ArrayList<>();
        stats.forEach((key, value) -> { values.add(key); values.add(value); });
        lang.send(sender, "render-stats", values.toArray());
    }

    /** Polls on the boards and polls with votes, sorted. */
    Set<String> pollIds() {
        Set<String> ids = new java.util.TreeSet<>(boardPolls);
        ids.addAll(polls.ids());
        return ids;
    }

    /** Ten-step text bar for chat results. */
    static String bar(int percent) {
        int filled = Math.clamp(Math.round(percent / 10f), 0, 10);
        return "|".repeat(filled) + ".".repeat(10 - filled);
    }

    /** A message for the admin: a language key and its placeholder values ({@code created} when a board was made). */
    record Outcome(String key, Object... values) {
        boolean created() { return "created".equals(key); }
    }

    /** Why no board {@code name} can be made (bad name, taken, unreadable boards.yml); null when the name is free. */
    private Outcome nameProblem(String name) {
        if (!name.matches("[a-z0-9_-]{1,32}")) return new Outcome("bad-name");
        if (boards.containsKey(name)) return new Outcome("exists", "name", name);
        YamlConfiguration yaml = readBoards();
        if (yaml == null) return new Outcome("failed");
        ConfigurationSection savedBoards = yaml.getConfigurationSection("boards");
        if (savedBoards != null && savedBoards.getKeys(false).stream().anyMatch(name::equalsIgnoreCase)) return new Outcome("exists", "name", name);
        return null;
    }

    /** The checks of {@code /boards create} before the wall: switch, name and size (menu "New board"). Null when fine. */
    Outcome newBoardProblem(String name, int width, int height) {
        if (!on(Feature.BOARDS)) return new Outcome("feature-off");
        Outcome bad = nameProblem(name);
        if (bad != null) return bad;
        if (width < 1 || height < 1 || width > 16 || height > 16) return new Outcome("bad-size");
        return null;
    }

    /** Whether a {@code width} x {@code height} board fits on {@code face} of {@code wall}; null when it does. */
    Outcome room(Block wall, BlockFace face, int width, int height) { return roomAt(wall, face, width, height); }

    private Outcome roomAt(Block wall, BlockFace face, int width, int height) {
        if (wall == null || face == null || face.getModY() != 0 || face.getModX() != 0 && face.getModZ() != 0) return new Outcome("look-at-wall");
        int fx = face.getModX(), fz = face.getModZ();
        Block first = wall.getRelative(face);
        // the block you look at is the top-left corner
        for (int ty = 0; ty < height; ty++) for (int tx = 0; tx < width; tx++) {
            int[] at = Geometry.tile(first.getX(), first.getY(), first.getZ(), fx, fz, tx, ty);
            for (Board other : savedLayouts.values()) {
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
        if (off(sender, Feature.BOARDS)) return;
        Player player = sender instanceof Player p ? p : null;
        if (args.length > 4 && args.length < 9) { lang.send(sender, "usage-create-console"); return; }
        if (args.length < 4 || player == null && args.length < 9) { lang.send(sender, player == null ? "usage-create-console" : "usage-create"); return; }
        String name = args[1].toLowerCase(Locale.ROOT);
        Outcome bad = nameProblem(name);
        if (bad != null) { lang.send(sender, bad.key(), bad.values()); return; }
        int width, height;
        try { width = Integer.parseInt(args[2]); height = Integer.parseInt(args[3]); } catch (NumberFormatException wrong) { lang.send(sender, args.length >= 9 ? "usage-create-console" : "usage-create"); return; }
        if (width < 1 || height < 1 || width > 16 || height > 16) { lang.send(sender, "bad-size"); return; }
        Block wall;
        BlockFace face;
        if (args.length >= 9) {
            // create <name> <w> <h> <world> <x> <y> <z> <facing>: the wall block and the side the board faces
            World target = Bukkit.getWorld(args[4]);
            if (target == null) { lang.send(sender, "usage-create-console"); return; }
            try {
                wall = target.getBlockAt(Integer.parseInt(args[5]), Integer.parseInt(args[6]), Integer.parseInt(args[7]));
                face = BlockFace.valueOf(args[8].toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException wrong) { lang.send(sender, "usage-create-console"); return; }
        } else {
            wall = player.getTargetBlockExact(10);
            face = core.compat().platform().getTargetBlockFace(player, 10);
        }
        // the wall is checked on the thread that owns it (Folia: the console names any place)
        Block wallBlock = wall;
        BlockFace facing = face;
        Runnable create = () -> {
            Outcome outcome = writeBoard(player, name, width, height, wallBlock, facing, readBoards());
            if (outcome != null) lang.send(sender, outcome.key(), outcome.values());
        };
        atPlace(this, wall == null ? null : wall.getLocation(), create);
    }

    /**
     * Menu "New board" after the wall was picked: every check of {@code /boards create} again (another admin may have
     * taken the name or hung something there meanwhile), then the same board is written.
     */
    Outcome createBoard(Player player, String name, int width, int height, Block wall, BlockFace face) {
        Outcome bad = newBoardProblem(name, width, height);
        if (bad != null) return bad;
        return writeBoard(player, name, width, height, wall, face, readBoards());
    }

    /** Returns null on an area denial, for which Core handles player feedback. */
    private Outcome writeBoard(Player player, String name, int width, int height, Block wall, BlockFace face, YamlConfiguration yaml) {
        if (wall != null && !flags().allowed(BoardFlags.Key.CREATE, player, wall.getLocation(), true)) return null;
        Outcome noRoom = roomAt(wall, face, width, height);
        if (noRoom != null) return noRoom;
        if (yaml == null) return new Outcome("failed");
        int fx = face.getModX(), fz = face.getModZ();
        Block first = wall.getRelative(face);
        World world = wall.getWorld();
        List<Integer> maps = new ArrayList<>();
        boolean glow = getConfig().getBoolean("defaults.glow", true);
        // packet mode needs neither item frames nor server maps; they are made if the board ever switches to entities
        if (!packetMode) for (int ty = 0; ty < height; ty++) for (int tx = 0; tx < width; tx++) {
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
        yaml.set(base + ".background", getConfig().getString("defaults.background", "#252a33"));
        yaml.set(base + ".refresh-seconds", 5);
        yaml.set(base + ".maps", maps);
        var template = getConfig().getMapList("defaults.template");
        yaml.set(base + ".elements", getConfig().isList("defaults.template") ? template : starter(width, height));
        yaml.set(base + ".clicks", List.of());
        if (!write(boardsFile, yaml)) return new Outcome("failed");
        load();
        return new Outcome("created", "name", name, "size", width + "x" + height);
    }

    /** Localized starter heading, greeting, player face and online counter. */
    private List<Map<String, Object>> starter(int width, int height) {
        int w = width * Geometry.TILE, h = height * Geometry.TILE;
        List<Map<String, Object>> elements = new ArrayList<>();
        elements.add(new LinkedHashMap<>(Map.of("type", "rect", "x", 0, "y", 0, "width", w, "height", Math.max(18, h / 6), "color", "#e3b04b")));
        elements.add(new LinkedHashMap<>(Map.of("type", "text", "x", 0, "y", Math.max(1, h / 48), "size", Math.max(10, h / 9), "align", "center",
                "color", "#252a33", "shadow", false, "text", "<b>" + lang.plain(Bukkit.getConsoleSender(), "board-heading"))));
        if (h >= 128) elements.add(new LinkedHashMap<>(Map.of("type", "head", "x", 12, "y", h / 6 + 14, "size", Math.min(64, h / 3))));
        elements.add(new LinkedHashMap<>(Map.of("type", "text", "x", h >= 128 ? Math.min(64, h / 3) + 24 : 8, "y", h / 6 + 16, "size", Math.max(10, h / 12),
                "text", lang.plain(Bukkit.getConsoleSender(), "board-greeting") + " <gold>{player}</gold>!<br><gray>{online}/{max} · {time}")));
        return elements;
    }

    void info(CommandSender sender, String[] args) {
        if (off(sender, Feature.BOARDS)) return;
        BoardRuntime runtime = args.length > 1 ? boards.get(args[1].toLowerCase(Locale.ROOT)) : null;
        if (runtime == null) { lang.send(sender, "unknown-board", "name", args.length > 1 ? args[1] : ""); return; }
        Board b = runtime.board;
        lang.send(sender, "info", "name", b.name, "size", b.width + "x" + b.height, "pixels", b.pixelWidth() + "×" + b.pixelHeight(),
                "where", b.world + " " + b.x + " " + b.y + " " + b.z + " " + Board.facingName(b.facingX, b.facingZ),
                "elements", Integer.toString(b.elements.size()), "pages", Integer.toString(b.pages.size()), "clicks", Integer.toString(b.clicks.size()),
                "mode", lang.plain(sender, runtime.perPlayer() ? "info-per-player" : "info-shared"), "maps", args.length > 2 && "maps".equalsIgnoreCase(args[2]) ? b.maps.toString() : Integer.toString(b.width * b.height));
    }

    /** {@code /boards photos NAME [gallery|newest|player:NAME]}: the board becomes a slideshow of Snapshot photos. */
    void photos(CommandSender sender, String rawName, String rawSource) {
        if (photosOff) { lang.send(sender, "feature-off"); return; }
        if (off(sender, Feature.BOARDS)) return;
        String name = rawName == null ? "" : rawName.toLowerCase(Locale.ROOT);
        BoardRuntime runtime = boards.get(name);
        if (runtime == null) { lang.send(sender, "unknown-board", "name", name); return; }
        if ((rawSource == null || "all:".equals(rawSource)) && sender instanceof Player player) {
            String prefix = rawSource == null ? "" : "all:";
            var choices = new ArrayList<DialogButton>();
            if (prefix.isEmpty()) choices.add(choice(Component.text("gallery"), () -> photos(player, name, "gallery")));
            choices.add(choice(Component.text("newest"), () -> photos(player, name, prefix + "newest")));
            choices.add(choice(lang.component(player, "qol.player"), () -> input(player, "qol.photos", "qol.player", player.getName(), 16,
                    value -> photos(player, name, prefix + "player:" + value.strip()), () -> photos(player, name, rawSource), this::admin)));
            if (prefix.isEmpty()) choices.add(choice(lang.component(player, "include-private"), () -> photos(player, name, "all:")));
            choices(player, lang.component(player, prefix.isEmpty() ? "qol.photos" : "include-private"), List.of(), choices, this::admin, () -> {});
            return;
        }
        String source = rawSource == null || rawSource.isBlank() ? "gallery" : rawSource.strip();
        String file = SnapshotPhotos.PREFIX + source;
        if (!source.matches("(?i)(gallery|(all:)?(newest|player:.+))")) {
            lang.send(sender, "photos-usage"); return;
        }
        var directory = getDataFolder().toPath().getParent().resolve("VystormSnapshot/photos");
        if (!java.nio.file.Files.isDirectory(directory)) { lang.send(sender, "photo-missing"); return; }
        var album = YamlConfiguration.loadConfiguration(directory.resolve("album.yml").toFile());
        var gallery = YamlConfiguration.loadConfiguration(directory.resolve("gallery.yml").toFile());
        if (SnapshotPhotos.select(album, gallery, file, 120).stream().noneMatch(id -> java.nio.file.Files.isRegularFile(directory.resolve(id + ".png")))) {
            lang.send(sender, "photo-empty", "source", source); return;
        }
        YamlConfiguration yaml = readBoards();
        if (yaml == null) { lang.send(sender, "failed"); return; }
        String base = "boards." + runtime.board.name;
        var detail = lang.component(sender, "qol.replace", "name", name, "source", source,
                "elements", yaml.getList(base + ".elements", List.of()).size(), "pages", yaml.getList(base + ".pages", List.of()).size());
        confirmBoard(sender, runtime, yaml, detail, fresh -> {
            if (!off(sender, Feature.PHOTOS)) replacePhotos(sender, runtime, fresh, base, file, name, source);
        });
    }

    private void confirmBoard(CommandSender sender, BoardRuntime runtime, YamlConfiguration original, Component detail,
                              java.util.function.Consumer<YamlConfiguration> apply) {
        String path = "boards." + runtime.board.name;
        var section = original.getConfigurationSection(path);
        if (section == null) { lang.send(sender, "qol.expired"); return; }
        String snapshot = boardSnapshot(section);
        confirm(sender, detail, () -> {
            if (off(sender, Feature.BOARDS)) return;
            var fresh = readBoards();
            if (fresh == null || boards.get(runtime.board.name.toLowerCase(Locale.ROOT)) != runtime || !snapshot.equals(boardSnapshot(fresh.getConfigurationSection(path)))) {
                lang.send(sender, "qol.expired"); return;
            }
            apply.accept(fresh);
        });
    }

    static String boardSnapshot(ConfigurationSection section) {
        if (section == null) return "";
        YamlConfiguration copy = new YamlConfiguration();
        copy.set("board", section);
        return copy.saveToString();
    }

    private void replacePhotos(CommandSender sender, BoardRuntime runtime, YamlConfiguration yaml, String base,
                               String file, String name, String source) {
        yaml.set(base + ".elements", List.of(new LinkedHashMap<>(Map.of("type", "image", "file", file, "x", 0, "y", 0,
                "width", runtime.board.pixelWidth(), "height", runtime.board.pixelHeight()))));
        yaml.set(base + ".pages", null);
        yaml.set(base + ".clicks", null);
        if (!write(boardsFile, yaml)) { lang.send(sender, "failed"); return; }
        load();
        lang.send(sender, "photos-set", "name", name, "source", source);
    }

    /** {@code /boards import BOARD decentholograms|fancyholograms HOLOGRAM}: replaces the board's content after a confirmation. */
    void importHologram(CommandSender sender, String name, String sourceName, String hologram) {
        if (off(sender, Feature.BOARDS)) return;
        String key = name == null ? "" : name.toLowerCase(Locale.ROOT);
        BoardRuntime runtime = boards.get(key);
        if (runtime == null) { lang.send(sender, "unknown-board", "name", key); return; }
        HologramImport.Source source = HologramImport.Source.parse(sourceName);
        if (source == null || hologram == null || hologram.isBlank()) { lang.send(sender, "import-usage"); return; }
        HologramImport.Result result = HologramImport.read(getDataFolder().getParentFile(), source, hologram);
        if (result == null) { lang.send(sender, "import-missing", "source", source.folder, "hologram", hologram); return; }
        int lines = result.pages().stream().mapToInt(List::size).sum();
        if (lines == 0) { lang.send(sender, "import-empty", "hologram", hologram, "skipped", Integer.toString(result.skipped())); return; }
        Board board = runtime.board;
        YamlConfiguration yaml = readBoards();
        if (yaml == null) { lang.send(sender, "failed"); return; }
        confirmBoard(sender, runtime, yaml, lang.component(sender, "qol.import", "name", key, "hologram", hologram, "source", source.folder),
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
                    if (!write(boardsFile, fresh)) { lang.send(sender, "failed"); return; }
                    load();
                    lang.send(sender, "import-done", "name", key, "lines", Integer.toString(lines),
                            "pages", Integer.toString(result.pages().size()), "skipped", Integer.toString(result.skipped()));
                });
    }

    void remove(CommandSender sender, String[] args) {
        if (off(sender, Feature.BOARDS)) return;
        if (args.length < 2) { lang.send(sender, "usage-remove"); return; }
        String name = args[1].toLowerCase(Locale.ROOT);
        BoardRuntime runtime = boards.get(name);
        if (runtime == null) { lang.send(sender, "unknown-board", "name", name); return; }
        Board board = runtime.board;
        YamlConfiguration yaml = readBoards();
        if (yaml == null) { lang.send(sender, "failed"); return; }
        confirmBoard(sender, runtime, yaml, lang.component(sender, "qol.remove", "name", name, "world", board.world,
                "x", board.x, "y", board.y, "z", board.z), fresh -> deleteBoard(sender, board, name, fresh));
    }

    private void deleteBoard(CommandSender sender, Board board, String name, YamlConfiguration yaml) {
        yaml.set("boards." + board.name, null);
        if (!write(boardsFile, yaml)) { lang.send(sender, "failed"); return; }
        World world = Bukkit.getWorld(board.world);
        if (world == null || tasks == null || !TaskGroup.regionThreaded()) {
            int removed = world == null ? 0 : deleteFrames(world, board, null);
            load();
            lang.send(sender, "removed", "name", name, "frames", Integer.toString(removed));
            return;
        }
        load();
        // Folia: the frames of each chunk go on that chunk's region thread; the count is told when the last chunk is done
        List<int[]> chunks = chunksOf(board);
        java.util.concurrent.atomic.AtomicInteger removed = new java.util.concurrent.atomic.AtomicInteger(), left = new java.util.concurrent.atomic.AtomicInteger(chunks.size());
        for (int[] chunk : chunks) {
            int cx = chunk[0], cz = chunk[1];
            tasks.region(world, cx, cz, () -> {
                try { if (world.isChunkLoaded(cx, cz)) removed.addAndGet(deleteFrames(world, board, world.getChunkAt(cx, cz))); }
                finally { if (left.decrementAndGet() == 0) lang.send(sender, "removed", "name", name, "frames", Integer.toString(removed.get())); }
            });
        }
    }

    /** Removes the item frames of a deleted board (in loaded chunks, or only in {@code only}). */
    private int deleteFrames(World world, Board board, org.bukkit.Chunk only) {
        int removed = 0;
        for (int ty = 0; ty < board.height; ty++) for (int tx = 0; tx < board.width; tx++) {
            int[] at = Geometry.tile(board.x, board.y, board.z, board.facingX, board.facingZ, tx, ty);
            if (only != null && (only.getX() != at[0] >> 4 || only.getZ() != at[2] >> 4)) continue;
            Block spot = world.getBlockAt(at[0], at[1], at[2]);
            for (Entity entity : world.getNearbyEntities(org.bukkit.util.BoundingBox.of(spot).expand(0.05), e -> e instanceof ItemFrame)) {
                if (entity.isValid() && board.name.equals(entity.getPersistentDataContainer().get(boardKey, PersistentDataType.STRING))) { entity.remove(); removed++; }
            }
        }
        return removed;
    }

}
