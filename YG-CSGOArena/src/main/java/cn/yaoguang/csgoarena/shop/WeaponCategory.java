package cn.yaoguang.csgoarena.shop;

/**
 * CS:GO weapon category — drives shop tab display and kill-bonus lookup.
 */
public enum WeaponCategory {
    PISTOL  ("§e手枪",   "§7近距离备用武器"),
    RIFLE   ("§c步枪",   "§7标准突击步枪"),
    SMG     ("§a冲锋枪", "§7高击杀奖励近战"),
    SHOTGUN ("§6霰弹枪", "§7高近战伤害"),
    SNIPER  ("§b狙击枪", "§7远距离精准射击"),
    GRENADE ("§d手雷",   "§7投掷物"),
    GEAR    ("§f护甲",   "§7护甲与防具"),
    KNIFE   ("§7刀具",   "§7近战武器");

    private final String displayName;
    private final String description;

    WeaponCategory(String displayName, String description) {
        this.displayName = displayName;
        this.description = description;
    }

    public String displayName()  { return displayName; }
    public String description()  { return description; }
}
