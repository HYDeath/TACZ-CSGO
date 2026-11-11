package com.tacz.guns.client.input;

import cn.sh1rocu.tacz.api.event.InputEvent;
import com.mojang.blaze3d.platform.InputConstants.Type;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.config.client.KeyConfig;
import com.tacz.guns.config.sync.SyncConfig;
import com.tacz.guns.csgo.client.CsgoNametagHider;
import com.tacz.guns.util.InputExtraCheck;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;

@Environment(EnvType.CLIENT)
public class CrawlKey {
   public static final KeyMapping CRAWL_KEY = new KeyMapping("key.tacz.crawl.desc", Type.KEYSYM, 67, TaczKeyCategory.CATEGORY);

   public static void onCrawlPress(InputEvent.Key event) {
      if (InputExtraCheck.isInGame() && CRAWL_KEY.matches(new KeyEvent(event.getKey(), event.getScanCode(), event.getModifiers()))) {
         if (!CsgoNametagHider.matchActive()) {
            LocalPlayer player = Minecraft.getInstance().player;
            if (player instanceof IClientPlayerGunOperator operator) {
               boolean release = KeyConfig.HOLD_TO_CRAWL.get() && event.getAction() == 0;
               boolean toggleExit = !KeyConfig.HOLD_TO_CRAWL.get() && event.getAction() == 1 && operator.isCrawl();
               if (release || toggleExit) {
                  operator.crawl(false);
               } else if (event.getAction() == 1 && SyncConfig.ENABLE_CRAWL.get() && !player.isSpectator() && !player.isPassenger()) {
                  if (player.getMainHandItem().getItem() instanceof IGun iGun && iGun.isCanCrawl(player.getMainHandItem())) {
                     operator.crawl(true);
                  }
               }
            }
         }
      }
   }

   public static boolean onCrawlControllerPress(boolean isPress) {
      if (!InputExtraCheck.isInGame()) {
         return false;
      } else if (CsgoNametagHider.matchActive()) {
         return false;
      } else {
         LocalPlayer player = Minecraft.getInstance().player;
         if (!(player instanceof IClientPlayerGunOperator operator)) {
            return false;
         } else {
            boolean release = KeyConfig.HOLD_TO_CRAWL.get() && !isPress;
            boolean toggleExit = !KeyConfig.HOLD_TO_CRAWL.get() && isPress && operator.isCrawl();
            if (release || toggleExit) {
               operator.crawl(false);
               return true;
            }

            if (isPress && SyncConfig.ENABLE_CRAWL.get() && !player.isSpectator() && !player.isPassenger()) {
               if (player.getMainHandItem().getItem() instanceof IGun iGun && iGun.isCanCrawl(player.getMainHandItem())) {
                  operator.crawl(true);
                  return true;
               } else {
                  return false;
               }
            } else {
               return false;
            }
         }
      }
   }
}
