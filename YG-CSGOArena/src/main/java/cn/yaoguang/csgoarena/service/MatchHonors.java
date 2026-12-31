package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.MatchResult.Title;
import cn.yaoguang.csgoarena.domain.Team;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.ToIntFunction;

/** Who stands in the row at the end of a match, and for what. */
final class MatchHonors {
    static final int MOST = 5;

    record Honor(UUID player, Title title, int value) {}

    private MatchHonors() {}

    /** The side that won; after a draw the own side, and for somebody who only watched everybody. */
    static List<UUID> shownTo(Team viewer, Team winner, Map<UUID, Team> sides) {
        Team side = winner != null ? winner : viewer;
        return sides.keySet().stream().filter(id -> side == Team.SPECTATOR ? sides.get(id) != Team.SPECTATOR : sides.get(id) == side).toList();
    }

    /**
     * @param rounds 0 where the match has no rounds
     * @return the best player first; another title only goes to somebody nobody else but the best one was better in
     */
    static List<Honor> of(MatchStats stats, Collection<UUID> players, int rounds) {
        Comparator<UUID> better = Comparator.comparingInt((UUID id) -> stats.line(id).kills())
                .thenComparingDouble(id -> stats.line(id).damage()).reversed().thenComparing(Comparator.naturalOrder());
        List<UUID> left = new ArrayList<>(players.stream().distinct().sorted(better).toList());
        List<Honor> row = new ArrayList<>();
        if (left.isEmpty()) return row;
        row.add(new Honor(left.getFirst(), Title.BEST, stats.line(left.removeFirst()).kills()));
        List<UUID> rest = List.copyOf(left);
        for (Title title : List.of(Title.DAMAGE, Title.HEADSHOTS, Title.ASSISTS, Title.FEWEST_DEATHS, Title.ROUNDS)) {
            if (row.size() == MOST) break;
            ToIntFunction<UUID> value = id -> valueOf(stats.line(id), title, rounds);
            var values = rest.stream().mapToInt(value);
            int top = (title == Title.FEWEST_DEATHS ? values.min() : values.max()).orElse(0);
            if (top == 0) continue;
            left.stream().filter(id -> value.applyAsInt(id) == top).findFirst().ifPresent(id -> {
                left.remove(id);
                row.add(new Honor(id, title, top));
            });
        }
        while (row.size() < MOST && !left.isEmpty()) {
            UUID id = left.removeFirst();
            row.add(new Honor(id, Title.KILLS, stats.line(id).kills()));
        }
        return row;
    }

    private static int valueOf(MatchStats.Line line, Title title, int rounds) {
        return switch (title) {
            case DAMAGE -> damage(line, rounds);
            case HEADSHOTS -> line.headshots();
            case ASSISTS -> line.assists();
            case FEWEST_DEATHS -> line.deaths();
            case ROUNDS -> line.mvps();
            case BEST, KILLS -> line.kills();
        };
    }

    static int damage(MatchStats.Line line, int rounds) { return (int) line.damagePerRound(rounds); }
}
