package cn.sh1rocu.tacz.client;

import com.tacz.guns.client.bridge.FireVisualStore;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

/** 燃烧瓶和燃烧弹的固定场景（26.1.2 和 26.3 相同）：并排、白天夜里、开头、中间、快灭时、烧黑的地面、门口、火里、被烟灭掉。 */
final class TaczDevFireShots {
    /** @param gone at which tick a smoke puts out half of it, 0 if never */
    private record Blaze(boolean incendiary, double x, double z, int gone) {}

    private static List<Blaze> blazes = List.of();
    private static int ticks;

    private TaczDevFireShots() {}

    static void add(List<TaczDevUiShots.Shot> all, String only) {
        Blaze[] both = {new Blaze(false, -4.2, 0, 0), new Blaze(true, 4.2, 0, 0)};
        for (String time : new String[]{"day", "night"}) {
            for (int at : new int[]{7, 22, 60, 104}) scene(all, only, "blaze" + time + at, "open", time, 0, 1.62, -8.5, 0, 10, at, both);
            scene(all, only, "blazemolotov" + time, "open", time, 0, 1.62, -6, 0, 12, 60, new Blaze(false, 0, 0, 0));
            scene(all, only, "blazeincendiary" + time, "open", time, 0, 1.62, -6, 0, 12, 60, new Blaze(true, 0, 0, 0));
        }
        for (int at : new int[]{22, 60}) scene(all, only, "blazelow" + at, "open", "day", 0, 1.62, -8.5, 0, 10, at, both);
        // Flashes turned off in the options: four moments that look alike, apart from the slow tongues
        for (int at : new int[]{60, 63, 66, 69}) scene(all, only, "blazecalm" + at, "open", "night", 0, 1.62, -6, 0, 12, at, new Blaze(false, 0, 0, 0));
        // Neither hides the other wrongly; the last two with the improved transparency of the game.
        for (String fine : new String[]{"", "fine"}) {
            scene(all, only, "blazesmokefront" + fine, "open", "day", 0, 1.62, -8.5, 0, 6, 60, new Blaze(false, 0, -1, 0));
            scene(all, only, "blazesmokebehind" + fine, "open", "day", 0, 1.62, -8.5, 0, 6, 60, new Blaze(false, 3.5, 7, 0));
        }
        scene(all, only, "blazesmokethin", "open", "day", 0, 1.62, -8.5, 0, 6, 60, new Blaze(false, 1, 7, 0));
        // Between a near and a far smoke: nothing of it may be seen through the near one
        scene(all, only, "blazesmoketwo", "open", "day", 0, 1.62, -8.5, 0, 6, 60, new Blaze(false, 0, 7, 0));
        scene(all, only, "blazelast", "open", "day", 0, 1.62, -6, 0, 12, 133, new Blaze(false, 0, 0, 0));
        scene(all, only, "blazeblack", "open", "day", 0, 1.62, -8.5, 0, 10, 200, both);
        scene(all, only, "blazedoor", "door", "day", 0, 1.62, -8, 0, 8, 60, new Blaze(false, 0, -1.5, 0));
        scene(all, only, "blazecorridor", "corridor", "day", 0.5, 1.62, -7, 0, 12, 60, new Blaze(false, 0, 0, 0));
        scene(all, only, "blazein", "open", "day", 0, 1.62, -1, 0, 30, 60, new Blaze(false, 0, 0, 0));
        scene(all, only, "blazeabove", "open", "day", 0, 6, -5, 0, 48, 60, new Blaze(false, 0, 0, 0));
        scene(all, only, "blazefar", "open", "day", 0, 1.62, -15.5, 0, 0, 60, new Blaze(false, 0, 8, 0));
        scene(all, only, "blazesteam", "open", "day", 0, 1.62, -6, 0, 12, 60, new Blaze(false, 0, 0, 46));
    }

    private static void scene(List<TaczDevUiShots.Shot> all, String only, String name, String room, String time, double x, double y, double z, float yaw, float pitch, int at, Blaze... shown) {
        // The light and the blocks need a while, the fire begins after that.
        TaczDevUiShots.scene(all, only, name, client -> {
            com.tacz.guns.config.client.RenderConfig.CS2_EFFECTS_HIGH.set(!name.contains("low"));
            TaczDevSmokeShots.stage(client, room, time, x, y, z, yaw, pitch);
            FireVisualStore.clear();
            client.options.improvedTransparency().set(name.endsWith("fine"));
            client.options.hideLightningFlash().set(name.contains("calm"));
            if (name.startsWith("blazesmoke")) TaczDevSmokeShots.smoke(0, name.contains("front") ? 6 : 0, name.endsWith("thin") ? 345 : 100);
            if (name.endsWith("two")) TaczDevSmokeShots.smokes(0, 14, 100);
            blazes = List.of(shown);
            ticks = -40;
        }, 40 + at);
    }

    static void keep(Minecraft client, String shot) {
        if (!shot.startsWith("blaze")) {
            if (!blazes.isEmpty()) FireVisualStore.clear();
            blazes = List.of();
            return;
        }
        client.player.setDeltaMovement(Vec3.ZERO);
        ticks++;
        for (int b = 0; b < blazes.size(); b++) {
            Blaze blaze = blazes.get(b);
            UUID id = new UUID(9L, 40 + b);
            if (ticks == 0) begin(client, id, blaze.incendiary);
            java.util.Random random = new java.util.Random(11 + b);
            for (int i = 0; i < FireVisualStore.MAX_FLAMES; i++) {
                // One, five around it, ten around those, about as far apart as the server puts them.
                double way = i == 0 ? 0 : (i < 6 ? i * 1.2566 : i * 0.6283 + 0.3) + 0.35 * (random.nextDouble() - 0.5);
                double far = i == 0 ? 0 : (i < 6 ? 1.15 : blaze.incendiary ? 2.25 : 2.5) + 0.5 * (random.nextDouble() - 0.3);
                double atX = blaze.x + Math.cos(way) * far, atZ = blaze.z + Math.sin(way) * far;
                int when = blaze.incendiary ? i / 3 : i * 3;
                if (ticks == when && TaczDevSmokeShots.free(client.level, atX, atZ)) FireVisualStore.flame(id, i, (float) (TaczDevSmokeShots.at().x + atX), (float) TaczDevSmokeShots.at().y, (float) (TaczDevSmokeShots.at().z + atZ));
                if (blaze.gone > 0 && ticks == blaze.gone + i / 2 && i % 2 == 0) FireVisualStore.gone(id, i);
            }
        }
    }

    private static void begin(Minecraft client, UUID id, boolean incendiary) {
        FireVisualStore.start(id, client.level.dimension(), incendiary ? 5.5f : 7.0f, incendiary);
    }
}
