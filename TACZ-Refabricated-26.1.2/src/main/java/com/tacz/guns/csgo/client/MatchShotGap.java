package com.tacz.guns.csgo.client;

import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.bridge.GunNumbersClient;
import com.tacz.guns.client.gameplay.LocalPlayerDataHolder;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * On a server with the plugin every gun keeps the time of its next shot, however often it is put away and drawn again, in
 * a match and outside of one. The server counts the same way; without this an AWP drawn again would flash and bang here
 * while the server throws the shot away. A gun is one item: two of a kind each have their own time.
 */
public final class MatchShotGap {
    private static final int MOST = 64;
    private static final Map<String, Long> NEXT = new ConcurrentHashMap<>();

    private MatchShotGap() {}

    /** @param nextMillis from when on this gun can fire again */
    public static void fired(ItemStack gun, long nowMillis, long nextMillis) {
        if (!counted()) return;
        note(key(gun), nowMillis, nextMillis);
    }

    /** @return milliseconds until this gun can fire again, 0 where the server does not count like that */
    public static long left(ItemStack gun, long nowMillis) {
        return counted() ? left(key(gun), nowMillis) : 0L;
    }

    /** Another server, other guns. */
    public static void clear() {
        NEXT.clear();
    }

    private static boolean counted() {
        return CsgoNametagHider.matchActive() || GunNumbersClient.heard();
    }

    static void note(String gun, long nowMillis, long nextMillis) {
        if (gun == null) return;
        if (NEXT.size() >= MOST) NEXT.values().removeIf(next -> next <= nowMillis);
        NEXT.put(gun, nextMillis);
    }

    static long left(String gun, long nowMillis) {
        Long next = gun == null ? null : NEXT.get(gun);
        return next == null ? 0L : Math.max(0L, next - nowMillis);
    }

    private static String key(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        if (gun == null) return null;
        String instance = LocalPlayerDataHolder.readGunInstanceId(stack);
        return instance == null || instance.isBlank() ? gun.getGunId(stack).toString() : instance;
    }
}
