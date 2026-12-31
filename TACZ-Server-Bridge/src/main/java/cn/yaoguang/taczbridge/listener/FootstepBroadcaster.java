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
    /** Falling this far makes a landing sound; a stair does not. */
    private static final double LANDING_HEIGHT = 0.7;
    /** Whoever comes this far above the place where they left the ground has jumped, and that is always heard. */
    private static final double JUMP_HEIGHT = 0.4;
    /** The sounds of the client end at the same distance and get quieter on the way there. */
    public static final double HEAR_RANGE = 36.0;
    private static final float VOLUME = 1.0f;
    public static final double OCCLUDED_VOLUME = 0.45;

    private final TaczBridgePlugin plugin;
    private final Map<UUID, Double> traveled = new ConcurrentHashMap<>();
    /** A jump or fall that has not landed yet: where it began, and its highest point. */
    private record Air(double from, double top) {}

    private final Map<UUID, Air> air = new ConcurrentHashMap<>();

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
            air.remove(player.getUniqueId());
            return;
        }
        if (player.getGameMode() == org.bukkit.GameMode.SPECTATOR) return;
        if (!player.isOnGround()) {
            // No steps in the air; the landing is heard, even with the walk key or crouched.
            if (!player.isClimbing()) air.merge(player.getUniqueId(), new Air(from.getY(), Math.max(from.getY(), to.getY())),
                    (before, now) -> new Air(before.from(), Math.max(before.top(), now.top())));
            else air.remove(player.getUniqueId());
            return;
        }
        Air flight = air.remove(player.getUniqueId());
        if (flight != null && lands(flight.from(), flight.top(), to.getY())) {
            traveled.remove(player.getUniqueId());
            broadcast(player, to);
            return;
        }
        if (player.isSneaking()
                || (plugin.walkState() != null && plugin.walkState().isWalking(player.getUniqueId()))
                || player.isFlying() || player.isGliding()
                || player.isInsideVehicle()) {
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
        air.remove(event.getPlayer().getUniqueId());
    }

    /** Whether coming down at this height is heard. */
    static boolean lands(double from, double top, double at) { return top - from >= JUMP_HEIGHT || top - at >= LANDING_HEIGHT; }

    private void broadcast(Player source, Location at) {
        String sound = stepSoundKey(source);
        for (Player listener : source.getWorld().getPlayers()) {
            if (!listener.isOnline()) continue;
            double dist = listener.equals(source) ? 0.0 : listener.getLocation().distance(at);
            if (dist > HEAR_RANGE) continue;
            float volume = VOLUME;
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
                FluidCollisionMode.NEVER, true, block -> block.getType() != org.bukkit.Material.BARRIER);
        return hit == null || hit.getHitBlock() == null;
    }

    static String stepSoundKey(Player player) {
        Location feet = player.getLocation();
        Block ground = feet.getBlock();
        // A carpet and a thin layer of snow are walked on although the feet are in their block.
        String thin = ground.getType().name();
        if (!thin.endsWith("CARPET") && !thin.equals("SNOW") && !thin.equals("LEAF_LITTER") && !thin.equals("PINK_PETALS")) {
            ground = feet.subtract(0, 0.2, 0).getBlock();
            // Fences and walls are higher than their block.
            if (ground.isPassable()) ground = ground.getRelative(org.bukkit.block.BlockFace.DOWN);
        }
        return CsgoFootstepSounds.soundKey(ground.getBlockData().getSoundGroup().getStepSound().key().value());
    }
}
