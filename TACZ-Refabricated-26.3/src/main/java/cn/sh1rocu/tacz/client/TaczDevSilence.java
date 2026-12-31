package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.client.sound.GunSoundInstance;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * At the end of the match of {@link TaczDevRange}: the other one reloads or works the bolt, once to the end and once until
 * he is killed or gone. The host says what of it his client still plays then.
 */
final class TaczDevSilence {
    private static final String HOST = "TaczSelfCheck";
    private static final String ENEMY = "TaczBot";
    private static final String AWP = "cs2_wt:awp";
    /** The engine calls every sound active for its first second, a stopped one too. */
    private static final long SURE = 1_100L;

    private record Cut(String name, boolean bolt, boolean leaves) {}

    private static final List<Cut> CUTS = List.of(new Cut("reload-killed", false, false), new Cut("bolt-killed", true, false), new Cut("reload-left", false, true));

    private record Heard(String id, long at, SoundInstance sound, Vec3 place) {}

    private static final List<Heard> SOUNDS = new CopyOnWriteArrayList<>();
    private static boolean listening;
    private static long from;
    private static long gone;
    private static long whole;
    private static int all;
    private static Vec3 where = Vec3.ZERO;

    private TaczDevSilence() {}

    private static void step(List<Step> steps, long delay, Consumer<Minecraft> action) { steps.add(new Step(delay, action)); }

    /** Waits, but never ends the script. */
    private static void upTo(List<Step> steps, long most, Predicate<Minecraft> gate) {
        long[] until = {0L};
        step(steps, 0L, client -> until[0] = System.currentTimeMillis() + most);
        steps.add(new Step(0L, client -> { }, "silence-wait", client -> gate.test(client) || System.currentTimeMillis() > until[0], most + 60_000L, null));
    }

    private static Player other(Minecraft client) {
        for (Player one : client.level.players()) if (one.getScoreboardName().equals(ENEMY)) return one;
        return null;
    }

    private static boolean there(Minecraft client) {
        Player one = other(client);
        return one != null && one.isAlive() && !one.isSpectator() && Math.hypot(one.getX() - baseX - 0.5, one.getZ() - baseZ + 4.5) < 0.6;
    }

    private static List<Heard> his() { return SOUNDS.stream().filter(one -> one.at() >= from && one.place().distanceTo(where) < 2.0).toList(); }

    /** The part of it that is cut off: for a bolt not the shot before it. */
    private static List<Heard> part(Cut cut) { return cut.bolt() ? his().stream().filter(one -> one.id().contains("bolt")).toList() : his(); }

    private static String ago(List<Heard> sounds) {
        StringBuilder text = new StringBuilder();
        for (Heard one : sounds) text.append(String.format(Locale.ROOT, " %s at %d", one.id(), one.at() - from));
        return text.toString();
    }

    static void host(List<Step> steps) {
        step(steps, 0L, client -> {
            if (listening) return;
            listening = true;
            client.getSoundManager().addListener((sound, events, range) -> {
                if (sound instanceof GunSoundInstance gun) SOUNDS.add(new Heard(String.valueOf(gun.getRegistryName()), System.currentTimeMillis(), sound, new Vec3(sound.getX(), sound.getY(), sound.getZ())));
            });
        });
        step(steps, 200L, client -> consoleNow("maptest dummy " + HOST));
        step(steps, 100L, client -> consoleNow(String.format(Locale.ROOT, "tp %s %.2f %d %.2f 0 0", HOST, baseX + 0.5, baseY, baseZ - 8.5)));
        for (Cut cut : CUTS) {
            for (boolean cuts : new boolean[]{false, true}) {
                String mark = "silence-" + cut.name() + (cuts ? "-2" : "-1");
                step(steps, 100L, client -> consoleNow(String.format(Locale.ROOT, "tp %s %.2f %d %.2f 180 0", ENEMY, baseX + 0.5, baseY, baseZ - 4.5)));
                upTo(steps, 15_000L, TaczDevSilence::there);
                step(steps, 300L, client -> { if (there(client)) where = other(client).getEyePosition(); });
                mark(steps, mark + "-go");
                upTo(steps, 20_000L, client -> !told(mark + "-now").isEmpty());
                step(steps, 0L, client -> from = System.currentTimeMillis() - 300L);
                upTo(steps, 5_000L, client -> !part(cut).isEmpty());
                if (!cuts) {
                    step(steps, 3_500L, client -> { });
                    upTo(steps, 4_000L, client -> his().stream().noneMatch(one -> client.getSoundManager().isActive(one.sound())));
                    step(steps, 0L, client -> {
                        List<Heard> heard = part(cut);
                        all = heard.size();
                        whole = heard.isEmpty() ? 0L : System.currentTimeMillis() - heard.getFirst().at();
                        check("silence-" + cut.name() + "-is-heard", all > 0, all + " for " + whole + " ms at most:" + ago(his()));
                    });
                    continue;
                }
                step(steps, 0L, client -> { if (cut.leaves()) tell(mark + "-leave", "yes"); else consoleNow("kill " + ENEMY); });
                upTo(steps, 4_000L, client -> !there(client));
                step(steps, 0L, client -> gone = System.currentTimeMillis());
                step(steps, SURE, client -> {
                    List<Heard> heard = part(cut);
                    long begun = heard.isEmpty() ? 0L : gone - heard.getFirst().at();
                    long late = heard.stream().filter(one -> one.at() > gone + 200L).count();
                    long playing = heard.stream().filter(one -> one.at() <= gone + 200L && client.getSoundManager().isActive(one.sound())).count();
                    // It proves something only when more was to come: a later sound, or the rest of a long one
                    boolean more = heard.size() < all || begun + SURE < whole;
                    log(mark + " cut after " + begun + " ms:" + ago(his()));
                    check("silence-" + cut.name() + "-falls-silent", !heard.isEmpty() && more && late == 0 && playing == 0,
                            heard.size() + " of " + all + " heard, later " + late + ", still playing " + playing + ", cut after " + begun + " ms");
                });
                step(steps, 2_500L, client -> check("silence-" + cut.name() + "-stays-silent", part(cut).stream().noneMatch(one -> one.at() > gone + 200L), ago(part(cut))));
            }
        }
        step(steps, 200L, client -> consoleNow("maptest dummy " + HOST + " off"));
    }

    static void other(List<Step> steps) {
        for (Cut cut : CUTS) {
            for (boolean cuts : new boolean[]{false, true}) {
                String mark = "silence-" + cut.name() + (cuts ? "-2" : "-1");
                waitMark(steps, mark + "-go", 120_000L);
                step(steps, 100L, client -> arenaAction("buy_item", AWP));
                upTo(steps, 6_000L, client -> slotOf(client, AWP) >= 0);
                step(steps, 100L, client -> { if (slotOf(client, AWP) >= 0) arenaSelect(client, slotOf(client, AWP)); client.player.setXRot(-80.0f); });
                step(steps, 2_500L, client -> {
                    if (cut.bolt()) tell(mark + "-now", "yes");
                    log("shoot -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot());
                });
                if (!cut.bolt()) step(steps, 1_800L, client -> { tell(mark + "-now", "yes"); IClientPlayerGunOperator.fromLocalPlayer(client.player).reload(); });
                if (cuts && cut.leaves()) {
                    upTo(steps, 20_000L, client -> !told(mark + "-leave").isEmpty());
                    goOffline(steps, true, 4_000L);
                }
            }
        }
    }

    private static int slotOf(Minecraft client, String id) {
        for (int i = 0; i < 9; i++) if (gunIdAt(client, i).equals(id)) return i;
        return -1;
    }
}
