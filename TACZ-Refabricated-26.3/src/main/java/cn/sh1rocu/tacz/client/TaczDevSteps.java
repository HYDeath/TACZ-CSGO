package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.csgo.client.CsgoWalkKey;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * Footsteps in the match of {@link TaczDevRange}: the host runs, walks, crouches and jumps, on several grounds, near, far
 * and behind a wall; the other one says what of it his client plays and how loud. Nobody listens with ears here.
 */
final class TaczDevSteps {
    private static final String HOST = "TaczSelfCheck";
    private static final String ENEMY = "TaczBot";

    /** @param block the ground of the way, a full block or a thin layer, or none; @param sound of that ground; @param least and most how many steps the other one hears */
    private record Way(String name, String block, double from, double z, int yaw, double height, double listenX, double listenZ, long millis, String keys, String sound, int least, int most) {}

    private static final List<Way> WAYS = List.of(
            new Way("near", "", -5.5, -12.0, -90, 0.0, 0.5, -4.0, 1_600L, "", "", 3, 6),
            new Way("wall", "", -5.5, -12.0, -90, 0.0, 0.5, -4.0, 1_600L, "", "", 3, 6),
            new Way("far", "", -13.0, -8.0, -90, 0.0, 13.0, 13.0, 1_600L, "", "", 3, 6),
            new Way("too-far", "", -13.4, -13.4, -90, 0.0, 13.4, 13.4, 550L, "", "", 0, 0),
            new Way("walking", "", -5.5, -12.0, -90, 0.0, 0.5, -4.0, 1_600L, "walk", "", 0, 0),
            new Way("crouching", "", -5.5, -12.0, -90, 0.0, 0.5, -4.0, 1_600L, "crouch", "", 0, 0),
            new Way("wooden-stairs", "oak_stairs[half=top]", -5.5, -12.0, -90, 1.0, 0.5, -4.0, 1_400L, "", "wood", 3, 6),
            new Way("carpet", "red_carpet", -5.5, -12.0, -90, 0.0625, 0.5, -4.0, 1_400L, "", "grass", 3, 6),
            new Way("snow", "snow", -5.5, -12.0, -90, 0.0, 0.5, -4.0, 1_400L, "", "sand", 3, 6),
            new Way("glass", "glass", -5.5, -12.0, -90, 1.0, 0.5, -4.0, 1_400L, "", "stone", 3, 6),
            new Way("iron", "iron_block", -5.5, -12.0, -90, 1.0, 0.5, -4.0, 1_400L, "", "metal", 3, 6),
            new Way("onto-a-block", "", -5.5, -12.0, -90, 0.0, 0.5, -4.0, 1_600L, "jump", "", 1, 9));

    private record Heard(String id, double x, double y, double z, float volume, double gain) {}

    private static final List<Heard> SOUNDS = java.util.Collections.synchronizedList(new ArrayList<>());
    private static boolean listening;
    private static float nearVolume;

    private TaczDevSteps() {}

    private static void step(List<Step> steps, long delay, Consumer<Minecraft> action) { steps.add(new Step(delay, action)); }

    /** Waits, but never ends the script. */
    private static void upTo(List<Step> steps, long most, Predicate<Minecraft> gate) {
        long[] until = {0L};
        step(steps, 0L, client -> until[0] = System.currentTimeMillis() + most);
        steps.add(new Step(0L, client -> { }, "steps-wait", client -> gate.test(client) || System.currentTimeMillis() > until[0], most + 60_000L, null));
    }

    private static void tp(String who, double x, double y, double z, int yaw) {
        consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.4f %.2f %d 0", who, baseX + x, baseY + y, baseZ + z, yaw));
    }

    private static boolean at(Player who, double x, double z) { return who != null && Math.hypot(who.getX() - baseX - x, who.getZ() - baseZ - z) < 0.6; }

    private static void row(int x0, int x1, int z, int high, String block) {
        consoleNow(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:%s", baseX + x0, baseY, baseZ + z, baseX + x1, baseY + high - 1, baseZ + z, block));
    }

    static void host(List<Step> steps) {
        for (String who : new String[]{HOST, ENEMY}) step(steps, 200L, client -> consoleNow("maptest dummy " + who));
        for (Way way : WAYS) {
            step(steps, 100L, client -> {
                arenaSelect(client, 2);
                if (!way.block().isEmpty()) row(-7, 7, -12, 1, way.block());
                if (way.name().equals("wall")) row(-9, 9, -8, 4, "stone");
                if (way.name().equals("onto-a-block")) row(0, 7, -12, 1, "stone");
            });
            step(steps, 700L, client -> { tp(HOST, way.from(), way.height(), way.z(), way.yaw()); tp(ENEMY, way.listenX(), 0.0, way.listenZ(), 180); });
            upTo(steps, 9_000L, client -> at(client.player, way.from(), way.z()) && client.level.players().stream().anyMatch(one -> one.getScoreboardName().equals(ENEMY) && at(one, way.listenX(), way.listenZ())));
            step(steps, 900L, client -> tell("steps-go-" + way.name(), "yes"));
            upTo(steps, 9_000L, client -> !told("steps-ready-" + way.name()).isEmpty());
            step(steps, 100L, client -> {
                client.player.setYRot(way.yaw());
                client.options.keyUp.setDown(true);
                client.options.keyShift.setDown(way.keys().equals("crouch"));
                client.options.keyJump.setDown(way.keys().equals("jump"));
                CsgoWalkKey.WALK_KEY.setDown(way.keys().equals("walk"));
            });
            step(steps, way.millis(), client -> {
                client.options.keyUp.setDown(false);
                client.options.keyJump.setDown(false);
                log("steps " + way.name() + " ended " + String.format(Locale.ROOT, "%.1f %.2f %.1f", client.player.getX() - baseX, client.player.getY() - baseY, client.player.getZ() - baseZ));
            });
            step(steps, 700L, client -> {
                client.options.keyShift.setDown(false);
                CsgoWalkKey.WALK_KEY.setDown(false);
                tell("steps-done-" + way.name(), "yes");
            });
            upTo(steps, 9_000L, client -> !told("steps-said-" + way.name()).isEmpty());
            step(steps, 0L, client -> {
                if (!way.block().isEmpty() || way.name().equals("onto-a-block")) row(-7, 7, -12, 1, "air");
                if (way.name().equals("wall")) row(-9, 9, -8, 4, "air");
            });
        }
        for (String who : new String[]{HOST, ENEMY}) step(steps, 200L, client -> consoleNow("maptest dummy " + who + " off"));
    }

    static void other(List<Step> steps) {
        for (Way way : WAYS) {
            upTo(steps, 60_000L, client -> !told("steps-go-" + way.name()).isEmpty());
            step(steps, 0L, client -> {
                if (!listening) {
                    listening = true;
                    client.getSoundManager().addListener((sound, events, range) -> {
                        String id = sound.getIdentifier().toString();
                        if (!id.startsWith("tacz:csgo.footstep")) return;
                        var ear = Minecraft.getInstance().gameRenderer.mainCamera().position();
                        double distance = Math.sqrt(ear.distanceToSqr(sound.getX(), sound.getY(), sound.getZ()));
                        SOUNDS.add(new Heard(id.substring(id.lastIndexOf('_') + 1), sound.getX() - baseX, sound.getY() - baseY, sound.getZ() - baseZ, sound.getVolume(), sound.getVolume() * Math.max(0.0, 1.0 - distance / range)));
                    });
                }
                SOUNDS.clear();
                tell("steps-ready-" + way.name(), "yes");
            });
            upTo(steps, 20_000L, client -> !told("steps-done-" + way.name()).isEmpty());
            step(steps, 0L, client -> {
                List<Heard> heard = List.copyOf(SOUNDS);
                StringBuilder what = new StringBuilder(heard.size() + " heard");
                for (Heard one : heard) what.append(String.format(Locale.ROOT, "; %s at %.1f %.2f %.1f volume %.2f gain %.2f", one.id(), one.x(), one.y(), one.z(), one.volume(), one.gain()));
                List<Heard> audible = heard.stream().filter(one -> one.gain() > 0.01).toList();
                float loudest = (float) audible.stream().mapToDouble(Heard::volume).max().orElse(0.0);
                if (way.name().equals("near")) nearVolume = loudest;
                boolean good = audible.size() >= way.least() && audible.size() <= way.most() && (way.sound().isEmpty() || audible.stream().allMatch(one -> one.id().equals(way.sound())));
                if (way.name().equals("wall")) good &= loudest < nearVolume * 0.7f && loudest > 0.0f;
                if (way.name().equals("onto-a-block")) good = audible.stream().anyMatch(one -> one.y() > 0.9 && one.x() < 3.0);
                check("steps-" + way.name(), good, what.toString());
                tell("steps-said-" + way.name(), "yes");
            });
        }
    }
}
