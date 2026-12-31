package cn.yaoguang.csgoarena.visual;

import cn.yaoguang.csgoarena.domain.Team;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * What the player list of the proxy may show about a match. A copy that the match renews twice a second, so any
 * thread may ask. It holds nothing an enemy does not see at the top of the screen or in the kill feed anyway:
 * no money and nobody who carries the C4.
 */
public final class TabValues {
    /** @param round 0 where a match has no rounds */
    public record Row(int kills, int deaths, int assists, int mvps, Team team, boolean alive, int scoreCt, int scoreT, int round) {}

    private record Entry(UUID room, Row row) {}

    private final ConcurrentHashMap<UUID, Entry> rows = new ConcurrentHashMap<>();
    /** The room a player is in now, null without one: somebody who has left is not in the next copy, but there may be none. */
    private final Function<UUID, UUID> roomOf;

    public TabValues(Function<UUID, UUID> roomOf) { this.roomOf = roomOf; }

    public void publish(UUID room, Map<UUID, Row> players) {
        rows.entrySet().removeIf(entry -> entry.getValue().room().equals(room) && !players.containsKey(entry.getKey()));
        players.forEach((player, row) -> rows.put(player, new Entry(room, row)));
    }

    public void clear(UUID room) { rows.values().removeIf(entry -> entry.room().equals(room)); }

    /** @return empty outside of a match, null for a name that does not exist */
    public String value(UUID player, String name) {
        Entry entry = rows.get(player);
        Row row = entry == null || !entry.room().equals(roomOf.apply(player)) ? null : entry.row();
        boolean plays = row != null && row.team() != Team.SPECTATOR;
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "kills" -> plays ? Integer.toString(row.kills()) : "";
            case "deaths" -> plays ? Integer.toString(row.deaths()) : "";
            case "assists" -> plays ? Integer.toString(row.assists()) : "";
            case "mvps" -> plays ? Integer.toString(row.mvps()) : "";
            case "alive" -> !plays ? "" : row.alive() ? "存活" : "阵亡";
            case "team" -> row == null ? "" : switch (row.team()) {
                case CT -> "保卫者";
                case T -> "潜伏者";
                case SPECTATOR -> "观战";
            };
            case "score_ct" -> row == null ? "" : Integer.toString(row.scoreCt());
            case "score_t" -> row == null ? "" : Integer.toString(row.scoreT());
            case "round" -> row == null || row.round() <= 0 ? "" : Integer.toString(row.round());
            default -> null;
        };
    }
}
