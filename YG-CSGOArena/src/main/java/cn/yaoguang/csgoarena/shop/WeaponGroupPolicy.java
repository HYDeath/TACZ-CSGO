package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.domain.RoomRule;

/** What a room lets its players fight with, see {@link RoomRule#WEAPONS}. */
public final class WeaponGroupPolicy {
    public static final int ALL = 0;
    public static final int PISTOLS = 1;
    public static final int SNIPERS = 2;
    public static final int KNIVES = 3;

    private WeaponGroupPolicy() {}

    public static boolean allows(MatchRules rules, ShopEntry entry) {
        return allows(rules.value(RoomRule.WEAPONS), entry.category(), entry.gunId());
    }

    /** Knives, armour and the defuse kit are always there; grenades everywhere but in a knife room. */
    static boolean allows(int group, WeaponCategory category, String id) {
        if (group == ALL) return true;
        if (ShopCatalogPolicy.isZeus(id)) return false;
        return switch (category) {
            case KNIFE, GEAR -> true;
            case GRENADE -> group != KNIVES;
            case PISTOL -> group == PISTOLS;
            case SNIPER -> group == SNIPERS;
            case RIFLE, SMG, SHOTGUN -> false;
        };
    }

    /** Everybody starts with a pistol where pistols are allowed. */
    static boolean startsWithPistol(MatchRules rules) {
        int group = rules.value(RoomRule.WEAPONS);
        return group == ALL || group == PISTOLS;
    }
}
