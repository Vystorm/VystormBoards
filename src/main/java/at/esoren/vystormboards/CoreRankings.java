package at.esoren.vystormboards;

import Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderInterface;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderRanking;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.RankingInfo;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.RankingSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The only class of Boards that names Core's ranking types ({@code PlaceholderRanking}, {@code RankingInfo},
 * {@code RankingSource.Row}). An older Core lacks them, so this class must only be loaded after
 * {@code CoreApi.has("placeholder-rankings")} (see {@link BoardsPlugin#rankingReader}).
 */
final class CoreRankings implements RankingReader {
    private final PlaceholderInterface placeholders;

    private CoreRankings(PlaceholderInterface placeholders) { this.placeholders = placeholders; }

    static RankingReader of(PlaceholderInterface placeholders) { return new CoreRankings(placeholders); }

    @Override
    public List<Info> rankings() {
        List<Info> out = new ArrayList<>();
        for (PlaceholderRanking ranking : placeholders.rankings()) out.add(info(ranking));
        return List.copyOf(out);
    }

    @Override
    public Optional<Info> info(String id) {
        return placeholders.ranking(id).map(CoreRankings::info);
    }

    @Override
    public List<Leaderboards.Entry> top(String id, int n) {
        List<RankingSource.Row> rows = placeholders.top(id, n);
        List<Leaderboards.Entry> out = new ArrayList<>(rows.size());
        for (RankingSource.Row row : rows) {
            if (row == null) continue;
            out.add(new Leaderboards.Entry(row.player(), row.name() == null ? "" : row.name(), row.value(), out.size()));
        }
        return List.copyOf(out);
    }

    private static Info info(PlaceholderRanking ranking) {
        RankingInfo info = ranking.info();
        String plugin = ranking.owner() == null ? "" : ranking.owner().getName();
        return new Info(ranking.id(), info.label(), info.description(), info.order() == RankingInfo.Order.ASCENDING,
                format(info.format().name()), plugin);
    }

    /** Boards' format for Core's: NUMBER, DECIMAL, DURATION_MILLIS, DURATION_TICKS, DISTANCE_BLOCKS (a later one: number). */
    static String format(String core) {
        return switch (core) {
            case "DECIMAL" -> "decimal";
            case "DURATION_MILLIS" -> "duration";
            case "DURATION_TICKS" -> "duration-ticks";
            case "DISTANCE_BLOCKS" -> "blocks";
            default -> "number";
        };
    }
}
