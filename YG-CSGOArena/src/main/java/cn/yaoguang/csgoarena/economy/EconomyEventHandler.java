package cn.yaoguang.csgoarena.economy;

import cn.yaoguang.csgoarena.domain.RoundPhase;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.RoomSession;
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

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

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

    private record AttackerEntry(UUID attackerId, Team attackerTeam, WeaponCategory category, long timestampMs) {}

    private final RoomRegistry rooms;
    private final WeaponShop   shop;

    /** victim UUID → last known attacker */
    private final Map<UUID, AttackerEntry> lastAttacker = new ConcurrentHashMap<>();

    public EconomyEventHandler(RoomRegistry rooms, WeaponShop shop) {
        this.rooms = rooms;
        this.shop  = shop;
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
        WeaponCategory cat = detectCategory(attacker.getInventory().getItemInMainHand());

        lastAttacker.put(victim.getUniqueId(),
                new AttackerEntry(attacker.getUniqueId(), attackerTeam, cat, System.currentTimeMillis()));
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
            int reward  = economy.config().killBonusFor(entry.category());
            int newBal  = economy.awardKill(entry.attackerId(), entry.category());
            Player attacker = event.getEntity().getServer().getPlayer(entry.attackerId());
            if (attacker != null) {
                attacker.sendMessage("§a[经济] 击杀奖励 §e+" + reward + " §a→ 余额 §e$" + newBal);
            }
        }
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
