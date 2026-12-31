package cn.sh1rocu.tacz.client;

import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.CsgoRadar;
import com.tacz.guns.csgo.client.CsgoRadarMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.player.RemotePlayer;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.zip.DeflaterOutputStream;

/** The radar and the names of teammates with a made-up map, for pictures and for measuring. No server. */
final class TaczDevRadar {
    /** The plan of the approved picture: x, z, wide, deep, and which floor. */
    private static final int[][] FLOORS = {{6, 44, 20, 14, 0}, {10, 30, 8, 16, 1}, {4, 8, 20, 22, 2}, {24, 14, 10, 8, 1}, {26, 46, 16, 8, 0}, {30, 20, 7, 28, 0},
            {37, 24, 12, 8, 1}, {42, 42, 18, 8, 0}, {48, 6, 14, 20, 3}, {46, 26, 8, 18, 1}, {34, 6, 16, 8, 2}, {54, 26, 6, 16, 2}, {18, 52, 8, 8, 0}};
    private static final int[][] BOXES = {{9, 12, 3, 3}, {17, 20, 3, 2}, {53, 11, 3, 3}, {57, 18, 2, 4}, {33, 30, 2, 2}, {12, 48, 3, 2}, {47, 45, 2, 2}, {40, 27, 2, 2}};
    private static final int EDGE = 66;
    /** Where the player stands on it. */
    private static final double X = 33.5;
    private static final double Z = 33.0;
    private static int version = 77;

    private static final List<RemotePlayer> BODIES = new ArrayList<>();

    private TaczDevRadar() {}

    static void map(Minecraft client) {
        version = 77;
        byte[] cells = new byte[EDGE * EDGE];
        for (int[] f : FLOORS) for (int z = f[1]; z < f[1] + f[3]; z++) for (int x = f[0]; x < f[0] + f[2]; x++) cells[z * EDGE + x] = (byte) (2 + 2 * f[4]);
        for (int[] b : BOXES) for (int z = b[1]; z < b[1] + b[3]; z++) for (int x = b[0]; x < b[0] + b[2]; x++) cells[z * EDGE + x] = 1;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int feet = client.player.blockPosition().getY();
        try (DataOutputStream out = new DataOutputStream(new DeflaterOutputStream(bytes))) {
            out.writeByte(1);
            out.writeInt((int) Math.floor(client.player.getX() - X));
            out.writeInt((int) Math.floor(client.player.getZ() - Z));
            out.writeShort(EDGE);
            out.writeShort(EDGE);
            out.writeByte(1);
            out.writeShort(Short.MIN_VALUE);
            out.writeShort(Short.MAX_VALUE);
            out.writeShort(feet);
            out.write(cells);
            out.writeByte(2);
            if (onSite) site(out, "A", client.player.getX(), feet, client.player.getZ());
            else site(out, "A", client.player.getX() + 54 - X, feet + 6, client.player.getZ() + 12.5 - Z);
            site(out, "B", client.player.getX() + 12.5 - X, feet + 4, client.player.getZ() + 20.5 - Z);
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
        CsgoRadarMap.receive(version, bytes.toByteArray());
    }

    private static final int MANY = 4;

    /** A map of the size of a real one: the small one again and again, on two floors, with the player in the middle of it. */
    static byte[] large(Minecraft client) {
        version = 78;
        int wide = MANY * EDGE;
        int deep = (MANY - 1) * EDGE;
        int feet = client.player.blockPosition().getY();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(new DeflaterOutputStream(bytes))) {
            out.writeByte(1);
            out.writeInt((int) Math.floor(client.player.getX() - X) - 2 * EDGE);
            out.writeInt((int) Math.floor(client.player.getZ() - Z) - EDGE);
            out.writeShort(wide);
            out.writeShort(deep);
            out.writeByte(2);
            for (int floor = 0; floor < 2; floor++) {
                byte[] cells = new byte[wide * deep];
                for (int[] f : FLOORS) for (int z = 0; z < deep; z++) for (int x = 0; x < wide; x++) {
                    int inX = x % EDGE, inZ = z % EDGE;
                    if (floor == 1 && (x / EDGE + z / EDGE) % 2 == 0) continue;
                    if (inX >= f[0] && inX < f[0] + f[2] && inZ >= f[1] && inZ < f[1] + f[3] || inX >= 28 && inX < 34 || inZ >= 30 && inZ < 35) cells[z * wide + x] = (byte) (2 + 2 * f[4]);
                }
                out.writeShort(floor == 0 ? Short.MIN_VALUE : feet + 6);
                out.writeShort(floor == 0 ? feet + 6 : Short.MAX_VALUE);
                out.writeShort(floor == 0 ? feet : feet + 9);
                out.write(cells);
            }
            out.writeByte(2);
            site(out, "A", client.player.getX() + 54 - X + EDGE, feet, client.player.getZ() + 12.5 - Z);
            site(out, "B", client.player.getX() + 12.5 - X - EDGE, feet, client.player.getZ() + 20.5 - Z);
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
        CsgoRadarMap.receive(version, bytes.toByteArray());
        return bytes.toByteArray();
    }

    /** The page of a map for admins, with a picture or with the reason why there is none. */
    static void page(Minecraft client, boolean fine) {
        try {
            var made = com.tacz.guns.csgo.client.CsgoMapRadarScreen.class.getDeclaredConstructor(String.class);
            made.setAccessible(true);
            com.tacz.guns.client.compat.TaczClientAccess.setScreen(client, made.newInstance("de_example"));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
        byte[] packed = large(client);
        var known = new com.tacz.guns.csgo.client.CsgoMapRadarScreen.Known(MANY * EDGE, (MANY - 1) * EDGE, 58, 96, packed.length, 78);
        com.tacz.guns.csgo.client.CsgoMapRadarScreen.receive(new com.tacz.guns.csgo.client.CsgoMapRadarScreen.News("de_example", false,
                fine ? "" : "地图太大：有方块的部分是 1200 × 900 × 380 格。请把范围改小。", fine ? 4260 : 0, 75, fine ? known : null), fine ? packed : null);
    }

    /** The player stands where the C4 can be planted. */
    static boolean onSite;

    private static void site(DataOutputStream out, String name, double x, double y, double z) throws IOException {
        out.writeByte(1);
        out.writeByte(name.charAt(0));
        for (double value : new double[]{x, y, z, 6.0}) out.writeFloat((float) value);
    }

    private static CsgoRadar.Place on(Minecraft client, double x, double z) {
        return new CsgoRadar.Place(client.player.getX() + x - X, client.player.getY(), client.player.getZ() + z - Z);
    }

    /** @param friends with the player themselves, at most ten */
    static void people(Minecraft client, int friends, boolean dead, boolean planted) { people(client, friends, dead, planted, true); }

    static void people(Minecraft client, int friends, boolean dead, boolean planted, boolean names) {
        double[][] places = {{X, Z, client.player.getYRot()}, {31.5, 41, 10}, {14, 38, 0}, {39.5, 28, 80}, {55, 34, 200}, {20, 12, 45}, {44, 46, 90}, {28, 17, 270}, {8, 55, 180}, {57, 9, 120}};
        List<CsgoRadar.Friend> all = new ArrayList<>();
        for (int i = 0; i < friends; i++) {
            UUID id = TaczDevUiShots.id(client, i);
            RemotePlayer body = BODIES.stream().filter(someone -> someone.getUUID().equals(id)).findFirst().orElse(null);
            CsgoRadar.Place place = body == null ? on(client, places[i][0], places[i][1]) : new CsgoRadar.Place(body.getX(), body.getY(), body.getZ());
            all.add(new CsgoRadar.Friend(id, 0, i % 5, i == 2, place, (float) places[i][2]));
        }
        List<CsgoRadar.Enemy> enemies = List.of(new CsgoRadar.Enemy(1, 0, on(client, 35, 22)), new CsgoRadar.Enemy(2, 5, on(client, 44, 18)), new CsgoRadar.Enemy(3, 0, on(client, 60, 60)));
        CsgoRadar.apply(new CsgoRadar.State(true, names, version, all, enemies, planted, on(client, 28, 50)));
        // Whoever has died is missing in the next message.
        if (dead) CsgoRadar.apply(new CsgoRadar.State(true, names, version, all.subList(0, friends - 2), enemies, planted, on(client, 28, 50)));
    }

    /** Two teammates stand in front of the player, a third one behind a wall. */
    static void bodies(Minecraft client) {
        if (!BODIES.isEmpty()) return;
        double yaw = Math.toRadians(client.player.getYRot());
        double[][] places = {{3.0, 9.0}, {-4.0, 13.0}, {0.4, 22.0}};
        for (int i = 0; i < places.length; i++) {
            UUID id = TaczDevUiShots.id(client, i + 1);
            RemotePlayer body = new RemotePlayer(client.level, new com.mojang.authlib.GameProfile(id, TaczDevUiShots.NAMES[i + 1]));
            body.setId(1_910_000 + i);
            double x = client.player.getX() - places[i][0] * Math.cos(yaw) - places[i][1] * Math.sin(yaw);
            double z = client.player.getZ() - places[i][0] * Math.sin(yaw) + places[i][1] * Math.cos(yaw);
            body.snapTo(x, client.player.getY(), z, client.player.getYRot() + 150.0f, 0.0f);
            client.level.addEntity(body);
            BODIES.add(body);
        }
    }

    static void noBodies(Minecraft client) {
        for (RemotePlayer body : BODIES) client.level.removeEntity(body.getId(), net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
        BODIES.clear();
    }

    static void settings(RenderConfig.Cs2Radar mode, boolean right, double size) {
        RenderConfig.CS2_RADAR.set(mode);
        RenderConfig.CS2_RADAR_RIGHT.set(right);
        RenderConfig.CS2_RADAR_SIZE.set(size);
    }

    /** What the game itself can write into the corner without F3. */
    static void coordinates(Minecraft client, boolean shown) {
        DebugScreenEntryStatus status = shown ? DebugScreenEntryStatus.ALWAYS_ON : DebugScreenEntryStatus.IN_OVERLAY;
        client.debugEntries.setStatus(DebugScreenEntries.FPS, status);
        client.debugEntries.setStatus(DebugScreenEntries.PLAYER_POSITION, status);
    }
}
