package at.esoren.vystormboards;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.compat.dialog.*;
import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage;
import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStages;
import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.schedule.TaskGroup;
import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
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
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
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

/**
 * Vystorm Boards: dynamic billboards made of item frames and maps. Boards show images, MiniMessage texts with
 * placeholders (built-in and PlaceholderAPI), player faces and coloured shapes, can differ per viewer and run
 * commands when clicked. Defined in boards.yml; {@code /boards create} hangs a new one on the wall you look at.
 */
public final class BoardsPlugin implements Listener {
    private List<Map<String, Object>> starter(int width, int height) { return admin().starter(width, height); }
    private void replacePhotos(CommandSender sender, BoardRuntime runtime, YamlConfiguration yaml, String base, String file, String name, String source) { admin().replacePhotos(sender, runtime, yaml, base, file, name, source); }

    private BoardStore storePart;
    /** The BoardStore part, made on first use (also on a Mockito mock in tests). */
    private BoardStore store() { BoardStore part = storePart; if (part == null) storePart = part = new BoardStore(this); return part; }
    private void load() { store().load(); }
    private void resolveRenderMode() { store().resolveRenderMode(); }
    private int removeFrames(Board board, org.bukkit.Chunk only) { return store().removeFrames(board, only); }
    private void restoreFrames(Board board, org.bukkit.Chunk only) { store().restoreFrames(board, only); }
    private void reconcileFrames(java.util.Collection<? extends Entity> entities) { store().reconcileFrames(entities); }
    private YamlConfiguration readBoards() { return store().readBoards(); }
    private YamlConfiguration readData(File file) { return store().readData(file); }
    private void retryUnreadable() { store().retryUnreadable(); }
    private void saveData() { store().saveData(); }
    private boolean write(File file, YamlConfiguration yaml) { return store().write(file, yaml); }
    private void scheduleSave() { store().scheduleSave(); }

    private BoardContent contentPart;
    /** The BoardContent part, made on first use (also on a Mockito mock in tests). */
    private BoardContent content() { BoardContent part = contentPart; if (part == null) contentPart = part = new BoardContent(this); return part; }
    private int page(Board board, Player viewer, long now) { return content().page(board, viewer, now); }
    private long guestbookWait(Player player, String book, long now) { return content().guestbookWait(player, book, now); }
    void guestbook(CommandSender sender, String id, String action, String number) { content().guestbook(sender, id, action, number); }
    String placeholders(String text, Player viewer, Board board) { return content().placeholders(text, viewer, board); }
    int[] editorPixels(Board board, Player viewer, int page) { return content().editorPixels(board, viewer, page); }

    private BoardClicks clicksPart;
    /** The BoardClicks part, made on first use (also on a Mockito mock in tests). */
    private BoardClicks clicks() { BoardClicks part = clicksPart; if (part == null) clicksPart = part = new BoardClicks(this); return part; }
    private double reach(Player player) { return clicks().reach(player); }
    private void click(Player player, BoardRuntime runtime) { clicks().click(player, runtime); }
    private String optionLabel(CommandSender viewer, String poll, String option) { return clicks().optionLabel(viewer, poll, option); }
    private void signBook(Player player, String book, String key, int seconds, String initial) { clicks().signBook(player, book, key, seconds, initial); }

    private BoardRankings rankingsPart;
    /** The BoardRankings part, made on first use (also on a Mockito mock in tests). */
    private BoardRankings rankings() { BoardRankings part = rankingsPart; if (part == null) rankingsPart = part = new BoardRankings(this); return part; }
    List<Leaderboards.Ranked> ranking(String source, boolean lowest) { return rankings().ranking(source, lowest); }
    RankingReader rankingReader() { return rankings().rankingReader(); }
    Board.Top effective(Board.Top top) { return rankings().effective(top); }
    private String emptyRanking(String source) { return rankings().emptyRanking(source); }
    private boolean lowest(String source) { return rankings().lowest(source); }
    private void sample() { rankings().sample(); }
    private void sample(Player player, long now) { rankings().sample(player, now); }
    private void seed() { rankings().seed(); }
    String label(String source) { return rankings().label(source); }
    String label(CommandSender viewer, String source) { return rankings().label(viewer, source); }
    private String text(CommandSender viewer, String textOrRef) { return rankings().text(viewer, textOrRef); }
    Map<String, Leaderboards.Ranked> places(String player) { return rankings().places(player); }
    String format(String source, double value) { return rankings().format(source, value); }

    private BoardAdmin adminPart;
    /** The BoardAdmin part, made on first use (also on a Mockito mock in tests). */
    private BoardAdmin admin() { BoardAdmin part = adminPart; if (part == null) adminPart = part = new BoardAdmin(this); return part; }
    void menu(Player player) { admin().menu(player); }
    List<String> savedNames() { return admin().savedNames(); }
    void picker(Player player, String search, int requested) { admin().picker(player, search, requested); }
    void rankingMenu(Player viewer, String name, int requested, Runnable back) { admin().rankingMenu(viewer, name, requested, back); }
    void openNewBoard(Player player) { admin().openNewBoard(player); }
    void edit(Player player, String name) { admin().edit(player, name); }
    void reload(CommandSender sender) { admin().reload(sender); }
    void list(CommandSender sender) { admin().list(sender); }
    List<String> topSuggestions() { return admin().topSuggestions(); }
    void top(CommandSender sender, String[] args) { admin().top(sender, args); }
    void deadline(CommandSender sender, String[] args) { admin().deadline(sender, args); }
    void poll(CommandSender sender, String[] args) { admin().poll(sender, args); }
    void render(CommandSender sender) { admin().render(sender); }
    Set<String> pollIds() { return admin().pollIds(); }
    Outcome newBoardProblem(String name, int width, int height) { return admin().newBoardProblem(name, width, height); }
    Outcome room(Block wall, BlockFace face, int width, int height) { return admin().room(wall, face, width, height); }
    void create(CommandSender sender, String[] args) { admin().create(sender, args); }
    Outcome createBoard(Player player, String name, int width, int height, Block wall, BlockFace face) { return admin().createBoard(player, name, width, height, wall, face); }
    void info(CommandSender sender, String[] args) { admin().info(sender, args); }
    void photos(CommandSender sender, String rawName, String rawSource) { admin().photos(sender, rawName, rawSource); }
    void showRanking(CommandSender sender, String rawName, String source) { admin().showRanking(sender, rawName, source); }
    void importHologram(CommandSender sender, String name, String sourceName, String hologram) { admin().importHologram(sender, name, sourceName, hologram); }
    void remove(CommandSender sender, String[] args) { admin().remove(sender, args); }

    final JavaPlugin owner;

    BoardsPlugin(JavaPlugin owner) { this.owner = owner; }
    JavaPlugin owner() { return owner; }
    java.util.logging.Logger getLogger() { return owner.getLogger(); }
    org.bukkit.configuration.file.FileConfiguration getConfig() { return owner.getConfig(); }
    File getDataFolder() { return owner.getDataFolder(); }
    boolean isEnabled() { return owner.isEnabled(); }
    void reloadConfig() { owner.reloadConfig(); }

    /** The Core hub; set first thing in onEnable. */
    API core;
    Lang lang;
    BoardFlags flags;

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
    MapColors colors;
    Assets assets;
    Composer composer;
    BoardEditor editor;
    /** Menu "New board" (1.22.0); null when Core refused the panel. */
    NewBoardPanel newBoard;
    File boardsFile;
    NamespacedKey boardKey;
    // on Folia the boards are drawn and clicked on the threads of all players who see them: thread-safe maps; boards
    // keeps the boards.yml order (copy-on-write snapshot, changed only on load and edits)
    final Map<String, BoardRuntime> boards = new CopyOnWriteMap<>();
    final Map<Integer, BoardRuntime.Tile> tilesByMap = new java.util.concurrent.ConcurrentHashMap<>();
    record Hit(BoardRuntime runtime, int index, long time) {}
    final Map<UUID, Hit> lastClick = java.util.Collections.synchronizedMap(new HashMap<>());
    /** When a player last dropped an item: the client swings its arm for that too, which is no click on a board. */
    private final Map<UUID, Long> lastDrop = java.util.Collections.synchronizedMap(new HashMap<>());
    final ClickCooldowns cooldowns = new ClickCooldowns();
    final PageNavigation navigation = new PageNavigation();
    static final java.util.regex.Pattern PAPI_TOKEN = java.util.regex.Pattern.compile("%[^%\\s]+%");
    Map<String, String> optionLabels = Map.of();
    Map<String, Board> savedLayouts = Map.of();
    Set<String> invalidLayouts = Set.of();
    Method papi;
    int fps = 4;
    TaskGroup tasks;
    final Leaderboards leaderboards = new Leaderboards();
    final Polls polls = new Polls();
    final Guestbooks guestbooks = new Guestbooks();
    long nextGuestbookPrune;
    final Map<String, Long> guestbookCooldowns = java.util.Collections.synchronizedMap(new HashMap<>());
    File cooldownFile;
    File leaderboardsFile, pollsFile, guestbooksFile;
    /** Data files that failed to load: never overwritten, so a typo cannot wipe rankings or votes. */
    final Set<File> unreadable = java.util.Collections.synchronizedSet(new HashSet<>());
    volatile boolean savePending;
    boolean rankingsOn, pollsOn, allowChange, seedOffline, playerMenuOn;
    /** Feature switches read in load(): world-clock.enabled, page-editor.enabled and snapshot-photos.enabled set to false. */
    boolean clockOff, editorOff, photosOff;
    int maxPlayers = 1000;
    /** Ranking sources in use (first top element per source), stat/placeholder sources that get sampled. */
    final Map<String, Board.Top> rankingTops = new LinkedHashMap<>();
    final Set<String> sampled = new HashSet<>();
    /** minigames:COURSE sources in use: read from Vystorm Minigames on the same timer as the sampled ones. */
    Set<String> courseSources = new HashSet<>();
    MinigamesSource minigames = new MinigamesSource(Bukkit::getServicesManager, this::getLogger);
    /** namespace:key sources in use: rankings of other plugins, read through Vystorm Core's placeholders on the same timer. */
    Set<String> rankingSources = new HashSet<>();
    /** minigames: sources that Vystorm Minigames declares as Core rankings at the last sample (read like namespace:key). */
    Set<String> coreCourses = Set.of();
    PlaceholderRankings placeholderRankings = new PlaceholderRankings(rankings()::rankingReader, this::getLogger);
    RankingReader rankingReader;
    boolean rankingReaderChecked;
    final Set<String> badSources = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Poll ids used by click areas on the boards (shown in /boards poll before the first vote). */
    final Set<String> boardPolls = new java.util.TreeSet<>();
    record Cached(List<Leaderboards.Ranked> ranking, long at) {}
    final Map<String, Cached> objectiveCache = new java.util.concurrent.ConcurrentHashMap<>();
    BukkitTask seeding;
    /** render-mode as configured (auto, packets, entities) and whether boards currently run as Core packet walls. */
    String renderMode = "auto";
    boolean packetMode;
    String packetUnavailable;
    PacketBoards packets;
    /** Every feature switch as read in load(); all on until the first load (and in tests that build the plugin by hand). */
    Feature.Switches switches;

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
        YamlConfiguration saved = store().readData(leaderboardsFile);
        if (saved != null) leaderboards.load(saved);
        cooldownFile = new File(getDataFolder(), "cooldowns.yml");
        saved = store().readData(cooldownFile);
        if (saved != null) cooldowns.load(saved, System.currentTimeMillis());
        saved = store().readData(pollsFile);
        if (saved != null) polls.load(saved);
        guestbooksFile = new File(getDataFolder(), "guestbooks.yml");
        saved = store().readData(guestbooksFile);
        if (saved != null) guestbooks.load(saved);
        composer.rankings(new Composer.Rankings() {
            @Override public List<Leaderboards.Ranked> ranking(String source, boolean lowest) { return BoardsPlugin.this.ranking(source, lowest); }
            @Override public String empty(String source) { return rankings().emptyRanking(source); }
            @Override public Board.Top effective(Board.Top top) { return BoardsPlugin.this.effective(top); }
        });
        store().load();
        editor = new BoardEditor(this, core, boardsFile.toPath());
        editor.registerPanel();
        editor.previewEvents(core.priority().stages());
        try { newBoard = NewBoardPanel.register(this, core); }
        catch (RuntimeException failure) { getLogger().fine("New board menu unavailable; /boards create still works: " + failure); }
        owner.getServer().getPluginManager().registerEvents(editor, owner);
        owner.getServer().getPluginManager().registerEvents(this, owner);
        handleSharedEvents(core.priority().stages());
        core.settings().config().register(owner, "config.yml", store()::load);
        core.settings().config().registerAll(owner, store()::load);
        declareSwitches(core.settings().config(), owner, lang);
        try { registerPlaceholders(core.placeholders()); }
        catch (RuntimeException failure) { getLogger().log(Level.WARNING, "Placeholders not registered", failure); }
        registerCommands();
        BoardsMenuEntries.register(this, core);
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
        core.command().register(owner, lang, BoardsCommands.commandSpec(this));
    }

    /** The namespace {@code boards} with the values of polls, guestbooks and rankings (server thread; empty when switched off). */
    void registerPlaceholders(Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderInterface registry) {
        BoardsPlaceholders.register(registry, owner, new BoardsPlaceholders.Source() {
            @Override public boolean on(Feature feature) { return BoardsPlugin.this.on(feature); }
            @Override public Polls polls() { return polls; }
            @Override public Guestbooks guestbooks() { return guestbooks; }
            @Override public java.util.Collection<String> rankingSources() { return rankingTops.keySet(); }
            @Override public List<Leaderboards.Ranked> ranking(String source) { return BoardsPlugin.this.ranking(source, rankings().lowest(source)); }
            @Override public String format(String source, double value) { return BoardsPlugin.this.format(source, value); }
            @Override public int boards() { return boards.size(); }
        }, key -> lang == null ? key : lang.ref(key));
    }

    // ------------------------------------------------------------------ feature switches

    private Feature.Switches switches() { return switches == null ? Feature.Switches.without() : switches; }

    private boolean on(Feature feature) { return switches().on(feature); }
    /** {@link #on} for {@link BoardsCommands}: static, so a mocked plugin in tests still answers from its real switches. */
    static boolean on(BoardsPlugin plugin, Feature feature) { return plugin.on(feature); }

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
        store().saveData();
        if (packets != null) packets.clear();
        for (var entry : tilesByMap.entrySet()) {
            MapView view = Bukkit.getMap(entry.getKey());
            if (view != null) view.removeRenderer(entry.getValue());
        }
        tilesByMap.clear();
        boards.clear();
    }

    /** The YAML error of config.yml found by the last load ("line L, column C: ..."), null when it parsed. */
    String configProblem, boardsProblem;
    boolean configLoaded;

    /**
     * Reads config.yml for start and reload. A file with a YAML error is left byte-identical and the error logged once;
     * false is returned so that a reload keeps the last good settings and boards (Bukkit would hand back the jar defaults).
     */
    boolean readConfig() {
        configProblem = core.data().yaml().problem(new File(getDataFolder(), "config.yml"));
        if (configProblem != null) {
            getLogger().severe("config.yml has a YAML error at " + configProblem + ". The file was left unchanged; "
                    + (configLoaded ? "the last working settings stay in use." : "the default settings are used.") + " Fix it and run /boards reload.");
            return false;
        }
        reloadConfig();
        return true;
    }

    // ------------------------------------------------------------------ render mode (item frames or Core packets)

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
        if (configLoaded) store().reconcileFrames(event.getEntities());
        if (here.isEmpty()) return;
        tasks.regionLater(new Location(chunk.getWorld(), chunk.getX() << 4, 0, chunk.getZ() << 4), 1, () -> {
            if (!chunk.isLoaded()) return;
            for (BoardRuntime runtime : here) {
                if (boards.get(runtime.board.name.toLowerCase(Locale.ROOT)) != runtime) continue; // reloaded meanwhile
                if (packetMode && packets.has(runtime.board.name.toLowerCase(Locale.ROOT))) store().removeFrames(runtime.board, chunk);
                else store().restoreFrames(runtime.board, chunk);
            }
        });
    }

    // ------------------------------------------------------------------ saved data (leaderboards.yml, polls.yml)

    // ------------------------------------------------------------------ rankings

    Lang lang() { return lang; }

    boolean playerMenuOn() { return rankingsOn && playerMenuOn && !rankingTops.isEmpty(); }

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

    boolean guestbooksOn() { return on(Feature.BOARDS) && on(Feature.GUESTBOOKS); }

    /**
     * Fills a board text for one viewer. Guestbook lines are written by players, so they are put in LAST: no later
     * pass (built-in tokens, countdowns, the clock, PlaceholderAPI) ever reads them, and {@link Guestbooks#clean}
     * already removed {@code <}, {@code >} and {@code §}, so they cannot carry MiniMessage either.
     */
    static final java.util.regex.Pattern DISABLED_VOTE = java.util.regex.Pattern.compile("(?i)\\{votes?:[^}]*}");
    static final java.util.regex.Pattern DISABLED_BOOK = java.util.regex.Pattern.compile("(?i)\\{guestbook:[^}]*}");
    static final java.util.regex.Pattern DISABLED_COUNTDOWN = java.util.regex.Pattern.compile("(?i)\\{countdown:[^}]*}");

    static boolean allowed(Player viewer, String permission) { return Board.permitted(permission, viewer::hasPermission); }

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
        if (event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND) clicks().click(event.getPlayer(), boardOf(event.getRightClicked()));
    }

    /** Stage PROTECT, registered in {@link #handleSharedEvents}: the frame takes no damage. */
    public void onFrameHit(EntityDamageByEntityEvent event) {
        if (protectedFrame(event.getEntity(), event.getDamager())) event.setCancelled(true);
    }

    /** Stage ACT, registered in {@link #handleSharedEvents} for cancelled hits too: the left-click on a board. */
    public void onLeftClick(EntityDamageByEntityEvent event) {
        if (!boardFrame(event.getEntity())) return;
        if (event.getDamager() instanceof Player player) clicks().click(player, boardOf(event.getEntity()));
    }

    /** Extra reach for the arm swing: the server knows the player's place a little later than the client aimed. */
    static final double SWING_TOLERANCE = 0.25;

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
        BoardRuntime runtime = clicks().aimedAt(player);
        if (runtime != null) clicks().click(player, runtime);
    }

    /** Dropping an item swings the arm as well (the drop arrives first): remembered so it is not taken for a click. */
    @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
    public void onDrop(PlayerDropItemEvent event) { lastDrop.put(event.getPlayer().getUniqueId(), System.currentTimeMillis()); }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) { assets.forgetFace(event.getPlayer().getUniqueId(), event.getPlayer().getName()); }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (rankingsOn && !sampled.isEmpty()) { rankings().sample(event.getPlayer(), System.currentTimeMillis()); store().scheduleSave(); }
        lastClick.remove(id);
        lastDrop.remove(id);

        cooldowns.prune(id, System.currentTimeMillis());
        for (BoardRuntime runtime : boards.values()) runtime.disconnect(id);
        for (BoardRuntime.Tile tile : tilesByMap.values()) tile.forget(id);
        if (packets != null) packets.forget(id);
    }

    // ------------------------------------------------------------------ commands

    static String boardSnapshot(ConfigurationSection section) {
        if (section == null) return "";
        YamlConfiguration copy = new YamlConfiguration();
        copy.set("board", section);
        return copy.saveToString();
    }

    /** {@link #off} for BoardAdmin: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static boolean off(BoardsPlugin plugin, CommandSender sender, Feature... features) { return plugin.off(sender, features); }

    /** {@link #readBoards} for BoardAdmin: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static YamlConfiguration readBoards(BoardsPlugin plugin) { return plugin.readBoards(); }

    /** {@link #load} for BoardAdmin: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static void load(BoardsPlugin plugin) { plugin.load(); }

    /** {@link #lowest} for BoardAdmin: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static boolean lowest(BoardsPlugin plugin, String source) { return plugin.lowest(source); }

    /** {@link #text} for BoardAdmin: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static String text(BoardsPlugin plugin, CommandSender viewer, String textOrRef) { return plugin.text(viewer, textOrRef); }

    /** {@link #scheduleSave} for BoardAdmin: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static void scheduleSave(BoardsPlugin plugin) { plugin.scheduleSave(); }

    /** {@link #seed} for BoardAdmin: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static void seed(BoardsPlugin plugin) { plugin.seed(); }

    /** {@link #flags} for BoardAdmin: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static BoardFlags flags(BoardsPlugin plugin) { return plugin.flags(); }

    /** {@link #optionLabel} for BoardAdmin: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static String optionLabel(BoardsPlugin plugin, CommandSender viewer, String poll, String option) { return plugin.optionLabel(viewer, poll, option); }

    /** {@link #write} for BoardAdmin: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static boolean write(BoardsPlugin plugin, File file, YamlConfiguration yaml) { return plugin.write(file, yaml); }

    /** {@link #page} for BoardClicks: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static int page(BoardsPlugin plugin, Board board, Player viewer, long now) { return plugin.page(board, viewer, now); }

    /** {@link #guestbookWait} for BoardClicks: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static long guestbookWait(BoardsPlugin plugin, Player player, String book, long now) { return plugin.guestbookWait(player, book, now); }

    /** {@link #rankings} for BoardClicks: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static BoardRankings rankings(BoardsPlugin plugin) { return plugin.rankings(); }

    /** {@link #refreshGuestbook} for BoardClicks: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static void refreshGuestbook(BoardsPlugin plugin, String book) { plugin.content().refreshGuestbook(book); }

    /** {@link #boardFrame} for BoardClicks: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static boolean boardFrame(BoardsPlugin plugin, Entity entity) { return plugin.boardFrame(entity); }

    /** {@link #boardOf} for BoardClicks: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static BoardRuntime boardOf(BoardsPlugin plugin, Entity entity) { return plugin.boardOf(entity); }

    /** {@link #confirm} for BoardContent: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static void confirm(BoardsPlugin plugin, CommandSender sender, Component detail, Runnable apply) { plugin.confirm(sender, detail, apply); }

    /** {@link #clicks} for BoardContent: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static BoardClicks clicks(BoardsPlugin plugin) { return plugin.clicks(); }

    /** {@link #content} for BoardStore: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static BoardContent content(BoardsPlugin plugin) { return plugin.content(); }

    /** {@link #attach} for BoardStore: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static void attach(BoardsPlugin plugin, MapView view, BoardRuntime runtime, int index) { plugin.attach(view, runtime, index); }

    /** {@link #store} for BoardAdmin: static, so a mocked BoardsPlugin in tests keeps the real private method. */
    static BoardStore store(BoardsPlugin plugin) { return plugin.store(); }
}
