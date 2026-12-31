package cn.sh1rocu.tacz.client;

import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoMatchEndScreen;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoResultPanel;
import com.tacz.guns.client.compat.TaczClientAccess;
import net.minecraft.client.Minecraft;

import java.util.HashMap;
import java.util.Map;

/**
 * 真实比赛里每出现一种新画面就记下内容、过一会儿拍一张：回合结束、整场结束、被谁打死、观战、加钱、C4。
 * 只看，不改变对局脚本。
 */
final class TaczDevMatchPages {
    private static final int MOST = 3;
    private static final Map<String, Integer> TAKEN = new HashMap<>();
    /** 等着拍的：名字和时间。 */
    private static final Map<String, Long> DUE = new HashMap<>();
    private static final Map<String, Boolean> BEFORE = new HashMap<>();
    private static long roundSeen;
    private static Object matchSeen;
    private static long pageSince;
    private static long killedSeen;
    /** 要看热身的脚本设成 true；其他脚本的房主自动提前结束热身。 */
    static boolean keepsWarmup;
    private static long warmupAsked;
    private static final boolean YSM = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("yes_steve_model");
    private static boolean turned;
    private static long back;

    private TaczDevMatchPages() {}

    private static Object state(Class<?> owner, String field) { return TaczDevSelfCheck.secret(owner, null, field); }

    private static Class<?> named(String simple) {
        try {
            return Class.forName("com.tacz.guns.csgo.client." + simple);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    static void tick(Minecraft client) {
        if (client.player == null) return;
        long now = System.currentTimeMillis();
        var calls = com.tacz.guns.csgo.client.CsgoCalls.state();
        if (!keepsWarmup && calls.mayBegin() && calls.secondsLeft() > 4 && now - warmupAsked > 2_000L) {
            warmupAsked = now;
            TaczDevSelfCheck.arenaAction("warmup_end", "");
        }
        if (back != 0L && now >= back) {
            back = 0L;
            client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
        }
        round(now);
        match(client, now);
        long killed = (long) state(named("CsgoWatchHud"), "killedSince");
        if (killed != 0L && killed != killedSeen) {
            Object killer = state(named("CsgoWatchHud"), "killer");
            TaczDevSelfCheck.log("KILLED CARD by " + killer + " with " + state(named("CsgoWatchHud"), "weapon"));
            due("killed", now + 900L);
        }
        killedSeen = killed;
        boolean plays = CsgoMatchHudState.matchActive() && TaczClientAccess.screen(client) == null;
        begins("watching", plays && client.getCameraEntity() != client.player, now + 1_500L);
        begins("money", plays && !CsgoMatchHudState.tdm() && (int) TaczDevSelfCheck.call(CsgoBuyClientState.class, "gain") > 0, now + 400L);
        begins("planted", plays && CsgoMatchHudState.bombPlanted(), now + 2_500L);
        begins("live_" + side(client), plays && "LIVE".equals(CsgoMatchHudState.phase()) && !client.player.isSpectator(), now + 1_200L);
        begins("freeze_" + side(client), plays && "FREEZE".equals(CsgoMatchHudState.phase()), now + 1_500L);
        if (YSM) {
            // The own body in the model of the side, and after the match in the own one
            boolean stands = !client.player.isSpectator() && client.player.getHealth() > 0.0f;
            begins("self_" + side(client), plays && stands && (CsgoMatchHudState.tdm() ? "LIVE" : "FREEZE").equals(CsgoMatchHudState.phase()), now + 4_000L);
            begins("self_after", !CsgoMatchHudState.matchActive() && stands && TaczClientAccess.screen(client) == null, now + 4_000L);
        }
        DUE.entrySet().removeIf(entry -> {
            if (now < entry.getValue()) return false;
            if (entry.getKey().startsWith("self_") && client.options.getCameraType().isFirstPerson() && client.getCameraEntity() == client.player) {
                client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
                entry.setValue(now + 250L);
                turned = true;
                return false;
            }
            int number = TAKEN.merge(entry.getKey(), 1, Integer::sum);
            if (number <= MOST) TaczDevSelfCheck.shot(client, "auto_" + entry.getKey() + "_" + number);
            if (turned && entry.getKey().startsWith("self_")) {
                turned = false;
                back = now + 150L;
            }
            return true;
        });
    }

    private static String side(Minecraft client) { return CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()) ? "ct" : "t"; }

    private static void due(String name, long at) { DUE.putIfAbsent(name, at); }

    private static void begins(String name, boolean is, long at) {
        if (is && !BEFORE.getOrDefault(name, false)) due(name, at);
        BEFORE.put(name, is);
    }

    private static void round(long now) {
        long since = (long) state(CsgoResultPanel.class, "since");
        if (since == roundSeen) return;
        roundSeen = since;
        if (since == 0L) return;
        TaczDevSelfCheck.log("ROUND PANEL round=" + CsgoMatchHudState.roundNumber() + " winner=" + state(CsgoResultPanel.class, "winner")
                + " reason=" + state(CsgoResultPanel.class, "reason") + " best=" + state(CsgoResultPanel.class, "best")
                + " weapon=" + state(CsgoResultPanel.class, "bestWeapon"));
        due("round", now + 900L);
    }

    private static void match(Minecraft client, long now) {
        Object last = state(CsgoMatchEndScreen.class, "last");
        if (last != null && last != matchSeen) {
            TaczDevSelfCheck.log("MATCH END " + last);
            due("match", now + 1_200L);
            matchSeen = last;
        }
        boolean open = TaczClientAccess.screen(client) instanceof CsgoMatchEndScreen;
        if (open && pageSince == 0L) pageSince = now;
        if (!open && pageSince != 0L) {
            TaczDevSelfCheck.log("MATCH PAGE closed after " + (now - pageSince) + " ms, match active=" + CsgoMatchHudState.matchActive());
            pageSince = 0L;
        }
    }
}
