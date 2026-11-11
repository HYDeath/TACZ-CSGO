package com.tacz.guns.csgo.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.InputConstants.Key;
import com.mojang.blaze3d.platform.InputConstants.Type;
import com.tacz.guns.client.input.TaczKeyCategory;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessageCsgoWalk;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import org.lwjgl.glfw.GLFW;

@Environment(EnvType.CLIENT)
public final class CsgoWalkKey {
   public static final float WALK_SCALE = 0.77F;
   public static final CsgoWalkKey.WalkMapping WALK_KEY = new CsgoWalkKey.WalkMapping();
   private static boolean lastSent;
   private static int heartbeatTicks;

   private CsgoWalkKey() {
   }

   public static boolean held() {
      Minecraft client = Minecraft.getInstance();
      return client.screen == null && client.getWindow() != null && physicallyDown(client) ? true : WALK_KEY.isDown();
   }

   private static boolean physicallyDown(Minecraft client) {
      Key bound = WALK_KEY.boundKey();
      if (bound == null) {
         return false;
      } else {
         return bound.getType() == Type.MOUSE
            ? GLFW.glfwGetMouseButton(client.getWindow().handle(), bound.getValue()) == 1
            : InputConstants.isKeyDown(client.getWindow(), bound.getValue());
      }
   }

   public static boolean shouldScale() {
      return CsgoNametagHider.matchActive() && held();
   }

   public static void tick() {
      boolean match = CsgoNametagHider.matchActive();
      boolean walking = match && held();
      heartbeatTicks++;
      if (walking != lastSent || match && heartbeatTicks >= 10) {
         lastSent = walking;
         heartbeatTicks = 0;
         NetworkHandler.sendToServer(new ClientMessageCsgoWalk(walking));
      }

      if (!match) {
         heartbeatTicks = 0;
      }
   }

   public static void apply(LocalPlayer player) {
      if (player != null && player.input != null) {
         if (CsgoNametagHider.matchActive()) {
            Input keys = player.input.keyPresses;
            if (keys != null && keys.sprint()) {
               player.input.keyPresses = new Input(keys.forward(), keys.backward(), keys.left(), keys.right(), keys.jump(), keys.shift(), false);
            }

            player.setSprinting(false);
         }
      }
   }

   public static final class WalkMapping extends KeyMapping {
      private WalkMapping() {
         super("key.tacz.csgo_walk.desc", Type.KEYSYM, 341, TaczKeyCategory.CATEGORY);
      }

      public Key boundKey() {
         return this.key;
      }
   }
}
