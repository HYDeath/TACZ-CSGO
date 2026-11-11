package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.RoundEndReason;
import cn.yaoguang.csgoarena.domain.Team;

/**
 * Pure live-round elimination rules.
 *
 * <p>A planted C4 keeps a T wipe alive until defuse or explosion. A CT wipe
 * after plant awards T immediately so the next freeze can start while the
 * fuse is still beeping until {@code finishRound} tears the bomb down.
 */
public final class RoundEvalPolicy {
    public record Decision(Team winner, RoundEndReason reason) {}

    private RoundEvalPolicy() {
    }

    public static Decision elimination(boolean bombPlanted, long tAlive, long ctAlive) {
        return elimination(bombPlanted, false, tAlive, ctAlive);
    }

    public static Decision elimination(boolean bombPlanted, boolean combatLinger, long tAlive, long ctAlive) {
        if (combatLinger) return null;
        if (bombPlanted) {
            if (ctAlive <= 0) return new Decision(Team.T, RoundEndReason.CT_ELIMINATED);
            return null;
        }
        if (ctAlive <= 0) return new Decision(Team.T, RoundEndReason.CT_ELIMINATED);
        if (tAlive <= 0) return new Decision(Team.CT, RoundEndReason.T_ELIMINATED);
        return null;
    }
}
