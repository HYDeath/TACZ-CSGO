package cn.yaoguang.csgoarena.service;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Whoever dies in a match stands up again in the match. Paper asks for the place with its event,
 * Folia does not: there the player went to their bed or to the spawn of the world first, saw that
 * place, lost all chunks of the map and used up a charge of their respawn anchor. So the bed is
 * lent out for that moment and given back right after it.
 */
public final class RespawnPlace implements Listener {
    /** Nobody has to have a bed. */
    private static final Object NO_BED = new Object();

    private final Logger log;
    private final Map<UUID, Object> beds = new ConcurrentHashMap<>();
    private volatile boolean works = folia();

    public RespawnPlace(Logger log) {
        this.log = log;
    }

    private static boolean folia() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return true;
        } catch (ClassNotFoundException paper) {
            return false;
        }
    }

    /** On the thread of the player, who is dead. {@link #back} has to follow as soon as they stand. */
    public void respawn(Player player, Location wanted) {
        Location place = works && wanted != null && wanted.getWorld() != null ? free(wanted) : null;
        if (place != null) {
            try {
                lend(player, place);
            } catch (ReflectiveOperationException | RuntimeException e) {
                works = false;
                back(player);
                log.log(Level.WARNING, "[Arena] The place of a respawn cannot be set on this server, the dead go through the spawn of the world", e);
            }
        }
        try {
            player.spigot().respawn();
        } catch (RuntimeException e) {
            back(player);
            throw e;
        }
    }

    private void lend(Player player, Location place) throws ReflectiveOperationException {
        Object handle = player.getClass().getMethod("getHandle").invoke(player);
        Field bed = bedOf(handle);
        Object level = place.getWorld().getClass().getMethod("getHandle").invoke(place.getWorld());
        Object dimension = level.getClass().getMethod("dimension").invoke(level);
        Object pos = Class.forName("net.minecraft.core.BlockPos", false, handle.getClass().getClassLoader())
                .getConstructor(int.class, int.class, int.class)
                .newInstance(place.getBlockX(), place.getBlockY(), place.getBlockZ());
        Constructor<?> config = bed.getType().getDeclaredConstructors()[0];
        config.setAccessible(true);
        Object data = null;
        for (var method : config.getParameterTypes()[0].getMethods()) {
            if (method.getName().equals("of") && method.getParameterCount() == 4) {
                data = method.invoke(null, dimension, pos, place.getYaw(), place.getPitch());
            }
        }
        if (data == null) throw new NoSuchMethodException("RespawnData.of");
        Object before = bed.get(handle);
        beds.putIfAbsent(player.getUniqueId(), before == null ? NO_BED : before);
        bed.set(handle, config.newInstance(data, true));
    }

    private static Field bedOf(Object handle) throws NoSuchFieldException {
        Field field = handle.getClass().getDeclaredField("respawnConfig");
        field.setAccessible(true);
        return field;
    }

    /** The own bed counts again. */
    public void back(Player player) {
        Object before = beds.remove(player.getUniqueId());
        if (before == null) return;
        try {
            Object handle = player.getClass().getMethod("getHandle").invoke(player);
            bedOf(handle).set(handle, before == NO_BED ? null : before);
        } catch (ReflectiveOperationException | RuntimeException e) {
            log.log(Level.SEVERE, "[Arena] The bed of " + player.getName() + " could not be given back", e);
        }
    }

    /** Before the player is saved. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        back(event.getPlayer());
    }

    public void allBack() {
        for (UUID id : beds.keySet()) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) back(player);
        }
    }

    /** The server takes no place inside of a block; on a slab or a carpet that is the block of the feet. */
    private static Location free(Location wanted) {
        if (!Bukkit.isOwnedByCurrentRegion(wanted)) return wanted;
        for (int up = 0; up <= 2; up++) {
            Block feet = wanted.getBlock().getRelative(0, up, 0);
            Block head = feet.getRelative(0, 1, 0);
            if (feet.isSolid() || feet.isLiquid() || head.isSolid() || head.isLiquid()) continue;
            Location place = wanted.clone();
            place.setY(feet.getY());
            return place;
        }
        return null;
    }
}
