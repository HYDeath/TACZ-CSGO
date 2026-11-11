package cn.yaoguang.taczbridge.listener;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.ballistics.HipFireInaccuracy;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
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
        sample.onGround = player.isOnGround();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        samples.remove(event.getPlayer().getUniqueId());
    }

    public double peakHorizontal(Player player) {
        if (player == null) return 0.0;
        Sample sample = samples.get(player.getUniqueId());
        if (sample == null || player.getWorld().getGameTime() - sample.lastTick > STALE_TICKS) {
            Vector velocity = player.getVelocity();
            return Math.hypot(velocity.getX(), velocity.getZ());
        }
        return HipFireInaccuracy.peak(sample.window);
    }

    public boolean onGround(Player player) {
        if (player == null) return true;
        Sample sample = samples.get(player.getUniqueId());
        if (sample == null || player.getWorld().getGameTime() - sample.lastTick > STALE_TICKS) {
            return player.isOnGround();
        }
        return sample.onGround;
    }

    public void clear(Player player) {
        if (player != null) samples.remove(player.getUniqueId());
    }

    private static final class Sample {
        final double[] window = new double[3];
        long lastTick = Long.MIN_VALUE;
        boolean onGround = true;
    }
}
