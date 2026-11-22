package at.esoren.vystormboards;

import java.util.List;
import java.util.Optional;

/**
 * Rankings that other plugins declare in Vystorm Core's placeholders (Core 0.67.0, capability
 * {@code placeholder-rankings}), seen through Boards' own types. This interface names no Core ranking type, so every
 * class that uses it also loads on an older Core; the one implementation that does ({@link CoreRankings}) is only
 * created after the capability check.
 */
interface RankingReader {
    /**
     * One declared ranking: its id {@code namespace:key}, label and description (plain text or a language reference of
     * the declaring plugin), whether the smallest value comes first, Boards' name of its format and the plugin's name.
     */
    record Info(String id, String label, String description, boolean lowest, String format, String plugin) {}

    /** Every declared ranking (any thread). */
    List<Info> rankings();

    /** One ranking by id, any case (any thread). */
    Optional<Info> info(String id);

    /** The best {@code n} rows with UUIDs, offline players included (server thread). Unknown id: empty. */
    List<Leaderboards.Entry> top(String id, int n);
}
