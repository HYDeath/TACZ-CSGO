package cn.yaoguang.csgoarena.economy;

import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.port.ArenaClientPort;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.RoomSession;
import cn.yaoguang.csgoarena.shop.ShopCatalogPolicy;
import cn.yaoguang.csgoarena.shop.ShopEntry;
import cn.yaoguang.csgoarena.shop.WeaponCategory;
import cn.yaoguang.csgoarena.shop.WeaponShop;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Listens for kills and team-damage events and updates {@link MatchEconomy}.
 *
 * <p>Uses a two-step approach:
 * <ol>
 *   <li>{@code EntityDamageByEntityEvent (MONITOR)} — records the last attacker
 *       per victim so projectile kills (TACZ bullets, throwables) are attributed.</li>
 *   <li>{@code PlayerDeathEvent (MONITOR)} — processes the kill/TK reward using
 *       the cached attacker entry (valid ≤5 s).</li>
 * </ol>
 */
public final class EconomyEventHandler implements Listener {

    /** How long (ms) to consider a cached attacker entry valid after the last hit. */
    private static final long ATTACKER_TTL_MS = 5_000L;

    private record AttackerEntry(UUID attackerId, Team attackerTeam, WeaponCategory category,
                                 String weaponId, long timestampMs) {}

    private final RoomRegistry rooms;
    private final WeaponShop   shop;
    private final java.util.function.Supplier<ArenaClientPort> client;

    /** victim UUID → last known attacker */
    private final Map<UUID, AttackerEntry> lastAttacker = new ConcurrentHashMap<>();

    public EconomyEventHandler(RoomRegistry rooms, WeaponShop shop, java.util.function.Supplier<ArenaClientPort> client) {
        this.rooms = rooms;
        this.shop  = shop;
        this.client = client;
    }

    // ── Track last attacker (for projectile/gun kills) ────────────────────────

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;

        Player attacker = resolveAttacker(event.getDamager());
        if (attacker == null || attacker.equals(victim)) return;

        // Only track if both players are in the same live room
        RoomSession session = rooms.findByPlayer(victim.getUniqueId()).orElse(null);
        if (session == null) return;
        if (!session.contains(attacker.getUniqueId())) return;

        Team attackerTeam = session.participants().get(attacker.getUniqueId()) != null
                ? session.participants().get(attacker.getUniqueId()).team() : null;
        // The Bridge says what actually did the damage; the held item is only the fallback
        // (a grenade lands after its thrower has switched back to a gun).
        DamageKindHint.Kind kind = DamageKindHint.take(victim.getUniqueId(), attacker.getUniqueId());
        ItemStack held = attacker.getInventory().getItemInMainHand();
        WeaponCategory cat;
        String weaponId = null;
        if (kind == DamageKindHint.Kind.GRENADE || kind == DamageKindHint.Kind.FIRE) {
            cat = WeaponCategory.GRENADE;
        } else if (kind == DamageKindHint.Kind.KNIFE) {
            cat = WeaponCategory.KNIFE;
        } else {
            // The gun that fired; its owner may already hold something else.
            var hit = cn.yaoguang.csgoarena.service.HitNote.peek(victim.getUniqueId(), attacker.getUniqueId());
            weaponId = hit != null && hit.gunId() != null ? hit.gunId() : shop.extractGunId(held);
            cat = weaponId != null ? shop.categoryFor(weaponId) : detectCategory(held);
        }

        lastAttacker.put(victim.getUniqueId(), new AttackerEntry(
                attacker.getUniqueId(), attackerTeam, cat, weaponId, System.currentTimeMillis()));
    }

    // ── Process kill on death ─────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();

        AttackerEntry entry = lastAttacker.remove(victim.getUniqueId());
        if (entry == null || System.currentTimeMillis() - entry.timestampMs() > ATTACKER_TTL_MS) return;

        RoomSession session = rooms.findByPlayer(victim.getUniqueId()).orElse(null);
        if (session == null) return;
        if (!session.contains(entry.attackerId())) return;

        // Check round is live — no kill rewards during FREEZE
        boolean inLive = session.match()
                .flatMap(m -> m.currentRound())
                .filter(r -> r.phase() == RoundPhase.LIVE)
                .isPresent();
        if (!inLive) return;

        MatchEconomy economy = session.matchEconomy();
        if (economy == null) return;

        Team victimTeam   = session.participants().getOrDefault(victim.getUniqueId(),
                                session.participants().values().stream().findFirst().orElse(null)) == null ? null
                : session.participants().get(victim.getUniqueId()) != null
                    ? session.participants().get(victim.getUniqueId()).team() : null;
        Team attackerTeam = entry.attackerTeam();

        if (victimTeam != null && victimTeam == attackerTeam) {
            // Team kill — penalize the shooter
            int newBal = economy.penalizeTK(entry.attackerId());
            Player attacker = event.getEntity().getServer().getPlayer(entry.attackerId());
            if (attacker != null) {
                attacker.sendMessage("§c[经济] 误伤队友！扣款 §e" + economy.config().teamKillPenalty()
                        + " §c→ 余额 §e$" + newBal);
            }
        } else {
            // Valid kill — reward attacker
            int reward  = economy.config().killBonusFor(entry.category(), entry.weaponId());
            int newBal  = economy.awardKill(entry.attackerId(), entry.category(), entry.weaponId());
            Player attacker = event.getEntity().getServer().getPlayer(entry.attackerId());
            if (attacker != null && !showMoney(attacker, newBal)) {
                attacker.sendMessage("§a[经济] 击杀奖励 §e+" + reward + " §a→ 余额 §e$" + newBal);
            }
            // CS2: every CT is paid a small team bonus for each terrorist killed.
            int teamBonus = economy.config().ctKillTeamBonus();
            if (teamBonus > 0 && attackerTeam == Team.CT && victimTeam == Team.T) {
                session.participants().forEach((uuid, participant) -> {
                    if (participant.disconnected() || participant.team() != Team.CT) return;
                    int balance = economy.add(uuid, teamBonus);
                    Player paid = event.getEntity().getServer().getPlayer(uuid);
                    if (paid != null) showMoney(paid, balance);
                });
            }
        }
    }

    /**
     * What a kill with each gun and knife of a shop list pays, looked up as {@link #onPlayerDeath} does.
     * Grenades and armor are left out; the Zeus is sold as gear and is a gun.
     */
    public static Map<String, Integer> killRewards(List<ShopEntry> entries, EconomyConfig config,
                                                   Function<String, WeaponCategory> categoryFor) {
        Map<String, Integer> rewards = new LinkedHashMap<>();
        for (ShopEntry entry : entries) {
            if (entry.category() == WeaponCategory.GRENADE || ShopCatalogPolicy.isGearToken(entry.gunId())) continue;
            rewards.put(entry.gunId(), config.killBonusFor(categoryFor.apply(entry.gunId()), entry.gunId()));
        }
        return rewards;
    }

    /** @return whether the client shows what the kill paid beside the money */
    private boolean showMoney(Player player, int balance) {
        ArenaClientPort port = client.get();
        return port != null && port.sendMoney(player, balance);
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private static Player resolveAttacker(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Player p) return p;
        return null;
    }

    /**
     * Detects the weapon category from the item held by the attacker.
     * Falls back to RIFLE when the gun is not in the shop catalogue.
     */
    private WeaponCategory detectCategory(ItemStack held) {
        if (held == null) return WeaponCategory.KNIFE;
        // Check if it's a TACZ proxy paper item (via custom_data GunId tag)
        // We rely on WeaponShop.categoryFor() which takes a gunId String
        // The gunId is extracted by Bridge's ProxyItemReader — but Arena can't
        // call Bridge directly here. Instead we delegate to WeaponShop which
        // only needs a gunId string extracted from a hook we'll register later.
        // For now, rely on the shop's ability to match categories:
        String gunId = shop.extractGunId(held);
        if (gunId == null) return WeaponCategory.KNIFE; // melee / fist
        return shop.categoryFor(gunId);
    }
}
