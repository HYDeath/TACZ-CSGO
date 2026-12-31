package cn.yaoguang.csgoarena.domain;

public enum Team {
    T, CT, SPECTATOR;

    /** What players read. */
    public String label() { return this == T ? "潜伏者" : this == CT ? "保卫者" : "观战"; }

    /** Whether these two fight against each other; null is nobody. */
    public static boolean enemies(Team a, Team b) {
        return a != null && b != null && a != b && a != SPECTATOR && b != SPECTATOR;
    }
}
