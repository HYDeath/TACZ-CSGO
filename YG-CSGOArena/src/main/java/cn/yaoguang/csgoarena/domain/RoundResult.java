package cn.yaoguang.csgoarena.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * Who won a round and why.
 *
 * @param best the best player of the round, or null
 */
public record RoundResult(Team winner, RoundEndReason reason, Best best) {
    /** Why somebody was the best; the order is the number in the packet. */
    public enum Why { KILLS, DAMAGE, PLANTED, DEFUSED }

    /**
     * @param count  how many kills, or how much damage
     * @param weapon what most of the kills were made with, as in the kill feed; empty without a kill
     */
    public record Best(UUID id, String name, Team team, Why why, int count, String weapon) {
        public Best {
            Objects.requireNonNull(id, "id");
            name = name == null || name.isBlank() ? "?" : name;
            weapon = weapon == null ? "" : weapon;
        }
    }
}
