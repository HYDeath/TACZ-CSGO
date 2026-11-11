package cn.sh1rocu.tacz.client;

import com.tacz.guns.GunMod;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.util.TaczPerf;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;

/**
 * 开发开关：
 * <ul>
 *   <li>{@code -Dtacz.dev.autoOpenSingleplayer=true}：标题界面停留 5 秒后打开单人世界列表。</li>
 *   <li>{@code -Dtacz.dev.autoCreateWorld=true}：再停留 3 秒后走“创建新世界”，
 *       这一步会用带 TACZ 数据包的 PackRepository 加载数据注册表，用来复现 26.3 上的
 *       “Failed to load registries” 卡住。</li>
 * </ul>
 */
final class SingleplayerDevHook {
    private static final boolean OPEN_LIST = Boolean.getBoolean("tacz.dev.autoOpenSingleplayer");
    private static final boolean CREATE_WORLD = Boolean.getBoolean("tacz.dev.autoCreateWorld");
    private static long titleSeenAt;
    private static long listOpenedAt;
    private static boolean opened;
    private static boolean created;
    private static String lastScreen = "";

    private SingleplayerDevHook() {
    }

    static void tick(Minecraft client) {
        if (!(OPEN_LIST || CREATE_WORLD) || client == null) {
            return;
        }
        Screen screen = TaczClientAccess.screen(client);
        String name = screen == null ? "null" : screen.getClass().getSimpleName();
        if (!name.equals(lastScreen)) {
            lastScreen = name;
            TaczPerf.log("screen=" + name);
        }
        long now = System.currentTimeMillis();
        if (screen instanceof TitleScreen) {
            if (titleSeenAt == 0L) {
                titleSeenAt = now;
            }
            if (!opened && now - titleSeenAt >= 5_000L) {
                opened = true;
                listOpenedAt = now;
                TaczPerf.log("auto-open singleplayer list");
                TaczClientAccess.setScreen(client, new SelectWorldScreen(screen));
            }
            return;
        }
        if (CREATE_WORLD && opened && !created && screen instanceof SelectWorldScreen
                && now - listOpenedAt >= 3_000L) {
            created = true;
            TaczPerf.log("auto-create world: loading registries with the TACZ data pack");
            long started = TaczPerf.start();
            try {
                CreateWorldScreen.openFresh(client, () -> TaczClientAccess.setScreen(client, new TitleScreen()));
            } catch (Throwable error) {
                GunMod.LOGGER.error("[TACZ-PERF] create-world failed", error);
            }
            TaczPerf.log("create-world call returned after " + ((System.nanoTime() - started) / 1_000_000L) + " ms");
        }
    }
}
