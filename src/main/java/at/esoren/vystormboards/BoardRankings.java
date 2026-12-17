package at.esoren.vystormboards;

import Vystorm.vystorm_core.compat.dialog.*;
import Vystorm.vystorm_core.CoreApi;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;

/** Rankings of Boards: Core or own leaderboards, objective and statistic sources, sampling, seeding offline players, labels and number formats. Server thread; sample() runs on the region of each player (Folia). */
final class BoardRankings {
    private final BoardsPlugin plugin;

    BoardRankings(BoardsPlugin plugin) { this.plugin = plugin; }

    /** Sorted ranking for a source: stored values for stat/placeholder sources, the live scoreboard for objectives. */
    List<Leaderboards.Ranked> ranking(String source, boolean lowest) {
        if (!plugin.rankingsOn) return List.of();
        return switch (Leaderboards.kind(source)) {
            case "stat", "placeholder" -> plugin.leaderboards.ranking(source, lowest);
            case "objective" -> objective(source, lowest);
            case "minigames" -> plugin.coreCourses != null && plugin.coreCourses.contains(source) && plugin.placeholderRankings != null
                    ? plugin.placeholderRankings.ranking(source, lowest)
                    : plugin.minigames == null ? List.of() : plugin.minigames.ranking(source, lowest);
            case "ranking" -> plugin.placeholderRankings == null ? List.of() : plugin.placeholderRankings.ranking(source, lowest);
            default -> List.of();
        };
    }

    /**
     * Rankings of other plugins through Vystorm Core's placeholders, or null on a Core without them (asked once). The
     * class that names Core's ranking types is first loaded here, after the capability check.
     */
    RankingReader rankingReader() {
        if (plugin.rankingReaderChecked) return plugin.rankingReader;
        plugin.rankingReaderChecked = true;
        if (plugin.core == null) return null;
        plugin.rankingReader = BoardRankings.rankingReader(CoreApi.has("placeholder-rankings"), plugin.core::placeholders, plugin.getLogger());
        return plugin.rankingReader;
    }

    /** Whether a source is read through Core's placeholder rankings (namespace:key, or a minigames: course Minigames declares). */
    boolean viaCore(String source) {
        String kind = Leaderboards.kind(source);
        return kind.equals("ranking") || (kind.equals("minigames") && plugin.coreCourses != null && plugin.coreCourses.contains(source));
    }

    /** The element with the order and format its ranking describes, where the element set none. */
    Board.Top effective(Board.Top top) {
        if (top == null || plugin.placeholderRankings == null || !viaCore(top.source())) return top;
        return plugin.placeholderRankings.info(top.source()).map(info -> top.defaults(info.lowest(), info.format())).orElse(top);
    }

    /** The first top element of a source as drawn (order and format filled in), null if no board shows it. */
    String emptyRanking(String source) {
        if (!plugin.rankingsOn) return "";
        boolean unavailable = switch (Leaderboards.kind(source)) {
            case "placeholder" -> plugin.papi == null;
            case "minigames" -> plugin.coreCourses.contains(source) ? plugin.placeholderRankings.unavailable(source) : plugin.minigames.unavailable(source);
            case "ranking" -> plugin.placeholderRankings.unavailable(source);
            case "objective" -> Bukkit.getScoreboardManager() == null || Bukkit.getScoreboardManager().getMainScoreboard().getObjective(Leaderboards.argument(source)) == null;
            case "stat" -> plugin.badSources.contains(source);
            default -> true;
        };
        return plugin.lang.plain(Bukkit.getConsoleSender(), unavailable ? "action-unavailable" : "ranking-empty");
    }

    Board.Top topOf(String source) { return plugin.effective(plugin.rankingTops.get(source)); }

    /** Smallest value first for this source: the element's order, the ranking's own, else the kind's default. */
    boolean lowest(String source) {
        Board.Top top = topOf(source);
        if (top != null) return top.lowest();
        if (Leaderboards.kind(source).equals("ranking") && plugin.placeholderRankings != null)
            return plugin.placeholderRankings.declared(source).map(RankingReader.Info::lowest).orElse(false);
        return Board.lowestFirst(null, source);
    }

    List<Leaderboards.Ranked> objective(String source, boolean lowest) {
        String key = source + lowest;
        long now = System.currentTimeMillis();
        BoardsPlugin.Cached cached = plugin.objectiveCache.get(key);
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
        plugin.objectiveCache.put(key, new BoardsPlugin.Cached(ranking, now));
        return ranking;
    }

    /** Takes the current values of all online players for the sampled sources. */
    void sample() {
        long now = System.currentTimeMillis();
        // statistics and placeholders of a player are read on his own thread (Folia)
        if (!plugin.sampled.isEmpty()) BoardThreads.eachPlayer(plugin, player -> sample(player, now));
        java.util.function.Function<UUID, String> onlineName = id -> { Player online = Bukkit.getPlayer(id); return online == null ? null : online.getName(); };
        // a minigames: course that Vystorm Minigames declares as a Core ranking is read through Core; the rest by reflection
        plugin.coreCourses = plugin.courseSources.isEmpty() || !plugin.placeholderRankings.available() ? Set.of() : Set.copyOf(plugin.placeholderRankings.declaredAmong(plugin.courseSources));
        Set<String> throughCore = new HashSet<>(plugin.rankingSources);
        throughCore.addAll(plugin.coreCourses);
        plugin.placeholderRankings.sample(throughCore, onlineName);
        Set<String> reflective = new HashSet<>(plugin.courseSources);
        reflective.removeAll(plugin.coreCourses);
        plugin.minigames.sample(reflective, onlineName);
        BoardsPlugin.scheduleSave(plugin);
    }

    void sample(Player player, long now) {
        for (String source : plugin.sampled) {
            Double value = value(player, source);
            if (value != null) plugin.leaderboards.put(source, player.getUniqueId(), player.getName(), value, now, plugin.maxPlayers, 50, lowest(source));
        }
    }

    /** A player's value in a stat or placeholder source; null if it cannot be read (unknown statistic, no PlaceholderAPI). */
    Double value(OfflinePlayer player, String source) {
        String argument = Leaderboards.argument(source);
        try {
            if (Leaderboards.kind(source).equals("stat")) return (double) BoardRankings.statistic(player, argument);
            if (plugin.papi == null || !(player instanceof Player online)) return null;
            String resolved = (String) plugin.papi.invoke(null, online, argument);
            if (resolved == null || resolved.equals(argument) || !resolved.matches(".*[0-9].*")) return null;
            return Board.number(resolved, plugin.composer.numberLocale);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            if (plugin.badSources.add(source)) plugin.getLogger().warning("Ranking source '" + source + "' cannot be read: " + failure);
            return null;
        }
    }

    /**
     * Reads the saved statistics of players who were offline when a stat source was first used (most recently seen first,
     * up to max-players), so playtime and kill rankings are complete from the start. The stats files are read and parsed
     * on an async thread (OfflinePlayer#getStatistic would load each file on the server thread); the values are put into
     * the rankings back on the server thread.
     */
    void seed() {
        if (!plugin.seedOffline || plugin.seeding != null) return;
        List<String> pending = plugin.sampled.stream().filter(s -> Leaderboards.kind(s).equals("stat") && !plugin.leaderboards.seeded(s)).toList();
        if (pending.isEmpty()) return;
        BukkitTask[] self = new BukkitTask[1];
        self[0] = plugin.tasks.later(60, () -> {
            if (plugin.seeding != self[0]) return;
            Map<String, OfflineStats.Key> keys = new LinkedHashMap<>();
            for (String source : pending) {
                try { keys.put(source, OfflineStats.key(Leaderboards.argument(source))); }
                catch (RuntimeException failure) { if (plugin.badSources.add(source)) plugin.getLogger().warning("Ranking source '" + source + "' cannot be read: " + failure); }
            }
            List<OfflinePlayer> players = new ArrayList<>(List.of(Bukkit.getOfflinePlayers()));
            players.removeIf(p -> p.getName() == null || p.isOnline());
            players.sort(Comparator.comparingLong(OfflinePlayer::getLastPlayed).reversed());
            record Seed(UUID id, String name, long lastSeen) {}
            List<Seed> queue = players.subList(0, Math.min(players.size(), plugin.maxPlayers)).stream()
                    .map(p -> new Seed(p.getUniqueId(), p.getName(), p.getLastPlayed())).toList();
            java.nio.file.Path folder = Bukkit.getWorlds().isEmpty() ? null : OfflineStats.folder(Bukkit.getWorlds().getFirst().getWorldFolder().toPath());
            plugin.tasks.async(() -> {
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
                if (!plugin.isEnabled()) return;
                try { plugin.tasks.now(() -> {
                    if (plugin.seeding != self[0]) return;
                    plugin.seeding = null;
                    for (Found f : found) plugin.leaderboards.put(f.source(), f.player().id(), f.player().name(), f.value(), f.player().lastSeen(), plugin.maxPlayers, 50, lowest(f.source()));
                    pending.forEach(plugin.leaderboards::markSeeded);
                    plugin.getLogger().info("Rankings: read saved statistics of " + queue.size() + " players for " + pending
                            + (skipped > 0 ? " (" + skipped + " stats files could not be read)" : ""));
                    plugin.boards.values().forEach(BoardRuntime::invalidate);
                    BoardsPlugin.scheduleSave(plugin);
                }); } catch (org.bukkit.plugin.IllegalPluginAccessException disabledMeanwhile) { }
            });
        });
        plugin.seeding = self[0];
    }

    /** Name of a ranking in chat and menus: the element's label or a readable form of the source. */
    String label(String source) { return plugin.label(null, source); }

    /** The same for {@code viewer}: a ranking of another plugin without an element label shows its own label in the viewer's language. */
    String label(CommandSender viewer, String source) {
        Board.Top top = plugin.rankingTops.get(source);
        if (top != null && !top.label().isBlank()) return top.label();
        if (viaCore(source) && plugin.placeholderRankings != null) {
            var info = plugin.placeholderRankings.info(source).or(() -> plugin.placeholderRankings.declared(source));
            if (info.isPresent() && !info.get().label().isBlank()) return text(viewer, info.get().label());
        }
        return Leaderboards.label(source);
    }

    /** A plain text or a language reference of another plugin, for {@code viewer}. */
    String text(CommandSender viewer, String textOrRef) {
        try { return plugin.core == null ? textOrRef : plugin.core.lang().resolve(viewer, textOrRef); }
        catch (RuntimeException failure) { return textOrRef; }
    }

    /** The places of a player in every ranking in use (label → place), for the player menu and chat. */
    Map<String, Leaderboards.Ranked> places(String player) {
        Map<String, Leaderboards.Ranked> places = new LinkedHashMap<>();
        for (Board.Top top : plugin.rankingTops.values()) {
            Leaderboards.Ranked place = Leaderboards.find(plugin.ranking(top.source(), lowest(top.source())), player);
            if (place != null) places.put(top.source(), place);
        }
        return places;
    }

    String format(String source, double value) {
        Board.Top top = topOf(source);
        if (top != null) return Leaderboards.format(value, top.format());
        String format = Leaderboards.kind(source).equals("ranking") && plugin.placeholderRankings != null
                ? plugin.placeholderRankings.declared(source).map(RankingReader.Info::format).orElse("number") : "number";
        return Leaderboards.format(value, format);
    }

    /** {@code NAME} or {@code NAME:MATERIAL} / {@code NAME:ENTITY}, e.g. PLAY_ONE_MINUTE, MINE_BLOCK:DIAMOND_ORE, KILL_ENTITY:ZOMBIE. */
    static int statistic(OfflinePlayer player, String argument) {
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
}
