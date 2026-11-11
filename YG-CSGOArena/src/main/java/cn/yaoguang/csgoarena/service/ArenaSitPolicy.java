package cn.yaoguang.csgoarena.service;

/** GSit / stair sitting is a map-climb exploit inside CSGO sites. */
public final class ArenaSitPolicy {
    private ArenaSitPolicy() {}

    public static boolean blocked(boolean admin, boolean arenaControlled, boolean insideCsgoSite) {
        return arenaControlled || insideCsgoSite;
    }
}
