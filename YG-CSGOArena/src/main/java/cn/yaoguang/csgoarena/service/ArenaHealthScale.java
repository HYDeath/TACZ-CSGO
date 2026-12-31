package cn.yaoguang.csgoarena.service;

import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Converts only the active CSGO arena player pool to a 100-health scale.
 * The previous max-health value is retained so leaving an arena cannot
 * overwrite a survival plugin's custom health setting.
 */
public final class ArenaHealthScale {
    public static final double MATCH_MAX_HEALTH = 100.0;
    public static final double VANILLA_MAX_HEALTH = 20.0;

    private static final Map<UUID, Double> ORIGINAL_MAX_HEALTH = new ConcurrentHashMap<>();

    private ArenaHealthScale() {}

    public static void enter(Player player) {
        if (player == null) return;
        AttributeInstance attribute = player.getAttribute(Attribute.MAX_HEALTH);
        if (attribute == null) return;
        rememberOriginal(player, attribute);
        attribute.setBaseValue(MATCH_MAX_HEALTH);
        if (!player.isDead()) player.setHealth(MATCH_MAX_HEALTH);
    }

    public static void resetRound(Player player, cn.yaoguang.csgoarena.domain.MatchRules rules) {
        if (player == null) return;
        double health = rules.value(cn.yaoguang.csgoarena.domain.RoomRule.START_HEALTH);
        AttributeInstance attribute = player.getAttribute(Attribute.MAX_HEALTH);
        if (attribute == null) return;
        rememberOriginal(player, attribute);
        if (Math.abs(attribute.getBaseValue() - health) > 0.001) attribute.setBaseValue(health);
        if (!player.isDead()) player.setHealth(Math.min(health, attribute.getValue()));
    }

    public static void exit(Player player) {
        if (player == null) return;
        AttributeInstance attribute = player.getAttribute(Attribute.MAX_HEALTH);
        if (attribute == null) return;
        Double saved = ORIGINAL_MAX_HEALTH.remove(player.getUniqueId());
        double original = saved == null ? VANILLA_MAX_HEALTH : saved;
        if (!Double.isFinite(original) || original <= 0.0) original = VANILLA_MAX_HEALTH;
        attribute.setBaseValue(original);
        if (!player.isDead()) {
            player.setHealth(Math.min(player.getHealth(), attribute.getValue()));
        }
    }

    /** True while the player's own maximum is being kept for the way out. */
    static boolean entered(Player player) {
        return player != null && ORIGINAL_MAX_HEALTH.containsKey(player.getUniqueId());
    }

    public static void clear(Player player) {
        if (player != null) ORIGINAL_MAX_HEALTH.remove(player.getUniqueId());
    }

    private static void rememberOriginal(Player player, AttributeInstance attribute) {
        ORIGINAL_MAX_HEALTH.putIfAbsent(player.getUniqueId(),
                Math.abs(attribute.getBaseValue() - MATCH_MAX_HEALTH) < 0.001
                        ? VANILLA_MAX_HEALTH : attribute.getBaseValue());
    }
}
