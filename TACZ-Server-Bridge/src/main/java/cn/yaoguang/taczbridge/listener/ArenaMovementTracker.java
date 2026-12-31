package cn.yaoguang.taczbridge.listener;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.ballistics.HipFireInaccuracy;
import cn.yaoguang.taczbridge.cs2data.Cs2Accuracy;
import cn.yaoguang.taczbridge.movement.ClientSpeed;
import cn.yaoguang.taczbridge.movement.HitboxHistory;
import io.papermc.paper.event.packet.ClientTickEndEvent;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Arena-only horizontal speed from real displacement. {@code Player#getVelocity}
 * is ~0 while walking, so CS2 move/jump inaccuracy never fired from velocity.
 */
public final class ArenaMovementTracker implements Listener {
    private static final long STALE_TICKS = 2L;
    /** Whoever stops comes to rest in small steps, so a longer gap is only a slow line. */
    private static final long GAP_TICKS = 6L;

    private final TaczBridgePlugin plugin;
    private final Map<UUID, Sample> samples = new ConcurrentHashMap<>();

    public ArenaMovementTracker(TaczBridgePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null || !plugin.getCombatGate().isManaged(player)) {
            samples.remove(player.getUniqueId());
            return;
        }
        double step = Math.hypot(to.getX() - from.getX(), to.getZ() - from.getZ());
        long tick = player.getWorld().getGameTime();
        Sample sample = samples.computeIfAbsent(player.getUniqueId(), ignored -> new Sample());
        if (tick != sample.lastTick) {
            sample.window[2] = sample.window[1];
            sample.window[1] = sample.window[0];
            sample.window[0] = 0.0;
            sample.lastTick = tick;
        }
        sample.window[0] += step;
        sample.moved = new Vector(to.getX() - from.getX(), to.getY() - from.getY(), to.getZ() - from.getZ());
        double rise = to.getY() - from.getY();
        boolean ground = player.isOnGround();
        long now = System.nanoTime();
        if (sample.onGround && !ground && rise > 0.0) sample.jumpNanos = now;
        if (!sample.onGround && ground) {
            sample.landNanos = now;
            sample.landSpeed = Math.max(0.0, -sample.vertical);
        }
        sample.vertical = ground ? 0.0 : rise;
        sample.onGround = ground;
        sample.history.add(now, new HitboxHistory.Position(to.getX(), to.getY(), to.getZ(), player.getHeight()));
    }

    /** Only those have a sample who have moved in a match. */
    @EventHandler
    public void onClientTick(ClientTickEndEvent event) {
        Sample sample = samples.get(event.getPlayer().getUniqueId());
        if (sample == null) return;
        Location at = event.getPlayer().getLocation();
        sample.client.end(at.getX(), at.getZ(), at.getWorld().getGameTime());
    }

    /** Whoever crouches without a step does not move for the server, but the body to hit is another one. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPose(org.bukkit.event.entity.EntityPoseChangeEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        Sample sample = samples.get(player.getUniqueId());
        if (sample == null) return;
        // The event comes before the change.
        double height = switch (event.getPose()) {
            case STANDING -> 1.8;
            case SNEAKING -> 1.5;
            default -> 0.0;
        };
        if (height == 0.0) return;
        Location at = player.getLocation();
        sample.history.add(System.nanoTime(), new HitboxHistory.Position(at.getX(), at.getY(), at.getZ(), height));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        samples.remove(event.getPlayer().getUniqueId());
    }

    /** Blocks per tick over the ground. A client that does not tell its ticks counts as moving for up to two more. */
    public double horizontalSpeed(Player player) {
        if (player == null) return 0.0;
        Sample sample = samples.get(player.getUniqueId());
        long tick = player.getWorld().getGameTime();
        double told = sample == null ? -1.0 : sample.client.at(tick, STALE_TICKS);
        if (told >= 0.0) return told;
        if (sample == null || tick - sample.lastTick > STALE_TICKS) {
            Vector velocity = player.getVelocity();
            return Math.hypot(velocity.getX(), velocity.getZ());
        }
        return HipFireInaccuracy.peak(sample.window);
    }

    /** Movement of the last tick; the server's own velocity stays zero for a walking player. */
    public Vector velocity(Player player) {
        Sample sample = player == null ? null : samples.get(player.getUniqueId());
        if (sample == null || player.getWorld().getGameTime() - sample.lastTick > GAP_TICKS) return new Vector();
        return sample.moved.clone();
    }

    public boolean onGround(Player player) {
        if (player == null) return true;
        Sample sample = samples.get(player.getUniqueId());
        if (sample == null || player.getWorld().getGameTime() - sample.lastTick > STALE_TICKS) {
            return player.isOnGround();
        }
        return sample.onGround;
    }

    /** How the player moves right now, for the inaccuracy of a shot. */
    public Cs2Accuracy.Motion motion(Player player, double fullSpeedBlocksPerTick, boolean walking) {
        boolean crouching = player.isSneaking();
        double fraction = fullSpeedBlocksPerTick <= 0.0 ? 0.0 : horizontalSpeed(player) / fullSpeedBlocksPerTick;
        boolean ladder = player.isClimbing();
        Sample sample = samples.get(player.getUniqueId());
        boolean airborne = !ladder && !onGround(player);
        if (sample == null) {
            return new Cs2Accuracy.Motion(crouching, walking, ladder, fraction, airborne,
                    airborne ? Cs2Accuracy.JUMP_SPEED_CS : 0.0,
                    Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, 0.0);
        }
        long now = System.nanoTime();
        return new Cs2Accuracy.Motion(crouching, walking, ladder, fraction, airborne,
                Cs2Accuracy.toCsUnitsPerSecond(Math.abs(sample.vertical)),
                secondsSince(sample.jumpNanos, now), secondsSince(sample.landNanos, now),
                Cs2Accuracy.toCsUnitsPerSecond(sample.landSpeed));
    }

    /** The body of {@code target} where a shooter with this ping saw it. */
    public BoundingBox seenBy(int shooterPing, Player target) {
        Location at = target.getLocation();
        HitboxHistory.Position now = new HitboxHistory.Position(at.getX(), at.getY(), at.getZ(), target.getHeight());
        Sample sample = samples.get(target.getUniqueId());
        HitboxHistory.Position seen = sample == null ? now
                : sample.history.at(System.nanoTime() - HitboxHistory.rewindNanos(shooterPing), now);
        double half = target.getWidth() / 2.0;
        return new BoundingBox(seen.x() - half, seen.y(), seen.z() - half,
                seen.x() + half, seen.y() + seen.height(), seen.z() + half);
    }

    private static double secondsSince(long then, long now) {
        return then == 0L ? Double.POSITIVE_INFINITY : Math.max(0L, now - then) / 1.0e9;
    }

    public void clear(Player player) {
        if (player != null) samples.remove(player.getUniqueId());
    }

    private static final class Sample {
        final ClientSpeed client = new ClientSpeed();
        final double[] window = new double[3];
        long lastTick = Long.MIN_VALUE;
        Vector moved = new Vector();
        boolean onGround = true;
        /** Blocks per tick, up or down, of the last movement in the air. */
        double vertical;
        double landSpeed;
        long jumpNanos;
        long landNanos;
        final HitboxHistory history = new HitboxHistory();
    }
}
