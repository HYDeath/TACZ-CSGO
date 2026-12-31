package com.tacz.guns.csgo.client;

/** The breaks between the rounds, and what the own team can call or votes about. Only the server knows it. */
public final class CsgoCalls {
    /** In the order of the wire. In the half-time the sides change, before an overtime they stay. */
    public enum Break { NONE, WARMUP, HALF_TIME, TIMEOUT, OVERTIME }

    /** In the order of the wire. */
    public enum Issue { TIMEOUT, SURRENDER, KICK }

    /** @param target whom it is about, empty unless it is about a team mate
     *  @param own    0 not voted yet, 1 yes, 2 no */
    public record Vote(Issue issue, String caller, String target, int yes, int needed, int secondsLeft, int own) {}

    /**
     * @param side     whose timeout it is: 0 for the terrorists, 1 for the counter-terrorists, 2 for nobody
     * @param timeouts how many each side has left, the terrorists first
     * @param next     who has called the next timeout, 2 for nobody
     * @param vote     null when there is none
     */
    public record State(Break now, int side, int secondsLeft, int[] timeouts, int next, boolean mayCall, boolean maySurrender,
                        boolean mayBegin, boolean mayKick, Vote vote) {}

    private static final State NOTHING = new State(Break.NONE, 2, 0, new int[2], 2, false, false, false, false, null);
    private static State state = NOTHING;

    private CsgoCalls() {}

    public static void apply(State now) { state = now == null ? NOTHING : now; }

    public static void clear() { state = NOTHING; }

    public static State state() { return state; }
}
