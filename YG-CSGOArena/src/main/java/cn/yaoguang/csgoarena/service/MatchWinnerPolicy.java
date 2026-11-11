package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.Team;

import java.util.Optional;

/** Regulation winner; a tie is empty so callers refund instead of inventing a side. */
public final class MatchWinnerPolicy {
    private MatchWinnerPolicy() {}

    public static Optional<Team> regulationWinner(int tScore, int ctScore) {
        if (tScore > ctScore) return Optional.of(Team.T);
        if (ctScore > tScore) return Optional.of(Team.CT);
        return Optional.empty();
    }
}
