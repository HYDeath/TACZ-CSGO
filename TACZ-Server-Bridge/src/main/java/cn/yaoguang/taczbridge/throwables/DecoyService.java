package cn.yaoguang.taczbridge.throwables;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.item.ProxyItemReader;
import cn.yaoguang.taczbridge.network.ShotSound;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Decoy grenades that lie on the ground and sound like the gun of whoever has thrown them, or like a Glock. On the radar of the
 * other side each is an enemy like any other.
 * <p>None of Valve's files has a number for how long and in which rhythm: 15 seconds and the pauses are our own.
 */
public final class DecoyService {
    public static final long LASTS_MILLIS = 15_000L;

    /**
     * @param cycle milliseconds between two shots
     * @param shot  what of them is heard and how far, as with the gun itself
     */
    public record Gun(String gunId, @Nullable String displayId, long cycle, boolean automatic, ShotSound.Shot shot, boolean inMatch) {}

    /** @param at where it lies, for any thread */
    public record Shown(UUID id, UUID thrower, UUID worldId, double x, double y, double z) {}

    private static final class Active {
        final Shown shown;
        long next;
        int burst;

        Active(Shown shown, long next) {
            this.shown = shown;
            this.next = next;
        }
    }

    private final TaczBridgePlugin plugin;
    private final Map<UUID, Active> lying = new ConcurrentHashMap<>();

    public DecoyService(TaczBridgePlugin plugin) { this.plugin = plugin; }

    /** The rifle on the back or in the hands, without one the pistol. */
    public Gun gunOf(Player player) {
        for (int slot = 0; slot < 2; slot++) {
            ProxyItemReader.ProxyState state = ProxyItemReader.readState(player.getInventory().getItem(slot));
            if (state == null || state.gunId() == null) continue;
            return gun(state.gunId(), state, plugin.getCombatGate().isManaged(player));
        }
        return gun("cs2_wt:glock_18", null, plugin.getCombatGate().isManaged(player));
    }

    private Gun gun(String id, @Nullable ProxyItemReader.ProxyState state, boolean inMatch) {
        var weapon = plugin.getCs2Weapons().resolveGun(id);
        return new Gun(id, state == null ? null : state.displayId(), weapon == null ? 150L : Math.max(50L, Math.round(weapon.cycleTimeSeconds * 1000.0)),
                weapon != null && weapon.automatic, inMatch ? ShotSound.inMatch(weapon, state) : new ShotSound.Shot(ShotSound.PLAIN, ShotSound.RANGE), inMatch);
    }

    /** Every tick while it lies there, on the thread of its region. */
    public void tick(UUID id, int entityId, Location at, @Nullable Gun gun, UUID thrower) {
        long now = System.currentTimeMillis();
        // On the floor, as the feet of an enemy are.
        Active active = lying.computeIfAbsent(id, key -> new Active(new Shown(id, thrower, at.getWorld().getUID(), at.getX(), at.getY() - Cs2GrenadeFlight.RADIUS, at.getZ()), now + 300L));
        if (gun == null || now < active.next) return;
        ThreadLocalRandom random = ThreadLocalRandom.current();
        if (active.burst <= 0) active.burst = gun.automatic ? random.nextInt(2, 6) : random.nextInt(1, 3);
        active.burst--;
        active.next = now + (active.burst > 0 ? gun.cycle : random.nextLong(700L, 2_600L));
        plugin.getShootHandler().sendShot(null, entityId, gun.gunId, gun.displayId, gun.shot, gun.inMatch, at);
    }

    public void end(UUID id) { lying.remove(id); }

    public Collection<Shown> shown() { return lying.values().stream().map(active -> active.shown).toList(); }
}
