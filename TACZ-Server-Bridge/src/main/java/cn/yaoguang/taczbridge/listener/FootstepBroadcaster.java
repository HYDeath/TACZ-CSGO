package cn.yaoguang.taczbridge.listener;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Match-only 3P footsteps. Plays at the emitter so clients get direction and
 * distance; blocked LOS is muffled. Compatible with Sound Physics mods.
 */
public final class FootstepBroadcaster implements Listener {
    public static final double STEP_DISTANCE = 2.2;
    public static final double HEAR_RANGE = 36.0;
    public static final double BASE_VOLUME = 1.8;
    public static final double OCCLUDED_VOLUME = 0.45;

    private final TaczBridgePlugin plugin;
    private final Map<UUID, Double> traveled = new ConcurrentHashMap<>();

    public FootstepBroadcaster(TaczBridgePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null || !plugin.getCombatGate().isManaged(player)) {
            traveled.remove(player.getUniqueId());
            return;
        }
        if (player.isSneaking()
                || (plugin.walkState() != null && plugin.walkState().isWalking(player.getUniqueId()))
                || player.isFlying() || player.isGliding()
                || player.isInsideVehicle() || player.getGameMode() == org.bukkit.GameMode.SPECTATOR) {
            return;
        }
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        double step = Math.hypot(dx, dz);
        if (step < 0.01) return;
        double total = traveled.merge(player.getUniqueId(), step, Double::sum);
        if (total < STEP_DISTANCE) return;
        traveled.put(player.getUniqueId(), total - STEP_DISTANCE);
        broadcast(player, to);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        traveled.remove(event.getPlayer().getUniqueId());
    }

    private void broadcast(Player source, Location at) {
        String sound = stepSoundKey(source);
        for (Player listener : source.getWorld().getPlayers()) {
            if (!listener.isOnline()) continue;
            double dist = listener.equals(source) ? 0.0 : listener.getLocation().distance(at);
            if (dist > HEAR_RANGE) continue;
            float volume = listener.equals(source)
                    ? (float) (BASE_VOLUME * 0.55)
                    : (float) Math.max(0.08, BASE_VOLUME * (1.0 - dist / HEAR_RANGE));
            if (!listener.equals(source) && !lineOfSight(source, listener)) {
                volume *= (float) OCCLUDED_VOLUME;
            }
            FootstepVoice.Mix voice = FootstepVoice.vertical(at.getY(), listener.getEyeLocation().getY());
            volume *= voice.volumeMul();
            listener.playSound(at, sound, SoundCategory.PLAYERS, volume, voice.pitch());
        }
    }

    static boolean lineOfSight(Player source, Player listener) {
        Location from = source.getEyeLocation();
        Location to = listener.getEyeLocation();
        if (from.getWorld() == null || to.getWorld() == null || !from.getWorld().equals(to.getWorld())) return false;
        Vector delta = to.toVector().subtract(from.toVector());
        double length = delta.length();
        if (length < 0.2) return true;
        RayTraceResult hit = from.getWorld().rayTraceBlocks(from, delta.normalize(), length,
                FluidCollisionMode.NEVER, true);
        return hit == null || hit.getHitBlock() == null;
    }

    static String stepSoundKey(Player player) {
        Block ground = player.getLocation().subtract(0, 0.2, 0).getBlock();
        return CsgoFootstepSounds.soundKey(ground.getType().name());
    }
}
