package cn.yaoguang.csgoarena.economy;

import cn.yaoguang.csgoarena.shop.WeaponCategory;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.List;

/**
 * Immutable CS:GO-style in-match economy constants.
 * Loaded from {@code economy.yml}; entirely independent of Vault.
 */
public record EconomyConfig(
        int startMoneyFirstRound,
        int maxMoney,
        int roundWinBonus,
        int[] loserEscalation,
        int bombPlantBonus,
        int bombDefuseBonus,
        int objectiveWinBonus,
        int plantLossBonus,
        int killBonusRifle,
        int killBonusPistol,
        int killBonusSniper,
        int killBonusSmg,
        int killBonusShotgun,
        int killBonusKnife,
        int killBonusGrenade,
        int teamKillPenalty
) {

    public static EconomyConfig defaults() {
        return new EconomyConfig(800, 16000, 3250,
                new int[]{1400, 1900, 2400, 2900, 3400},
                300, 300, 3500, 600, 300, 300, 100, 600, 900, 1500, 300, 300);
    }

    public static EconomyConfig fromYaml(FileConfiguration cfg) {
        return new EconomyConfig(
                cfg.getInt("start-money-first-round", 800),
                cfg.getInt("max-money", 16000),
                cfg.getInt("round-win-bonus", 3250),
                parseEscalation(cfg),
                cfg.getInt("bomb-plant-bonus", 300),
                cfg.getInt("bomb-defuse-bonus", 300),
                cfg.getInt("objective-win-bonus", 3500),
                cfg.getInt("plant-loss-bonus", 600),
                cfg.getInt("kill-bonus.rifle",   300),
                cfg.getInt("kill-bonus.pistol",  300),
                cfg.getInt("kill-bonus.sniper",  100),
                cfg.getInt("kill-bonus.smg",     600),
                cfg.getInt("kill-bonus.shotgun", 900),
                cfg.getInt("kill-bonus.knife",  1500),
                cfg.getInt("kill-bonus.grenade", 300),
                cfg.getInt("team-kill-penalty",  300));
    }

    private static int[] parseEscalation(FileConfiguration cfg) {
        List<?> list = cfg.getList("loser-escalation");
        if (list == null || list.isEmpty())
            return new int[]{1400, 1900, 2400, 2900, 3400};
        int[] arr = new int[list.size()];
        for (int i = 0; i < list.size(); i++)
            arr[i] = list.get(i) instanceof Number n ? n.intValue() : 1400;
        return arr;
    }

    /** Loser bonus for {@code consecutiveLosses} rounds lost in a row (1-indexed: pass the count after incrementing). */
    public int loserBonus(int consecutiveLosses) {
        int idx = Math.max(0, Math.min(consecutiveLosses - 1, loserEscalation.length - 1));
        return loserEscalation[idx];
    }

    /** Kill reward for the weapon category that scored the kill. */
    public int killBonusFor(WeaponCategory cat) {
        if (cat == null) return killBonusRifle;
        return switch (cat) {
            case PISTOL  -> killBonusPistol;
            case SNIPER  -> killBonusSniper;
            case SMG     -> killBonusSmg;
            case SHOTGUN -> killBonusShotgun;
            case KNIFE   -> killBonusKnife;
            case GRENADE -> killBonusGrenade;
            default      -> killBonusRifle;
        };
    }
}
