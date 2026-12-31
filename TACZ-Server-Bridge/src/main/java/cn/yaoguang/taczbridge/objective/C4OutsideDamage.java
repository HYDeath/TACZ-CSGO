package cn.yaoguang.taczbridge.objective;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.listener.FirearmDamageListener;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.UUID;

/**
 * The blast of a C4 outside of matches. As strong as in a match and past the armour, but an ordinary hit of the one
 * who planted it: totems, land plugins, god mode and everybody who cancels the damage event have their say.
 */
public final class C4OutsideDamage {
    private C4OutsideDamage() {
    }

    /** On the thread of the victim. */
    public static void apply(TaczBridgePlugin plugin, Player victim, UUID planterId, double amount) {
        if (amount <= 0.0 || plugin.getCombatGate().isManaged(victim)) return;
        boolean own = victim.getUniqueId().equals(planterId);
        Player planter = own ? null : plugin.getServer().getPlayer(planterId);
        // Who plays a match by now hurts nobody outside of it under his name.
        if (planter != null && plugin.getCombatGate().isManaged(planter)) planter = null;
        Location at = victim.getLocation();
        if (!reaches(victim.isDead(), victim.getGameMode(), victim.isInvulnerable(), own || planter != null,
                () -> victim.getWorld().getPVP() && !plugin.getTerrainDestruction().isClaimed(at))) return;
        victim.setNoDamageTicks(0);
        FirearmDamageListener.begin(true);
        try {
            if (planter != null) victim.damage(amount, planter);
            else victim.damage(amount);
        } finally {
            FirearmDamageListener.end();
        }
    }

    /**
     * @param named whether the hit has a player's name on it or is the victim's own. Without one no land plugin can
     *              see that it is a fight between players, so {@code open} is asked: a fight is allowed here and nobody owns the land.
     */
    static boolean reaches(boolean dead, GameMode mode, boolean invulnerable, boolean named, java.util.function.BooleanSupplier open) {
        if (dead || invulnerable || mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) return false;
        return named || open.getAsBoolean();
    }
}
