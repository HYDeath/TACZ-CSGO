package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.csgoarena.service.BombPlantPolicy;
import cn.yaoguang.csgoarena.service.CombatActionService;
import cn.yaoguang.taczbridge.TaczBridgePlugin;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.util.Objects;
import java.util.logging.Level;

public final class ArenaCombatGate implements CombatGate {
    private final TaczBridgePlugin plugin;

    public ArenaCombatGate(TaczBridgePlugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    @Override
    public boolean isManaged(Player player) {
        CombatActionService.Authorization result = authorize(
                player, TaczCombatAction.BOMB_PLANT, "lrtactical:c4");
        return result != null && result.decision() != CombatActionService.Decision.NOT_MANAGED;
    }

    @Override
    public PlantMode plantMode(Player player) {
        return switch (BombPlantPolicy.of(authorize(
                player, TaczCombatAction.BOMB_PLANT, "lrtactical:c4"))) {
            case FREE -> PlantMode.FREE;
            case ARENA_SITES -> PlantMode.ARENA_SITES;
            case DENY -> PlantMode.DENY;
        };
    }

    @Override
    public boolean allows(Player player, TaczCombatAction action, String logicalItemId) {
        CombatActionService.Authorization result = authorize(player, action, logicalItemId);
        if (result == null) return false;
        boolean allowed = result.decision() != CombatActionService.Decision.DENY;
        if (!allowed && plugin.isDebug()) {
            plugin.getLogger().info("[TaczBridge] Arena denied " + action + " for "
                    + player.getName() + " item=" + logicalItemId + " reason=" + result.reason());
        }
        return allowed;
    }

    @Override
    public boolean allowsDamage(Player attacker, Player victim, DamageKind kind) {
        RegisteredServiceProvider<cn.yaoguang.csgoarena.service.CombatContextService> registration =
                plugin.getServer().getServicesManager().getRegistration(
                        cn.yaoguang.csgoarena.service.CombatContextService.class);
        if (registration == null) return true; // no context service: vanilla listeners still apply
        try {
            var contexts = registration.getProvider();
            var decision = cn.yaoguang.csgoarena.service.CombatRuleEngine.decide(
                    contexts.contextFor(attacker.getUniqueId()).orElse(null),
                    contexts.contextFor(victim.getUniqueId()).orElse(null),
                    attacker.getUniqueId().equals(victim.getUniqueId()),
                    mapKind(kind));
            boolean allowed = decision != cn.yaoguang.csgoarena.service.CombatRuleEngine.Decision.DENY;
            if (!allowed && plugin.isDebug()) {
                plugin.getLogger().info("[TaczBridge] Arena denied " + kind + " damage "
                        + attacker.getName() + " -> " + victim.getName());
            }
            if (allowed) noteDamageKind(attacker, victim, kind);
            return allowed;
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING,
                    "[TaczBridge] Arena damage authorization failed; damage denied", e);
            return false;
        }
    }

    /**
     * Tells Arena's economy what is about to hurt the victim, so a grenade or
     * knife kill is paid as one whatever the killer holds by then.
     */
    private void noteDamageKind(Player attacker, Player victim, DamageKind kind) {
        try {
            var hint = switch (kind) {
                case GUN -> cn.yaoguang.csgoarena.economy.DamageKindHint.Kind.GUN;
                case MELEE -> cn.yaoguang.csgoarena.economy.DamageKindHint.Kind.KNIFE;
                case GRENADE -> cn.yaoguang.csgoarena.economy.DamageKindHint.Kind.GRENADE;
                default -> null;
            };
            if (hint != null) {
                cn.yaoguang.csgoarena.economy.DamageKindHint.mark(
                        victim.getUniqueId(), attacker.getUniqueId(), hint);
            }
        } catch (LinkageError olderArena) {
            // An Arena build without the hint keeps paying by the held weapon.
        }
    }

    @Override
    public double damageMultiplier(Player attacker, Player victim, DamageKind kind) {
        if (attacker == null || victim == null || kind != DamageKind.GRENADE) return 1.0;
        if (!attacker.getUniqueId().equals(victim.getUniqueId())
                && !sameLiveTeam(attacker, victim)) return 1.0;
        return 0.35;
    }

    private boolean sameLiveTeam(Player attacker, Player victim) {
        RegisteredServiceProvider<cn.yaoguang.csgoarena.service.CombatContextService> registration =
                plugin.getServer().getServicesManager().getRegistration(
                        cn.yaoguang.csgoarena.service.CombatContextService.class);
        if (registration == null) return false;
        var contexts = registration.getProvider();
        var a = contexts.contextFor(attacker.getUniqueId()).orElse(null);
        var b = contexts.contextFor(victim.getUniqueId()).orElse(null);
        return a != null && b != null && a.live() && b.live()
                && a.roomId().equals(b.roomId())
                && a.matchId().equals(b.matchId())
                && a.roundId().equals(b.roundId())
                && a.team() == b.team();
    }

    private static cn.yaoguang.csgoarena.service.CombatRuleEngine.DamageKind mapKind(DamageKind kind) {
        return switch (kind) {
            case GUN -> cn.yaoguang.csgoarena.service.CombatRuleEngine.DamageKind.GUN;
            case MELEE -> cn.yaoguang.csgoarena.service.CombatRuleEngine.DamageKind.MELEE;
            case GRENADE -> cn.yaoguang.csgoarena.service.CombatRuleEngine.DamageKind.GRENADE;
            case EXPLOSION -> cn.yaoguang.csgoarena.service.CombatRuleEngine.DamageKind.EXPLOSION;
            case FIRE -> cn.yaoguang.csgoarena.service.CombatRuleEngine.DamageKind.FIRE;
        };
    }

    private CombatActionService.Authorization authorize(Player player, TaczCombatAction action,
                                                         String logicalItemId) {
        RegisteredServiceProvider<CombatActionService> registration =
                plugin.getServer().getServicesManager().getRegistration(CombatActionService.class);
        if (registration == null) {
            // Arena is installed but its authorization service is unavailable: fail closed.
            return null;
        }
        try {
            CombatActionService.ActionType actionType;
            try {
                actionType = CombatActionService.ActionType.valueOf(action.name());
            } catch (IllegalArgumentException missingAction) {
                if (action == TaczCombatAction.BOMB_PLANT || action == TaczCombatAction.BOMB_DEFUSE) {
                    if (plugin.isDebug()) {
                        plugin.getLogger().warning("[TaczBridge] Arena API is too old for " + action
                                + "; rebuild and deploy YG-CSGOArena before enabling C4.");
                    }
                    return null;
                }
                throw missingAction;
            }
            return registration.getProvider().authorize(
                    new CombatActionService.ActionRequest(player.getUniqueId(), actionType, logicalItemId));
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.WARNING,
                    "[TaczBridge] Arena combat authorization failed; action denied", e);
            return null;
        }
    }
}
