package cn.yaoguang.csgoarena.shop;

/** Bukkit-free buy GUI title so unit tests do not load the inventory listener. */
public final class BuyMenuTitle {
    private BuyMenuTitle() {}

    public static String of(int balance, WeaponCategory tab, int freezeSeconds) {
        String tabName = tab == null ? "" : tab.displayName();
        String base = "§8[购买] §e$" + balance + " §8| " + tabName;
        return freezeSeconds > 0 ? base + " §8| §e" + freezeSeconds + "s" : base;
    }
}
