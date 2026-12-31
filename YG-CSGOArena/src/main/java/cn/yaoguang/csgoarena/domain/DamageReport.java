package cn.yaoguang.csgoarena.domain;

import java.util.List;
import java.util.UUID;

/** What a player and the enemies have done to each other in the round that is over. Everybody gets only their own. */
public record DamageReport(List<Line> lines) {
    /** While a round runs nobody is told anything. */
    public static final DamageReport NONE = new DamageReport(List.of());

    /** Damage and hits, first what the player gave to this enemy and then what the enemy gave back. */
    public record Line(UUID enemy, int dealt, int hits, int taken, int hitsTaken) {}
}
