package cn.yaoguang.taczbridge.movement;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.util.Vector;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * The server does not know how fast a player walks. After any damage it tells his client the speed it has, which is none,
 * and whoever ran or jumped stood still for a moment. CS2 only slows him, see {@link HitSlowdown}: in a match the client
 * does not get that message. A push by a map or another plugin still arrives.
 */
public final class HitMomentum implements Listener {
    /** The server says it in the same tick or the next one. */
    private static final long SOON_NANOS = 500_000_000L;
    /** Blocks a tick; between the damage and the message the server may take a little off its own number. */
    private static final double SAME = 0.15;
    /** Name of the flag in 26.3 and before. */
    private static final List<String> FLAGS = List.of("syncVelocity", "hurtMarked");

    private record Hurt(Vector speed, long at) {}

    private final Predicate<Player> plays;
    private final Map<UUID, Hurt> hurt = new ConcurrentHashMap<>();
    private volatile Field flag;

    public HitMomentum(Predicate<Player> plays) { this.plays = plays; }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player) || !plays.test(player)) return;
        try {
            // Somebody pushes him already, and that has to arrive
            Object handle = handle(player);
            if (flag(handle).getBoolean(handle)) return;
        } catch (ReflectiveOperationException unknown) {
            return;
        }
        hurt.put(player.getUniqueId(), new Hurt(player.getVelocity(), System.nanoTime()));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onVelocity(PlayerVelocityEvent event) {
        Hurt before = hurt.remove(event.getPlayer().getUniqueId());
        if (before == null || System.nanoTime() - before.at() > SOON_NANOS || !same(before.speed(), event.getVelocity())) return;
        try {
            // The server only leaves out a cancelled message, and asks again in the next tick, until the flag is gone
            Object handle = handle(event.getPlayer());
            flag(handle).setBoolean(handle, false);
            event.setCancelled(true);
        } catch (ReflectiveOperationException unknown) {
            // Then the message goes out as always
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) { hurt.remove(event.getPlayer().getUniqueId()); }

    /** Nobody has pushed him since the damage. */
    static boolean same(Vector before, Vector now) { return before.distanceSquared(now) < SAME * SAME; }

    private static Object handle(Player player) throws ReflectiveOperationException {
        return player.getClass().getMethod("getHandle").invoke(player);
    }

    private Field flag(Object handle) throws ReflectiveOperationException {
        Field known = flag;
        return known != null ? known : (flag = find(handle.getClass()));
    }

    static Field find(Class<?> type) throws NoSuchFieldException {
        for (String name : FLAGS) {
            try {
                return type.getField(name);
            } catch (NoSuchFieldException other) {
                // The next name
            }
        }
        throw new NoSuchFieldException(FLAGS + " of " + type.getName());
    }
}
