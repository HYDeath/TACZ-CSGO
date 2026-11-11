package cn.yaoguang.csgoarena.service;

import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resets CMI / vanilla entity scale during CSGO arena play and restores the
 * pre-match snapshot on exit. Only the active arena pool is touched.
 */
public final class ArenaBodyScale {
    public static final double MATCH_SCALE = 1.0;
    private static final double VANILLA_SCALE = 1.0;

    private record SavedScale(double baseValue, List<AttributeModifier> modifiers) {}

    private static final Map<UUID, SavedScale> ORIGINAL = new ConcurrentHashMap<>();

    private ArenaBodyScale() {}

    public static void enter(Player player) {
        if (player == null) return;
        AttributeInstance attribute = scale(player);
        if (attribute == null) return;
        rememberOriginal(player, attribute);
        clearModifiers(attribute);
        attribute.setBaseValue(MATCH_SCALE);
    }

    public static void resetRound(Player player) {
        if (player == null) return;
        AttributeInstance attribute = scale(player);
        if (attribute == null) return;
        rememberOriginal(player, attribute);
        clearModifiers(attribute);
        attribute.setBaseValue(MATCH_SCALE);
    }

    public static void exit(Player player) {
        if (player == null) return;
        AttributeInstance attribute = scale(player);
        if (attribute == null) return;
        SavedScale saved = ORIGINAL.remove(player.getUniqueId());
        clearModifiers(attribute);
        if (saved == null) {
            attribute.setBaseValue(VANILLA_SCALE);
            return;
        }
        attribute.setBaseValue(saved.baseValue());
        for (AttributeModifier modifier : saved.modifiers()) {
            attribute.addModifier(modifier);
        }
    }

    public static void clear(Player player) {
        if (player != null) ORIGINAL.remove(player.getUniqueId());
    }

    private static void rememberOriginal(Player player, AttributeInstance attribute) {
        ORIGINAL.putIfAbsent(player.getUniqueId(), snapshot(attribute));
    }

    private static SavedScale snapshot(AttributeInstance attribute) {
        double base = attribute.getBaseValue();
        if (Math.abs(base - MATCH_SCALE) < 1.0e-6) base = VANILLA_SCALE;
        return new SavedScale(base, copyModifiers(attribute.getModifiers()));
    }

    private static void clearModifiers(AttributeInstance attribute) {
        for (AttributeModifier modifier : copyModifiers(attribute.getModifiers())) {
            attribute.removeModifier(modifier);
        }
    }

    private static List<AttributeModifier> copyModifiers(Collection<AttributeModifier> modifiers) {
        return new ArrayList<>(modifiers);
    }

    private static AttributeInstance scale(Player player) {
        return player.getAttribute(Attribute.SCALE);
    }
}
