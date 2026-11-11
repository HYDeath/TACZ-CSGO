package cn.yaoguang.csgoarena.residence;

public record ResidenceDecision(Status status, boolean pvpAllowed,
                                boolean blockBreakAllowed, boolean explosionAllowed) {
    public static ResidenceDecision outside() {
        return new ResidenceDecision(Status.OUTSIDE, true, true, true);
    }

    public static ResidenceDecision unavailable() {
        return new ResidenceDecision(Status.UNAVAILABLE, true, true, true);
    }

    public static ResidenceDecision error() {
        return new ResidenceDecision(Status.ERROR, false, false, false);
    }

    public enum Status { OUTSIDE, PROTECTED, UNAVAILABLE, ERROR }
}
