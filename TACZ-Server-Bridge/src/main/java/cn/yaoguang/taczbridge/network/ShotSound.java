package cn.yaoguang.taczbridge.network;

import cn.yaoguang.taczbridge.cs2data.Cs2WeaponDefinition;
import cn.yaoguang.taczbridge.item.ProxyItemReader;
import cn.yaoguang.taczbridge.item.Silencer;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Who hears a shot. In a match everybody on the map does, quieter with the distance, but for guns with a silencer.
 * Valve's files say nothing about how far a shot carries: all distances are ours.
 */
public final class ShotSound {
    public static final String PLAIN = "shoot_3p";
    /** Outside of matches; 128 made a shot in the next house sound close. */
    public static final double RANGE = 64.0;
    /** Longer than any map we know. */
    static final double MATCH_RANGE = 160.0;
    static final double SILENCED_RANGE = 32.0;

    private ShotSound() {}

    /**
     * @param sound which one of the gun; clients that do not know all of them get the plain one
     * @param range in blocks
     */
    public record Shot(String sound, double range) {}

    /** @param weapon null for a gun CS2 does not have */
    public static Shot inMatch(@Nullable Cs2WeaponDefinition weapon, @Nullable ProxyItemReader.ProxyState gun) {
        if (Silencer.on(weapon, gun)) return new Shot("silence_3p", SILENCED_RANGE);
        return new Shot(weapon != null && weapon.usesSecondaryWhenSilenced() ? "unsilenced_3p" : PLAIN, MATCH_RANGE);
    }

    /** Players of a match may stand in regions of other threads, where a search for entities does not reach. */
    public static Collection<? extends Entity> listeners(Location at, double range, @Nullable Player except) {
        if (range <= 0.0) return List.of();
        List<Player> all = new ArrayList<>();
        for (Player player : at.getWorld().getPlayers()) {
            if (player.equals(except)) continue;
            Location there = player.getLocation();
            if (at.getWorld().equals(there.getWorld()) && there.distanceSquared(at) <= range * range) all.add(player);
        }
        return all;
    }
}
