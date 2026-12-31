package cn.yaoguang.taczbridge.objective;

import cn.yaoguang.csgoarena.service.C4KillCredit;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;

/**
 * Applies C4 damage as true HP loss. CS2 C4 ignores Kevlar; we also skip
 * vanilla armor / toughness so a 100 HP arena target dies at full damage.
 * Only for players in a match; outside of one it is {@link C4OutsideDamage}.
 */
public final class C4TrueDamage {
    private C4TrueDamage() {
    }

    public static void apply(Player player, double amount) {
        if (player == null || !player.isOnline() || player.isDead() || amount <= 0.0) return;
        if (player.getGameMode() == GameMode.SPECTATOR) return;
        player.setNoDamageTicks(0);
        player.setAbsorptionAmount(0.0);
        player.setInvulnerable(false);
        double health = player.getHealth();
        if (player.getGameMode() == GameMode.CREATIVE) {
            player.setHealth(amount >= health ? 0.0 : Math.max(0.01, health - amount));
            return;
        }
        if (amount >= health) {
            C4KillCredit.mark(player.getUniqueId());
            player.damage(Math.max(amount, health + 1.0));
            if (!player.isDead() && player.getHealth() > 0.0) player.setHealth(0.0);
            return;
        }
        player.setHealth(Math.max(0.01, health - amount));
        player.playHurtAnimation(0.0f);
    }
}
