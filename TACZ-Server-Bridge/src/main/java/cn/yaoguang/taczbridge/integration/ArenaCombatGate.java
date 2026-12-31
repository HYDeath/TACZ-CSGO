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

    /** Outside a match your own grenade stays gentle. */
    private static final double SURVIVAL_OWN_GRENADE = 0.35;

    @Override
    public boolean isManaged(Player player) {
        CombatActionService.Authorization result = authorize(
                player, TaczCombatAction.BOMB_PLANT, "lrtactical:c4");
        return result != null && result.decision() != CombatActionService.Decision.NOT_MANAGED;
    }

    @Override
    public boolean controlsCamera(Player player) {
        try {
            return plugin.getServer().getPluginManager().getPlugin("YG-CSGOArena")
                    instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena
                    && arena.getSpectators() != null && arena.getSpectators().isRoundSpectator(player);
        } catch (LinkageError olderArena) {
            return false;
        }
    }

    @Override
    public void active(Player player) {
        try {
            if (plugin.getServer().getPluginManager().getPlugin("YG-CSGOArena")
                    instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena && arena.getIdleWatch() != null) {
                arena.getIdleWatch().touch(player.getUniqueId());
            }
        } catch (LinkageError olderArena) {
            // It does not ask who is idle.
        }
    }

    @Override
    public void watch(Player player, java.util.UUID wanted) {
        try {
            if (plugin.getServer().getPluginManager().getPlugin("YG-CSGOArena")
                    instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena && arena.getSpectators() != null) {
                arena.getSpectators().watch(player, wanted);
            }
        } catch (LinkageError olderArena) {
            // It has no such request: nothing happens, as before.
        }
    }

    @Override
    public MatchRef matchOf(Player player) {
        try {
            if (!(plugin.getServer().getPluginManager().getPlugin("YG-CSGOArena")
                    instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena) || arena.getRoomRegistry() == null) return null;
            var session = arena.getRoomRegistry().findByPlayer(player.getUniqueId()).orElse(null);
            return session == null ? null : session.match()
                    .map(match -> new MatchRef(match.id(), session.def().displayName())).orElse(null);
        } catch (LinkageError olderArena) {
            return null;
        }
    }

    @Override
    public void handEmptied(Player player) {
        try {
            if (plugin.getServer().getPluginManager().getPlugin("YG-CSGOArena")
                    instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena && arena.getItemLifecycle() != null) {
                arena.getItemLifecycle().handEmptied(player);
            }
        } catch (LinkageError olderArena) {
            // It leaves the hand empty.
        }
    }

    @Override
    public void useItem(Player player, int entity) {
        try {
            if (plugin.getServer().getPluginManager().getPlugin("YG-CSGOArena")
                    instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena && arena.getItemLifecycle() != null) {
                arena.getItemLifecycle().use(player, entity);
            }
        } catch (LinkageError olderArena) {
            // Walking over it still takes it.
        }
    }

    @Override
    public boolean isRunning(String id) {
        try {
            return plugin.getServer().getPluginManager().getPlugin("YG-CSGOArena")
                    instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena && arena.getRoomRegistry() != null
                    && arena.getRoomRegistry().allRooms().stream().anyMatch(room -> room.match().filter(match -> match.id().equals(id)).isPresent());
        } catch (LinkageError olderArena) {
            return false;
        }
    }

    @Override
    public java.util.Set<java.util.UUID> membersOf(java.util.UUID room) {
        try {
            if (!(plugin.getServer().getPluginManager().getPlugin("YG-CSGOArena")
                    instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena) || arena.getRoomRegistry() == null) return java.util.Set.of();
            var session = arena.getRoomRegistry().find(room).orElse(null);
            return session == null ? java.util.Set.of() : java.util.Set.copyOf(session.participants().keySet());
        } catch (LinkageError olderArena) {
            return java.util.Set.of();
        }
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
        if (action == TaczCombatAction.THROWABLE_THROW && result.decision() == CombatActionService.Decision.NOT_MANAGED) {
            var contexts = plugin.getServer().getServicesManager().getRegistration(cn.yaoguang.csgoarena.service.CombatContextService.class);
            if (contexts != null) contexts.getProvider().threwOutside(player.getUniqueId());
        }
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
                    contexts.attackerFor(attacker.getUniqueId(), victim.getUniqueId(), mapKind(kind)).orElse(null),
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
                case FIRE -> cn.yaoguang.csgoarena.economy.DamageKindHint.Kind.FIRE;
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
    public void noteHit(Player attacker, Player victim, HitInfo hit) {
        try {
            int flags = (hit.headshot() ? cn.yaoguang.csgoarena.domain.KillFeedEntry.HEADSHOT : 0)
                    | (hit.throughWall() ? cn.yaoguang.csgoarena.domain.KillFeedEntry.WALL : 0)
                    | (hit.throughSmoke() ? cn.yaoguang.csgoarena.domain.KillFeedEntry.SMOKE : 0)
                    | (hit.noScope() ? cn.yaoguang.csgoarena.domain.KillFeedEntry.NO_SCOPE : 0)
                    | (hit.blind() ? cn.yaoguang.csgoarena.domain.KillFeedEntry.BLIND : 0);
            cn.yaoguang.csgoarena.service.HitNote.note(victim.getUniqueId(), attacker.getUniqueId(),
                    hit.gunId(), hit.itemId(), hit.weapon(), flags);
        } catch (LinkageError olderArena) {
            // An Arena build without a kill feed.
        }
    }

    @Override
    public void noteFlash(java.util.UUID thrower, java.util.UUID victim, long untilNanos) {
        try {
            if (!(plugin.getServer().getPluginManager().getPlugin("YG-CSGOArena")
                    instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena) || arena.getRoomRegistry() == null) return;
            var session = arena.getRoomRegistry().findByPlayer(victim).orElse(null);
            if (session == null) return;
            var from = session.participant(thrower).map(cn.yaoguang.csgoarena.service.RoomSession.Participant::team).orElse(null);
            var to = session.participant(victim).map(cn.yaoguang.csgoarena.service.RoomSession.Participant::team).orElse(null);
            if (cn.yaoguang.csgoarena.domain.Team.enemies(from, to)) session.stats().blinded(victim, thrower, untilNanos);
        } catch (LinkageError olderArena) {
            // An Arena build without these assists.
        }
    }

    @Override
    public double damageMultiplier(Player attacker, Player victim, DamageKind kind) {
        if (attacker == null || victim == null) return 1.0;
        boolean self = attacker.getUniqueId().equals(victim.getUniqueId());
        if (self && !isManaged(attacker)) return kind == DamageKind.GRENADE ? SURVIVAL_OWN_GRENADE : 1.0;
        RegisteredServiceProvider<cn.yaoguang.csgoarena.service.CombatContextService> registration =
                plugin.getServer().getServicesManager().getRegistration(cn.yaoguang.csgoarena.service.CombatContextService.class);
        if (registration == null) return 1.0;
        var contexts = registration.getProvider();
        var from = contexts.attackerFor(attacker.getUniqueId(), victim.getUniqueId(), mapKind(kind)).orElse(null);
        if (from == null || !self && !sameLiveTeam(from, contexts.contextFor(victim.getUniqueId()).orElse(null))) return 1.0;
        return share(from.rules(), kind, self);
    }

    /** The C4 times of the configuration file, in ticks, for rooms that set none themselves. */
    public static void useServerTimes(int plantTicks, int defuseTicks, int defuseKitTicks) {
        cn.yaoguang.csgoarena.domain.ServerRules.set(cn.yaoguang.csgoarena.domain.RoomRule.PLANT_TIME, plantTicks / 2);
        cn.yaoguang.csgoarena.domain.ServerRules.set(cn.yaoguang.csgoarena.domain.RoomRule.DEFUSE_TIME, defuseTicks / 2);
        cn.yaoguang.csgoarena.domain.ServerRules.set(cn.yaoguang.csgoarena.domain.RoomRule.DEFUSE_KIT_TIME, defuseKitTicks / 2);
    }

    @Override
    public boolean belongsToMap(org.bukkit.block.Block block) {
        return plugin.getServer().getPluginManager().getPlugin("YG-CSGOArena") instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena
                && arena.getMapGuard() != null && arena.getMapGuard().keeps(block);
    }

    @Override
    public int side(Player player) {
        var registration = plugin.getServer().getServicesManager().getRegistration(cn.yaoguang.csgoarena.service.CombatContextService.class);
        var context = registration == null ? null : registration.getProvider().contextFor(player.getUniqueId()).orElse(null);
        return context == null ? 0 : context.team() == cn.yaoguang.csgoarena.domain.Team.T ? 1 : 2;
    }

    @Override
    public cn.yaoguang.taczbridge.ballistics.Barriers barriers(Player player) {
        cn.yaoguang.csgoarena.domain.MatchRules rules = rulesOf(player);
        return rules == null ? cn.yaoguang.taczbridge.ballistics.Barriers.BLOCK : barriers(rules);
    }

    /** In a match with these rules. */
    public static cn.yaoguang.taczbridge.ballistics.Barriers barriers(cn.yaoguang.csgoarena.domain.MatchRules rules) {
        return rules.on(cn.yaoguang.csgoarena.domain.RoomRule.BARRIERS)
                ? cn.yaoguang.taczbridge.ballistics.Barriers.WINDOW : cn.yaoguang.taczbridge.ballistics.Barriers.AIR;
    }

    @Override
    public double runSpeedShare(Player player) {
        cn.yaoguang.csgoarena.domain.MatchRules rules = rulesOf(player);
        return rules == null ? 1.0 : rules.value(cn.yaoguang.csgoarena.domain.RoomRule.RUN_SPEED) / 100.0;
    }

    /** The part of its damage that reaches a teammate, or the thrower. */
    static double share(cn.yaoguang.csgoarena.domain.MatchRules rules, DamageKind kind, boolean self) {
        if (self && kind != DamageKind.GRENADE && kind != DamageKind.FIRE) return 1.0;
        return rules.value(self ? cn.yaoguang.csgoarena.domain.RoomRule.SELF_DAMAGE : switch (kind) {
            case GUN -> cn.yaoguang.csgoarena.domain.RoomRule.FRIENDLY_FIRE_GUNS;
            case GRENADE, EXPLOSION -> cn.yaoguang.csgoarena.domain.RoomRule.FRIENDLY_FIRE_GRENADES;
            case MELEE, FIRE -> cn.yaoguang.csgoarena.domain.RoomRule.FRIENDLY_FIRE_OTHER;
        }) / 100.0;
    }

    private cn.yaoguang.csgoarena.domain.@org.jetbrains.annotations.Nullable MatchRules rulesOf(Player player) {
        var registration = plugin.getServer().getServicesManager().getRegistration(
                cn.yaoguang.csgoarena.service.CombatContextService.class);
        return registration == null ? null : registration.getProvider().contextFor(player.getUniqueId())
                .map(cn.yaoguang.csgoarena.service.CombatContextService.CombatContext::rules).orElse(null);
    }

    private static boolean sameLiveTeam(cn.yaoguang.csgoarena.service.CombatContextService.CombatContext a,
                                        cn.yaoguang.csgoarena.service.CombatContextService.CombatContext b) {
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
