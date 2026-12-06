package at.esoren.vystormboards;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * Rankings of other Vystorm plugins for {@code top} elements with {@code source: "<namespace>:<key>"}, read through
 * Vystorm Core's placeholder manager (Core 0.67.0, capability {@code placeholder-rankings}).
 *
 * <p>Rows are read only by {@link #sample} on the sampling timer and kept here, so drawing never calls another plugin.
 * Without the capability ({@code reader} gives null), for a ranking no plugin has declared (yet) and for anything that
 * fails, the ranking is empty (the element's normal "no data" look) and the console gets one line per source for as long
 * as the server runs. A ranking declared later (the plugin starts after Boards) appears at the next sample.
 */
final class PlaceholderRankings {
    /** Core caps a ranking at 100 rows; all of them, so the viewer's own place can appear below the list. */
    static final int ROWS = 100;

    private final Supplier<RankingReader> reader;
    private final Supplier<Logger> logger;
    /** Sources that already logged a line; never cleared on reload ("one line per source per server run"). */
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    private final Map<String, List<Leaderboards.Entry>> rows = new ConcurrentHashMap<>();
    private final Set<String> failed = ConcurrentHashMap.newKeySet();
    private final Map<String, RankingReader.Info> infos = new ConcurrentHashMap<>();
    private final Map<String, List<Leaderboards.Ranked>> sorted = new ConcurrentHashMap<>();

    PlaceholderRankings(Supplier<RankingReader> reader, Supplier<Logger> logger) {
        this.reader = reader;
        this.logger = logger;
    }

    /** Whether Vystorm Core on this server offers rankings of other plugins. */
    boolean available() { return reader.get() != null; }

    /** Every declared ranking (any thread); empty on an older Core. */
    List<RankingReader.Info> declared() {
        RankingReader current = reader.get();
        if (current == null) return List.of();
        try { return current.rankings(); }
        catch (RuntimeException | LinkageError failure) { return List.of(); }
    }

    /** The declared ranking with this id, if any (any thread). */
    Optional<RankingReader.Info> declared(String id) {
        RankingReader current = reader.get();
        if (current == null || id == null) return Optional.empty();
        try { return current.info(id); }
        catch (RuntimeException | LinkageError failure) { return Optional.empty(); }
    }

    /**
     * The {@code minigames:} sources that Vystorm Minigames itself declares as rankings in Core: those are read here,
     * the others stay with the reflective Minigames source. The console says once per source which way it is read.
     */
    Set<String> declaredAmong(Collection<String> sources) {
        Set<String> out = new HashSet<>();
        for (String source : sources) {
            if (declared(source).isEmpty()) continue;
            out.add(source);
            if (warned.add(source + "\u0000declared")) {
                Logger log = logger.get();
                if (log != null) log.info("Ranking source '" + source + "' is read from the ranking Vystorm Minigames declares in Vystorm Core.");
            }
        }
        return out;
    }

    /** Reads the current rows of every source (server thread, on the sampling timer). */
    void sample(Collection<String> sources, Function<UUID, String> onlineName) {
        if (sources.isEmpty()) return;
        RankingReader current = reader.get();
        for (String source : new HashSet<>(sources)) {
            List<Leaderboards.Entry> read = List.of();
            RankingReader.Info info = null;
            failed.remove(key(source));
            if (current == null) {
                warnOnce(source, "Vystorm Core 0.67.0 or newer is needed for rankings of other plugins");
            } else {
                try {
                    info = current.info(source).orElse(null);
                    if (info == null) warnOnce(source, "no plugin has declared this ranking (yet); it appears once the plugin offers it");
                    else read = named(current.top(source, ROWS), onlineName);
                } catch (RuntimeException | LinkageError failure) {
                    read = List.of();
                    failed.add(key(source));
                    warnOnce(source, "Vystorm Core could not give it: " + failure);
                }
            }
            if (info == null) infos.remove(key(source));
            else infos.put(key(source), info);
            List<Leaderboards.Entry> old = rows.put(key(source), read);
            if (!read.equals(old)) sorted.keySet().removeIf(k -> k.startsWith(key(source) + '\u0000'));
        }
    }

    /** One ranking read at once, not kept (server thread; {@code /boards top} for a ranking no board shows). */
    List<Leaderboards.Ranked> read(String source, boolean lowest, Function<UUID, String> onlineName) {
        RankingReader current = reader.get();
        if (current == null) return List.of();
        try { return Leaderboards.rankInOrder(named(current.top(source, ROWS), onlineName), lowest); }
        catch (RuntimeException | LinkageError failure) { return List.of(); }
    }

    /** The current name of an online player wins, so a player who changed their name is still highlighted and gets their face. */
    private static List<Leaderboards.Entry> named(List<Leaderboards.Entry> entries, Function<UUID, String> onlineName) {
        List<Leaderboards.Entry> out = new ArrayList<>(entries.size());
        for (Leaderboards.Entry entry : entries) {
            if (entry == null || !Double.isFinite(entry.value())) continue;
            String current = entry.id() == null ? null : onlineName.apply(entry.id());
            String shown = current != null ? current : entry.name() == null ? "" : entry.name();
            if (shown.isBlank() && entry.id() != null) shown = entry.id().toString().substring(0, 8);
            out.add(new Leaderboards.Entry(entry.id(), shown, entry.value(), out.size()));
        }
        return List.copyOf(out);
    }

    private void warnOnce(String source, String why) {
        if (!warned.add(key(source))) return;
        Logger log = logger.get();
        if (log != null) log.warning("Ranking source '" + source + "' shows no data: " + why);
    }

    /** The ranking as kept by the last sample (any thread); empty before it and without data. */
    List<Leaderboards.Ranked> ranking(String source, boolean lowest) {
        List<Leaderboards.Entry> entries = rows.get(key(source));
        if (entries == null || entries.isEmpty()) return List.of();
        return sorted.computeIfAbsent(key(source) + '\u0000' + lowest, k -> Leaderboards.rankInOrder(entries, lowest));
    }

    /** What the declaring plugin says about the ranking, as seen at the last sample; empty when it was not declared. */
    boolean unavailable(String source) { return failed.contains(key(source)) || !infos.containsKey(key(source)); }

    Optional<RankingReader.Info> info(String source) { return Optional.ofNullable(infos.get(key(source))); }

    /** Forgets sources no board uses any more (after a reload). */
    void retain(Collection<String> sources) {
        Set<String> keep = new HashSet<>();
        for (String source : sources) keep.add(key(source));
        rows.keySet().retainAll(keep);
        infos.keySet().retainAll(keep);
        failed.retainAll(keep);
        sorted.keySet().removeIf(k -> !keep.contains(k.substring(0, k.indexOf('\u0000'))));
    }

    private static String key(String source) { return source.toLowerCase(Locale.ROOT); }
}
