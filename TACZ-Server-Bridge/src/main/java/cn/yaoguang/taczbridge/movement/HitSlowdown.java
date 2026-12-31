package cn.yaoguang.taczbridge.movement;

import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * CS2 tagging: a hit cuts the victim's speed to the share the weapon leaves
 * (AK-47: 40 %), which then grows back.
 */
public final class HitSlowdown {
    private static final NamespacedKey KEY = new NamespacedKey("ygcsgo", "hit_slowdown");
    /** CS:GO gave back a hundredth of the speed per 64-tick step. Valve does not publish the CS2 value. */
    static final double RECOVERY_PER_SECOND = 0.64;
    private static final long STEP_TICKS = 2L;
    /** m_flFlinchVelocityModifierLarge of the knife, the HE grenade and the incendiary grenade; the molotov has 1. */
    public static final double KNIFE = 0.3;
    public static final double HE_GRENADE = 0.3;
    public static final double INCENDIARY = 0.7;
    /**
     * The limit is ours: weapons.vdata has 0 for all SMGs, which would stop somebody dead with one bullet. The game
     * does not do that, and how it gets from the number to the speed is not published. 0.35 is the AWP.
     */
    private static final double LEAST_OF_A_GUN = 0.35;

    private final Plugin plugin;
    private final Map<UUID, Double> shares = new ConcurrentHashMap<>();
    private final Set<UUID> running = ConcurrentHashMap.newKeySet();

    public HitSlowdown(Plugin plugin) {
        this.plugin = plugin;
    }

    /** @param kept m_flFlinchVelocityModifierLarge of a gun */
    public static double ofGun(double kept) { return Math.max(LEAST_OF_A_GUN, kept); }

    /** Must run on the victim's own thread. */
    public void hit(Player victim, double keptShare) {
        if (!(keptShare < 1.0)) return;
        apply(victim, shares.merge(victim.getUniqueId(), Math.max(0.0, keptShare), Math::min));
        if (running.add(victim.getUniqueId())) {
            victim.getScheduler().runAtFixedRate(plugin, task -> {
                Double current = shares.get(victim.getUniqueId());
                double next = current == null || victim.isDead() ? 1.0 : recover(current, STEP_TICKS);
                if (next >= 1.0) {
                    task.cancel();
                    clear(victim);
                } else {
                    shares.put(victim.getUniqueId(), next);
                    apply(victim, next);
                }
            }, () -> forget(victim.getUniqueId()), STEP_TICKS, STEP_TICKS);
        }
    }

    static double recover(double share, long ticks) {
        return Math.min(1.0, share + RECOVERY_PER_SECOND * ticks / 20.0);
    }

    private void clear(Player player) {
        forget(player.getUniqueId());
        AttributeInstance speed = player.getAttribute(Attribute.MOVEMENT_SPEED);
        if (speed != null) speed.removeModifier(KEY);
    }

    private void forget(UUID playerId) {
        shares.remove(playerId);
        running.remove(playerId);
    }

    private static void apply(Player player, double share) {
        AttributeInstance speed = player.getAttribute(Attribute.MOVEMENT_SPEED);
        if (speed == null) return;
        speed.removeModifier(KEY);
        speed.addTransientModifier(new AttributeModifier(KEY, share - 1.0, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
    }
}
