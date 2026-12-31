package cn.yaoguang.csgoarena.domain;

import java.util.List;
import java.util.UUID;

/**
 * How a match ended, for one receiver.
 *
 * @param viewer  the side of the receiver at the end, SPECTATOR for somebody who only watched
 * @param winner  the side that won, null for a draw
 * @param seconds how long the receiver stays on the field
 * @param honors  up to five players of the winner, after a draw of the receiver's side; the best one first
 * @param perRound whether damage is that of a round, not of the whole match
 * @param own     what the receiver did, or null for somebody who only watched
 */
public record MatchResult(Team viewer, Team winner, int tScore, int ctScore, int seconds, List<Honor> honors,
                          boolean perRound, Own own) {
    /** What somebody was the best in; the order is the number in the packet. {@link #KILLS} is for everybody else. */
    public enum Title { BEST, DAMAGE, HEADSHOTS, ASSISTS, FEWEST_DEATHS, ROUNDS, KILLS }

    /**
     * @param value  what the title counts: kills for the best player of the match, damage per round
     * @param entity the number of the player's entity, {@link #OFFLINE} for somebody who is not on the server
     */
    public record Honor(UUID id, String name, Team team, Title title, int value, int entity) {}

    public static final int OFFLINE = -1;

    /**
     * @param reward what the server pays for the match
     * @param stake  what the receiver won or lost with their stake
     */
    public record Own(int kills, int deaths, int assists, int headshots, int damage, long reward, long stake) {}
}
