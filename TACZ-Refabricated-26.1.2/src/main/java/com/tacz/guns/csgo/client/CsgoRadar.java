package com.tacz.guns.csgo.client;

import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Line;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What the server tells about the own side: where everybody is, which enemies it sees, and the C4. It comes ten
 * times a second at most, so every place moves from the last one to the new one in between.
 */
public final class CsgoRadar {
    public record Place(double x, double y, double z) {}

    /** @param side 0 for the terrorists, 1 for the counter-terrorists */
    public record Friend(UUID id, int side, int color, boolean bomb, Place place, float yaw) {}

    /** @param age 0 while somebody of the side sees them; then quarters of a second since that, from 1 on */
    public record Enemy(int key, int age, Place place) {}

    /**
     * @param radar whether the room plays with a radar, {@code names} with names over the heads of teammates
     * @param doors whether the doors of the map can be opened
     * @param plan  which floor plan belongs to the map, 0 while there is none
     * @param bomb  the C4 on the ground, or null when the side does not know of any
     */
    public record State(boolean radar, boolean names, boolean doors, int plan, List<Friend> friends, List<Enemy> enemies, boolean planted, Place bomb) {
        public State(boolean radar, boolean names, int plan, List<Friend> friends, List<Enemy> enemies, boolean planted, Place bomb) {
            this(radar, names, false, plan, friends, enemies, planted, bomb);
        }
    }

    /** The five colours of a side, as in the picture that was chosen for the radar. */
    static final int[] COLORS = {0xFFECC86F, 0xFFA27BE0, 0xFF62B7E8, 0xFF66C07A, 0xFFEF9A4D};
    /** The server sends every two ticks. */
    private static final long STEP_MILLIS = 100L;
    /** Farther than this in one step nobody walks. */
    private static final double JUMP = 6.0;
    private static final long CROSS_MILLIS = 5_000L;

    /** Something that moves between two messages. */
    static class Mover {
        private Place from;
        private Place to;
        private long since;

        final void move(Place place, long now) {
            boolean far = to == null || Math.hypot(place.x - to.x, place.z - to.z) > JUMP || Math.abs(place.y - to.y) > JUMP;
            from = far ? place : at(now);
            to = place;
            since = now;
        }

        final Place at(long now) {
            double part = Math.clamp((now - since) / (double) STEP_MILLIS, 0.0, 1.0);
            return part >= 1.0 ? to : new Place(from.x + part * (to.x - from.x), from.y + part * (to.y - from.y), from.z + part * (to.z - from.z));
        }
    }

    static final class Mate extends Mover {
        final UUID id;
        final Line name = new Line();
        int side;
        int color;
        boolean bomb;
        float yaw;
        /** Whether nothing stands between the eyes and them, see {@link CsgoMateNames}. */
        boolean clear;

        Mate(UUID id) { this.id = id; }
    }

    static final class Seen extends Mover {
        int age;
    }

    /** Where a teammate has died. */
    record Cross(Place place, int color, long since) {
        float strength(long now) { return Math.clamp(2.0f - 2.0f * (now - since) / CROSS_MILLIS, 0.0f, 1.0f); }
    }

    private static State state;
    private static final Map<UUID, Mate> MATES = new HashMap<>();
    private static final Map<Integer, Seen> ENEMIES = new HashMap<>();
    private static final List<Cross> CROSSES = new ArrayList<>();
    private static int round;

    private CsgoRadar() {}

    public static void apply(State now) { apply(now, System.currentTimeMillis()); }

    static void apply(State told, long now) {
        if (round != CsgoMatchHudState.roundNumber()) {
            round = CsgoMatchHudState.roundNumber();
            CROSSES.clear();
        }
        state = told;
        if (told == null) {
            MATES.clear();
            ENEMIES.clear();
            return;
        }
        for (Iterator<Mate> all = MATES.values().iterator(); all.hasNext(); ) {
            Mate mate = all.next();
            if (told.friends.stream().anyMatch(friend -> friend.id.equals(mate.id))) continue;
            // Somebody who leaves the match dies as well, as far as the others can tell.
            CROSSES.add(new Cross(mate.at(now), mate.color, now));
            all.remove();
        }
        for (Friend friend : told.friends) {
            Mate mate = MATES.computeIfAbsent(friend.id, Mate::new);
            mate.side = friend.side;
            mate.color = COLORS[Math.floorMod(friend.color, COLORS.length)];
            mate.bomb = friend.bomb;
            mate.yaw = friend.yaw;
            mate.move(friend.place, now);
        }
        ENEMIES.keySet().removeIf(key -> told.enemies.stream().noneMatch(enemy -> enemy.key == key));
        for (Enemy enemy : told.enemies) {
            Seen seen = ENEMIES.computeIfAbsent(enemy.key, key -> new Seen());
            seen.age = enemy.age;
            seen.move(enemy.place, now);
        }
        CROSSES.removeIf(cross -> cross.strength(now) <= 0.0f);
    }

    /** The match is over, or the server was left. */
    public static void clear() {
        apply(null);
        CROSSES.clear();
    }

    static State state() { return state; }

    /** Whether the player stands where the C4 can be planted, also in a room without a radar. */
    public static boolean inSite(net.minecraft.client.player.LocalPlayer player) {
        com.tacz.guns.csgo.client.hud.RadarPlan plan = state == null ? null : CsgoRadarMap.plan(state.plan);
        return plan != null && plan.plantable(player.getX(), player.getY(), player.getZ());
    }

    static Map<UUID, Mate> mates() { return MATES; }

    static Map<Integer, Seen> enemies() { return ENEMIES; }

    static List<Cross> crosses() { return CROSSES; }

    /** Whether the radar of the match is drawn. A server without one leaves the player's own minimap alone. */
    static boolean shown() {
        return state != null && state.radar && RenderConfig.CS2_RADAR.get() == RenderConfig.Cs2Radar.CS2;
    }

    /**
     * Whether a minimap of another mod is not drawn now. Its settings stay as they are, so it is back by itself
     * as soon as the match is over.
     */
    public static boolean hidesMinimap() {
        if (!CsgoNametagHider.matchActive()) return false;
        // The room plays without a radar, and then with none.
        if (state != null && !state.radar) return true;
        return RenderConfig.CS2_RADAR.get() == RenderConfig.Cs2Radar.NONE || shown();
    }

    /** What the server knows about the minimap; null outside of a match. */
    private static Boolean told;

    /** Once per tick. */
    public static void tellMinimap(net.minecraft.client.Minecraft client) {
        if (client.player == null || !MatchHud.active()) {
            told = null;
            return;
        }
        boolean off = hidesMinimap();
        if (told != null && told == off || !net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.canSend(com.tacz.guns.network.message.ClientMessageCsgoMinimap.TYPE.payloadType())) return;
        told = off;
        com.tacz.guns.network.NetworkHandler.sendToServer(new com.tacz.guns.network.message.ClientMessageCsgoMinimap(off));
    }

    /** The colour of a player of the own side; everybody else has the one of their side. */
    static int colorOf(UUID id, int side) {
        Mate mate = MATES.get(id);
        return mate == null || watchesOnly() ? HudStyle.SIDE[side] : mate.color;
    }

    /** Whoever plays for nobody gets both sides, and tells them apart by the colours of the sides. */
    static boolean watchesOnly() {
        var self = net.minecraft.client.Minecraft.getInstance().player;
        return self != null && CsgoMatchHudState.sideOf(self.getUUID()) == 2;
    }

    static int color(Mate mate) { return watchesOnly() ? HudStyle.SIDE[mate.side] : mate.color; }
}
