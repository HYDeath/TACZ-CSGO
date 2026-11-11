package cn.yaoguang.taczbridge.objective;

import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;

/** Namespaced CS2 C4 / round-end events registered by the TACZ client pack. */
public final class C4Sounds {
    public static final String PLANT = "tacz:csgo.c4_plant";
    public static final String FUSE = "tacz:csgo.c4_fuse";
    public static final String DEFUSE = "tacz:csgo.c4_defuse";
    public static final String T_WIN = "tacz:csgo.terrorists_win";
    public static final String CT_WIN = "tacz:csgo.counter_terrorists_win";

    /** Others at this distance and beyond do not hear plant/defuse. */
    public static final double LOCAL_ACTION_SILENT_BLOCKS = 16.0;
    /** Linear fade 1 - d/14 for listeners closer than this; at 14 blocks volume is 0. */
    public static final double LOCAL_ACTION_FADE_BLOCKS = 14.0;
    /**
     * Vanilla hear distance is {@code 16 * volume}. Fuse used to play at volume 8 (128 blocks).
     * Cut 20 blocks so the drip does not cover the whole map.
     */
    public static final double FUSE_RANGE_BLOCKS = 108.0;
    public static final float FUSE_VOLUME = (float) (FUSE_RANGE_BLOCKS / 16.0);

    private C4Sounds() {
    }

    /**
     * Plant/defuse volume: actor always 1.0; others {@code d >= 16} silent,
     * {@code d < 14} linear {@code 1 - d/14} (near 14 almost silent).
     */
    public static float localActionVolume(double distanceBlocks, boolean actor) {
        if (actor) return 1.0f;
        if (Double.isNaN(distanceBlocks) || distanceBlocks >= LOCAL_ACTION_SILENT_BLOCKS) return 0.0f;
        if (distanceBlocks >= LOCAL_ACTION_FADE_BLOCKS) return 0.0f;
        return (float) Math.max(0.0, 1.0 - distanceBlocks / LOCAL_ACTION_FADE_BLOCKS);
    }

    public static boolean hearFuse(double distanceBlocks) {
        return Double.isFinite(distanceBlocks) && distanceBlocks >= 0.0 && distanceBlocks <= FUSE_RANGE_BLOCKS;
    }

    /** Plays the planted C4 drip within {@link #FUSE_RANGE_BLOCKS}. */
    public static void playFuse(Player listener, Location at) {
        if (listener == null || !listener.isOnline() || at == null) return;
        if (!hearFuse(distanceBlocks(listener, at))) return;
        play(listener, at, FUSE, FUSE_VOLUME);
    }

    /** Plays PLANT/DEFUSE with the 7-block fade. FUSE must not use this. */
    public static void playLocalAction(Player listener, Location at, String key, Player actor) {
        if (listener == null || !listener.isOnline() || at == null || key == null || key.isBlank()) return;
        boolean self = actor != null && listener.getUniqueId().equals(actor.getUniqueId());
        float volume = localActionVolume(distanceBlocks(listener, at), self);
        if (volume <= 0f) return;
        play(listener, at, key, volume);
    }

    private static double distanceBlocks(Player listener, Location at) {
        Location ear = listener.getLocation();
        if (ear.getWorld() == null || at.getWorld() == null || !ear.getWorld().equals(at.getWorld())) {
            return Double.POSITIVE_INFINITY;
        }
        return ear.distance(at);
    }

    public static void play(Player player, Location at, String key, float volume) {
        if (player == null || !player.isOnline() || at == null || key == null || key.isBlank()) return;
        player.playSound(at, key, SoundCategory.MASTER, volume, 1.0f);
    }

    public static void stop(Player player, String key) {
        if (player == null || !player.isOnline() || key == null || key.isBlank()) return;
        player.stopSound(key, SoundCategory.MASTER);
    }
}
