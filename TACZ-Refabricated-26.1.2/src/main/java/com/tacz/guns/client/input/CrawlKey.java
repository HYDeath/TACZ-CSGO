package com.tacz.guns.client.input;

import cn.sh1rocu.tacz.api.event.InputEvent;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.config.client.KeyConfig;
import com.tacz.guns.csgo.client.CsgoNametagHider;
import com.tacz.guns.config.sync.SyncConfig;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import org.lwjgl.glfw.GLFW;

import static com.tacz.guns.util.InputExtraCheck.isInGame;

@Environment(EnvType.CLIENT)
public class CrawlKey {
    public static final KeyMapping CRAWL_KEY = TaczKeys.create("key.tacz.crawl.desc", "key.keyboard.c");

    public static void onCrawlPress(InputEvent.Key event) {
        if (!isInGame() || !CRAWL_KEY.matches(new KeyEvent(event.getKey(), event.getScanCode(), event.getModifiers()))) {
            return;
        }
        if (CsgoNametagHider.matchActive()) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (!(player instanceof IClientPlayerGunOperator operator)) {
            return;
        }
        boolean release = KeyConfig.HOLD_TO_CRAWL.get() && event.isRelease();
        boolean toggleExit = !KeyConfig.HOLD_TO_CRAWL.get() && event.isPress() && operator.isCrawl();
        if (release || toggleExit) {
            operator.crawl(false);
            return;
        }
        if (!event.isPress() || !SyncConfig.ENABLE_CRAWL.get()
                || player.isSpectator() || player.isPassenger()) {
            return;
        }
        if (player.getMainHandItem().getItem() instanceof IGun iGun && iGun.isCanCrawl(player.getMainHandItem())) {
            operator.crawl(true);
        }
    }

    public static boolean onCrawlControllerPress(boolean isPress) {
        if (!isInGame()) {
            return false;
        }
        if (CsgoNametagHider.matchActive()) return false;
        LocalPlayer player = Minecraft.getInstance().player;
        if (!(player instanceof IClientPlayerGunOperator operator)) {
            return false;
        }
        boolean release = KeyConfig.HOLD_TO_CRAWL.get() && !isPress;
        boolean toggleExit = !KeyConfig.HOLD_TO_CRAWL.get() && isPress && operator.isCrawl();
        if (release || toggleExit) {
            operator.crawl(false);
            return true;
        }
        if (!isPress || !SyncConfig.ENABLE_CRAWL.get() || player.isSpectator() || player.isPassenger()) {
            return false;
        }
        if (player.getMainHandItem().getItem() instanceof IGun iGun && iGun.isCanCrawl(player.getMainHandItem())) {
            operator.crawl(true);
            return true;
        }
        return false;
    }
}
