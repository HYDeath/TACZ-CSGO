package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.client.bridge.BridgeBombClient;
import com.tacz.guns.compat.lrtactical.ClientMessageBombPlant;
import com.tacz.guns.network.NetworkHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

import static cn.sh1rocu.tacz.client.TaczDevRounds.*;
import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * The C4 outside of matches: roles blast (stands three blocks from it) and botblast (plants, in creative mode, whose
 * hits go past the invulnerability of vanilla). The server needs MapTest for a short fuse, god mode and a cancelled event.
 */
final class TaczDevBlast {
    private static final String C4 = "lrtactical:c4";
    private static final String[] CASES = {"guard", "god", "creative", "totem", "armour"};
    private static float lowest;
    private static boolean planted;
    private static boolean died;
    private static long gone;
    private static long seenAt;

    private TaczDevBlast() {}

    /** Any C4: lying() knows only the one of a match. */
    private static boolean ticks() {
        return !((java.util.Map<?, ?>) secret(BridgeBombClient.class, null, "ACTIVE")).isEmpty();
    }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        prepare(steps, "blast", new String[]{"botblast"}, new String[]{ENEMY}, new double[][]{{0.5, 0, 0.5}});
        console(steps, 200L, "gamemode creative " + ENEMY);
        console(steps, 100L, "maptest fuse 60");
        for (String now : CASES) {
            console(steps, 500L, "gamemode " + (now.equals("creative") ? "creative " : "survival ") + HOST);
            console(steps, 100L, "effect give " + HOST + " minecraft:instant_health 1 10");
            put(steps, HOST, 3.5, 0, 0.5, 90, 20);
            switch (now) {
                case "guard" -> console(steps, 100L, "maptest guard " + HOST);
                case "god" -> { console(steps, 100L, "maptest guard nobody"); console(steps, 100L, "maptest god " + HOST + " true"); }
                case "creative" -> console(steps, 100L, "maptest god " + HOST + " false");
                case "totem" -> console(steps, 100L, "maptest put " + HOST + " offhand TOTEM_OF_UNDYING 1");
                default -> console(steps, 100L, "maptest put " + HOST + " armour DIAMOND 1");
            }
            step(steps, 1_500L, client -> { lowest = 20.0f; planted = false; died = false; gone = 0L; });
            if (now.equals("totem")) step(steps, 0L, client -> check("blast-he-holds-a-totem", client.player.getItemBySlot(EquipmentSlot.OFFHAND).is(Items.TOTEM_OF_UNDYING), String.valueOf(client.player.getOffhandItem())));
            if (now.equals("armour")) step(steps, 0L, client -> check("blast-he-wears-diamond", client.player.getArmorValue() == 20, "armour " + client.player.getArmorValue()));
            mark(steps, "blast-" + now);
            // Until two seconds after the C4 has gone
            when(steps, "blast-" + now + "-blew", client -> {
                lowest = Math.min(lowest, client.player.getHealth());
                died |= client.player.isDeadOrDying();
                if (ticks()) {
                    if (!planted) seenAt = System.currentTimeMillis();
                    planted = true;
                }
                else if (planted && gone == 0L) gone = System.currentTimeMillis();
                return gone != 0L && System.currentTimeMillis() - gone > 2_000L;
            }, 40_000L, client -> {
                // Three seconds of fuse: the second C4 of the same player must not show only at its end
                check("blast-" + now + "-the-c4-is-seen", gone - seenAt > 2_300L, "seen for " + (gone - seenAt) + " ms");
                String what = "planted " + planted + ", lowest " + lowest + ", died " + died + ", off hand " + client.player.getOffhandItem();
                switch (now) {
                    case "totem" -> check("blast-a-totem-saves", planted && !died && lowest < 20.0f && !client.player.getItemBySlot(EquipmentSlot.OFFHAND).is(Items.TOTEM_OF_UNDYING), what);
                    case "armour" -> {
                        // MapTest tells what is left of the hit after the armour
                        List<String> hits = heard.stream().filter(line -> line.startsWith("[MT] final")).toList();
                        check("blast-goes-past-the-armour", planted && died && !hits.isEmpty()
                                && hits.stream().allMatch(line -> line.matches(".* final (\\S+) of \\1")), what + ", " + hits);
                    }
                    default -> check("blast-" + now + "-is-not-hurt", planted && !died && lowest >= 20.0f, what);
                }
            });
            if (now.equals("god")) console(steps, 100L, "maptest god " + HOST);
        }
        step(steps, 500L, client -> { if (client.player.isDeadOrDying()) client.player.respawn(); });
        console(steps, 2_000L, "maptest fuse 800");
        mark(steps, "blast-over");
        return steps;
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "botblast", "blast");
        for (String now : CASES) {
            waitMark(steps, "blast-" + now, 200_000L);
            console(steps, 0L, "clear " + ENEMY);
            console(steps, 200L, "taczgun c4 " + ENEMY);
            put(steps, ENEMY, 0.5, 0, 0.5, 0, 0);
            step(steps, 1_000L, client -> arenaSelect(client, throwableSlot(client, C4)));
            step(steps, 1_600L, client -> {
                check("blast-has-c4-" + now, isThrowable(client.player.getMainHandItem(), C4), String.valueOf(client.player.getMainHandItem()));
                NetworkHandler.sendToServer(new ClientMessageBombPlant(0));
            });
        }
        waitMark(steps, "blast-over", 200_000L);
        return steps;
    }
}
