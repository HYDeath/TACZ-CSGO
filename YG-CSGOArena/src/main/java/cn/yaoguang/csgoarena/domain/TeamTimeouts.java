package cn.yaoguang.csgoarena.domain;

/** How often each of the two original teams may still stop the match. Changed on the global thread only. */
public final class TeamTimeouts {
    /** mp_team_timeout_ot_add_once, _add_each and _ot_max of the matchmaking are all 1: every overtime has one. */
    private static final int OVERTIME = 1;

    private final boolean allowed;
    private int terrorists;
    private int counterTerrorists;
    private Team called;
    private int overtimes;

    public TeamTimeouts(int each) {
        allowed = each > 0;
        terrorists = each;
        counterTerrorists = each;
    }

    public int left(Team stable) { return stable == Team.T ? terrorists : stable == Team.CT ? counterTerrorists : 0; }

    /** Whose timeout comes next, or null. */
    public Team called() { return called; }

    /** @return false when this team has none left, or another one waits already */
    public boolean call(Team stable) {
        if (called != null || left(stable) <= 0) return false;
        if (stable == Team.T) terrorists--;
        else counterTerrorists--;
        called = stable;
        return true;
    }

    /** The timeout that waits begins now. @return whose it is, or null */
    public Team begin() {
        Team now = called;
        called = null;
        return now;
    }

    /** @param number which overtime runs, 0 before the first one */
    public void overtime(int number) {
        if (number <= overtimes) return;
        overtimes = number;
        if (!allowed) return;
        terrorists = OVERTIME;
        counterTerrorists = OVERTIME;
    }
}
