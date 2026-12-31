package cn.yaoguang.csgoarena.domain;

/**
 * What one player is told about a break and about what a team can call.
 *
 * @param side        whose timeout it is, SPECTATOR for nobody
 * @param timeouts    how many timeouts the side of the terrorists and the one of the counter-terrorists has left
 * @param next        who has called the next timeout, SPECTATOR for nobody
 * @param mayCall     this player can call for a timeout now
 * @param maySurrender this player can call for a surrender now
 * @param mayBegin    this player can end the warm-up
 * @param mayKick     this player can call for a vote about a team mate now
 * @param vote        what the own team votes about, or null
 */
public record MatchCallsSnapshot(MatchCalls.Break now, Team side, int secondsLeft, int timeoutsT, int timeoutsCt, Team next,
                                 boolean mayCall, boolean maySurrender, boolean mayBegin, boolean mayKick, Vote vote) {
    /** @param target whom it is about, empty unless it is about a team mate
     *  @param yes how many are for it, {@code needed} of whom it takes; {@code own} 0 not voted yet, 1 yes, 2 no */
    public record Vote(TeamVote.Issue issue, String caller, String target, int yes, int needed, int secondsLeft, int own) {}
}
