package cn.yaoguang.csgoarena.protection;

import cn.yaoguang.csgoarena.residence.ResidenceProtectionPort;
import cn.yaoguang.csgoarena.service.CombatContextService;
import cn.yaoguang.csgoarena.service.CombatRuleEngine;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.projectiles.ProjectileSource;

/**
 * Arena backstop for player-vs-player damage. Bridge blocks disallowed
 * damage at the source with the exact kind; this listener re-validates every
 * Bukkit damage event with the same {@link CombatRuleEngine}, so third-party
 * damage sources cannot bypass room/round/team/self rules either.
 */
public final class CombatProtectionListener implements Listener {
    private final CombatContextService contexts;
    private final ResidenceProtectionPort residence;
    private final ProtectionSettings settings;

    public CombatProtectionListener(CombatContextService contexts,
                                    ResidenceProtectionPort residence, ProtectionSettings settings) {
        this.contexts = contexts;
        this.residence = residence;
        this.settings = settings;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        Player attacker = playerSource(event.getDamageSource().getCausingEntity());
        if (attacker == null) attacker = playerSource(event.getDamager());
        if (attacker == null) return;

        boolean self = attacker.getUniqueId().equals(victim.getUniqueId());
        CombatRuleEngine.Decision decision = CombatRuleEngine.decide(
                contexts.contextFor(attacker.getUniqueId()).orElse(null),
                contexts.contextFor(victim.getUniqueId()).orElse(null),
                self, classify(event.getCause()));
        if (decision == CombatRuleEngine.Decision.DENY) {
            event.setCancelled(true);
            return;
        }
        if (decision == CombatRuleEngine.Decision.ALLOW) {
            event.setCancelled(false);
            if (settings.denyPvp(residence.query(victim.getLocation(), attacker))) event.setCancelled(true);
            return;
        }
        if (!self && settings.denyPvp(residence.query(victim.getLocation(), attacker))) event.setCancelled(true);
    }

    /**
     * Conservative Bukkit-cause mapping. Bridge distinguishes GUN vs MELEE at
     * the source; both resolve against the same friendlyFire flag here.
     */
    static CombatRuleEngine.DamageKind classify(EntityDamageEvent.DamageCause cause) {
        return switch (cause) {
            case ENTITY_EXPLOSION, BLOCK_EXPLOSION -> CombatRuleEngine.DamageKind.GRENADE;
            case FIRE, FIRE_TICK, LAVA, CAMPFIRE -> CombatRuleEngine.DamageKind.FIRE;
            case PROJECTILE -> CombatRuleEngine.DamageKind.GUN;
            default -> CombatRuleEngine.DamageKind.OTHER;
        };
    }

    private Player playerSource(Entity entity) {
        if (entity instanceof Player player) return player;
        if (entity instanceof Projectile projectile) {
            ProjectileSource shooter = projectile.getShooter();
            if (shooter instanceof Player player) return player;
        }
        return null;
    }
}
