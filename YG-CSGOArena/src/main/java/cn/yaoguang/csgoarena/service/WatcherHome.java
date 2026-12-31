package cn.yaoguang.csgoarena.service;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.util.Locale;
import java.util.Optional;

/**
 * Where somebody who only watches a match came from. It is kept in the player's
 * own data, so a quit or a crash never leaves them in spectator mode for good.
 */
public final class WatcherHome {
    private static final NamespacedKey KEY = new NamespacedKey("ygcsgo", "watcher_home");

    record Home(String world, double x, double y, double z, float yaw, float pitch, String gameMode) {
        String encode() {
            return String.join(";", world, Double.toString(x), Double.toString(y), Double.toString(z),
                    Float.toString(yaw), Float.toString(pitch), gameMode);
        }

        static Optional<Home> decode(String text) {
            String[] parts = text == null ? new String[0] : text.split(";");
            if (parts.length != 7) return Optional.empty();
            try {
                return Optional.of(new Home(parts[0], Double.parseDouble(parts[1]), Double.parseDouble(parts[2]),
                        Double.parseDouble(parts[3]), Float.parseFloat(parts[4]), Float.parseFloat(parts[5]), parts[6]));
            } catch (NumberFormatException e) {
                return Optional.empty();
            }
        }
    }

    private WatcherHome() {}

    /** Call on the player's thread before the switch to spectator mode. */
    public static void remember(Player player) {
        if (player.getGameMode() == GameMode.SPECTATOR
                || player.getPersistentDataContainer().has(KEY, PersistentDataType.STRING)) return;
        Location at = player.getLocation();
        player.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, new Home(at.getWorld().getName(),
                at.getX(), at.getY(), at.getZ(), at.getYaw(), at.getPitch(), player.getGameMode().name()).encode());
    }

    public static void forget(Player player) {
        player.getPersistentDataContainer().remove(KEY);
    }

    /** Sends a watcher back whose match is gone. Does nothing for everybody else. */
    public static boolean restore(Player player) {
        String text = player.getPersistentDataContainer().get(KEY, PersistentDataType.STRING);
        if (text == null) return false;
        forget(player);
        // Somebody who fought first and watched later still has the match's health and size.
        if (ArenaHealthScale.entered(player)) {
            ArenaHealthScale.exit(player);
            ArenaBodyScale.exit(player);
        }
        Optional<Home> home = Home.decode(text);
        player.setGameMode(home.map(h -> mode(h.gameMode())).orElse(GameMode.SURVIVAL));
        home.ifPresent(h -> {
            World world = Bukkit.getWorld(h.world());
            if (world != null) player.teleportAsync(new Location(world, h.x(), h.y(), h.z(), h.yaw(), h.pitch()));
        });
        return true;
    }

    private static GameMode mode(String name) {
        try {
            GameMode mode = GameMode.valueOf(name.toUpperCase(Locale.ROOT));
            return mode == GameMode.SPECTATOR ? GameMode.SURVIVAL : mode;
        } catch (IllegalArgumentException e) {
            return GameMode.SURVIVAL;
        }
    }
}
