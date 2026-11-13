package cn.yaoguang.csgoarena.economy;

import cn.yaoguang.csgoarena.shop.WeaponCategory;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Immutable CS2-style in-match economy constants.
 * Loaded from {@code economy.yml}; entirely independent of Vault.
 *
 * @param lossStreakStart  loss-bonus level both teams start each half on (CS2: 1, so a lost pistol round pays $1900)
 * @param ctKillTeamBonus  paid to every CT each time a T is killed
 * @param killOverrides    weapon-id fragment → kill reward, for weapons that do not follow their category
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
        int teamKillPenalty,
        int lossStreakStart,
        int ctKillTeamBonus,
        Map<String, Integer> killOverrides
) {
    /** Bumped when the bundled economy.yml changes in a way old files must pick up. */
    public static final int FILE_VERSION = 2;

    private static final int[] DEFAULT_ESCALATION = {1400, 1900, 2400, 2900, 3400};

    public EconomyConfig {
        loserEscalation = loserEscalation == null || loserEscalation.length == 0
                ? DEFAULT_ESCALATION.clone() : loserEscalation.clone();
        lossStreakStart = Math.max(0, Math.min(lossStreakStart, loserEscalation.length - 1));
        ctKillTeamBonus = Math.max(0, ctKillTeamBonus);
        killOverrides = killOverrides == null ? Map.of() : Map.copyOf(killOverrides);
    }

    /** CS2 weapons whose kill reward differs from their category. */
    public static Map<String, Integer> defaultKillOverrides() {
        Map<String, Integer> overrides = new LinkedHashMap<>();
        overrides.put("ssg", 300);
        overrides.put("scar", 300);
        overrides.put("g3sg", 300);
        overrides.put("p90", 300);
        overrides.put("cz75", 100);
        overrides.put("zeus", 100);
        return overrides;
    }

    public static EconomyConfig defaults() {
        return new EconomyConfig(800, 16000, 3250,
                DEFAULT_ESCALATION.clone(),
                300, 300, 3500, 800, 300, 300, 100, 600, 900, 1500, 300, 300,
                1, 50, defaultKillOverrides());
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
                cfg.getInt("plant-loss-bonus", 800),
                cfg.getInt("kill-bonus.rifle",   300),
                cfg.getInt("kill-bonus.pistol",  300),
                cfg.getInt("kill-bonus.sniper",  100),
                cfg.getInt("kill-bonus.smg",     600),
                cfg.getInt("kill-bonus.shotgun", 900),
                cfg.getInt("kill-bonus.knife",  1500),
                cfg.getInt("kill-bonus.grenade", 300),
                cfg.getInt("team-kill-penalty",  300),
                cfg.getInt("loss-streak-start", 1),
                cfg.getInt("ct-kill-team-bonus", 50),
                parseOverrides(cfg));
    }

    private static int[] parseEscalation(FileConfiguration cfg) {
        List<?> list = cfg.getList("loser-escalation");
        if (list == null || list.isEmpty())
            return DEFAULT_ESCALATION.clone();
        int[] arr = new int[list.size()];
        for (int i = 0; i < list.size(); i++)
            arr[i] = list.get(i) instanceof Number n ? n.intValue() : 1400;
        return arr;
    }

    private static Map<String, Integer> parseOverrides(FileConfiguration cfg) {
        ConfigurationSection section = cfg.getConfigurationSection("kill-bonus-overrides");
        if (section == null) return defaultKillOverrides();
        Map<String, Integer> overrides = new LinkedHashMap<>();
        for (String key : section.getKeys(false)) {
            if (key == null || key.isBlank() || !section.isInt(key)) continue;
            overrides.put(key.toLowerCase(Locale.ROOT), Math.max(0, section.getInt(key)));
        }
        return overrides;
    }

    /** Highest loss-bonus level. */
    public int maxLossLevel() {
        return loserEscalation.length - 1;
    }

    /** Loss bonus at a loss-bonus level: 0 pays the first ladder entry, {@link #maxLossLevel()} the last. */
    public int lossBonusAtLevel(int level) {
        return loserEscalation[Math.max(0, Math.min(level, maxLossLevel()))];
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

    /**
     * Kill reward for one weapon. An override whose key occurs in the weapon id
     * wins over the category ({@code cs2_wt:ssg08} matches {@code ssg}).
     */
    public int killBonusFor(WeaponCategory cat, String weaponId) {
        if (weaponId != null && !killOverrides.isEmpty()
                && cat != WeaponCategory.KNIFE && cat != WeaponCategory.GRENADE) {
            String id = weaponId.toLowerCase(Locale.ROOT);
            int colon = id.indexOf(':');
            String path = colon < 0 ? id : id.substring(colon + 1);
            String namespace = colon < 0 ? "" : id.substring(0, colon);
            for (Map.Entry<String, Integer> entry : killOverrides.entrySet()) {
                String key = entry.getKey();
                if (path.contains(key) || ("zeus".equals(key) && namespace.equals("x27"))) {
                    return entry.getValue();
                }
            }
        }
        return killBonusFor(cat);
    }
}
