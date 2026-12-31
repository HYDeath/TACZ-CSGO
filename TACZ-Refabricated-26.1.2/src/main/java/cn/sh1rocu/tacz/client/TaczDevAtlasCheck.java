package cn.sh1rocu.tacz.client;

import com.tacz.guns.csgo.client.CsgoKillFeed;
import com.tacz.guns.csgo.client.CsgoToastOverlay;
import com.tacz.guns.network.message.ServerMessageCsgoKill.Person;
import net.minecraft.client.Minecraft;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * 开发用（taczShotsOnly=atlas）：同一个画面在开始时、改 50 次窗口大小后、重载资源包后、画过很多罕见汉字后各拍一张，
 * 看比赛界面的字和图标还在不在；再拍满是罕见汉字名字的两页，最后量改几百次窗口大小、重做几百次图集前后的原生内存。
 */
final class TaczDevAtlasCheck {
    private static final TaczDevUiShots.Size WINDOW = new TaczDevUiShots.Size(1920, 1080, 2);
    private static final int[][] SIZES = {{854, 480, 1}, {2560, 1440, 3}, {640, 480, 2}, {3440, 1440, 4}, {1280, 720, 2}};
    private static int stage;
    private static int ticks;
    private static CompletableFuture<Void> reload;

    private TaczDevAtlasCheck() {}

    /** @return true when everything is on disk */
    static boolean tick(Minecraft client) {
        ticks++;
        switch (stage) {
            case 0 -> { if (picture(client, "atlas_1_start")) next(); }
            case 1 -> {
                int[] size = SIZES[ticks % SIZES.length];
                TaczDevUiShots.force(client, new TaczDevUiShots.Size(size[0], size[1], size[2]));
                if (ticks >= 50) next();
            }
            case 2 -> { if (picture(client, "atlas_2_after_50_sizes")) next(); }
            case 3 -> {
                if (reload == null) reload = client.reloadResourcePacks();
                if (reload.isDone() && ticks > 100) next();
            }
            case 4 -> { if (picture(client, "atlas_3_after_reload")) next(); }
            case 5 -> {
                // 每一刻换一批没有画过的字，把图集撑大
                TaczDevUiShots.force(client, WINDOW);
                StringBuilder text = new StringBuilder();
                for (int i = 0; i < 40; i++) text.append((char) (0x4E00 + (ticks * 40 + i) % 0x51A0));
                CsgoToastOverlay.clear();
                CsgoToastOverlay.pushFromSnapshot("rgb:38D9A9:86F06C:" + text);
                if (ticks >= 200) next();
            }
            case 6 -> {
                if (ticks == 1) TaczDevUiShots.play(client, 5, true, false);
                if (ticks == 5) {
                    CsgoToastOverlay.clear();
                    CsgoToastOverlay.pushFromSnapshot("rgb:38D9A9:86F06C:罕见字 魑魅魍魉 饕餮 龘靐齉 㐀㐁 𠮷𠀀 臺灣 しゅう 한글");
                    Person a = new Person(0, new UUID(0, 1), "𠮷野家");
                    Person b = new Person(1, new UUID(0, 2), "龘龘龘");
                    CsgoKillFeed.add(a, b, null, "cs2_wt:ak47", "AK-47", 0);
                }
                if (ticks >= 25) {
                    TaczDevUiShots.save(client, "atlas_4_rare_characters");
                    next();
                }
            }
            case 7 -> {
                if (ticks == 1) {
                    for (int i = 0; i < TaczDevUiShots.NAMES.length; i++) {
                        StringBuilder name = new StringBuilder();
                        for (int j = 0; j < 12; j++) name.append((char) (0x3400 + (i * 12 + j) * 97 % 0x19B0)).append(j % 4 == 3 ? "龘" : "");
                        TaczDevUiShots.NAMES[i] = name.toString();
                    }
                    CsgoToastOverlay.clear();
                    TaczDevUiShots.play(client, 10, true, true);
                    TaczDevUiShots.list(client);
                }
                if (ticks == 40) TaczDevUiShots.save(client, "atlas_5_rare_names_table");
                if (ticks == 50) {
                    TaczDevUiShots.play(client, 5, true, false);
                    TaczDevUiShots.over(client, 0, 0, 13, 9, 5, 560, 1_000);
                }
                if (ticks == 90) {
                    TaczDevUiShots.save(client, "atlas_6_rare_names_end");
                    next();
                }
            }
            case 8 -> {
                int[] size = SIZES[ticks % SIZES.length];
                TaczDevUiShots.force(client, new TaczDevUiShots.Size(size[0] + ticks % 7, size[1], size[2]));
                if (measured("sizes")) next();
            }
            case 9 -> {
                TaczDevUiShots.force(client, WINDOW);
                com.tacz.guns.csgo.client.hud.Atlas.renew();
                if (measured("reloads")) next();
            }
            // 对照：同样长的时间什么都不做，游戏自己长多少
            case 10 -> {
                TaczDevUiShots.force(client, WINDOW);
                if (measured("nothing")) next();
            }
            default -> { return ticks > 20; }
        }
        return false;
    }

    /** 每 200 次记一次这个进程的内存；前 200 次只是热身。 */
    private static boolean measured(String what) {
        if (ticks % 200 == 0) {
            System.gc();
            try {
                Process footprint = new ProcessBuilder("/usr/bin/footprint", String.valueOf(ProcessHandle.current().pid())).redirectErrorStream(true).start();
                String text = new String(footprint.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                text.lines().filter(line -> line.contains("Footprint:") || line.contains("graphics") || line.contains("Malloc"))
                        .forEach(line -> com.tacz.guns.GunMod.LOGGER.info("[ATLAS] {} {} {}", what, ticks, line.trim()));
            } catch (java.io.IOException e) {
                com.tacz.guns.GunMod.LOGGER.info("[ATLAS] cannot measure: {}", e.toString());
                return true;
            }
        }
        return ticks >= 1_000;
    }

    private static boolean picture(Minecraft client, String name) {
        TaczDevUiShots.force(client, WINDOW);
        if (ticks == 1) TaczDevUiShots.play(client, 5, true, false);
        if (ticks < 40) return false;
        TaczDevUiShots.save(client, name);
        return true;
    }

    private static void next() {
        stage++;
        ticks = 0;
    }
}
