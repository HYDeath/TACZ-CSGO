package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.client.gui.GunRefitScreen;
import com.tacz.guns.resource.modifier.AttachmentPropertyManager;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

public class ServerMessageRefreshRefitScreen implements FabricPacket {
   public static final PacketType<ServerMessageRefreshRefitScreen> TYPE = PacketType.create(
      Identifier.fromNamespaceAndPath("tacz", "s2c_refresh_refit_screen"), ServerMessageRefreshRefitScreen::new
   );

   public ServerMessageRefreshRefitScreen() {
   }

   public ServerMessageRefreshRefitScreen(FriendlyByteBuf buf) {
      this();
   }

   @Override
   public void write(FriendlyByteBuf buf) {
   }

   @Override
   public PacketType<?> getType() {
      return TYPE;
   }

   @Environment(EnvType.CLIENT)
   public void handle(LocalPlayer player, PacketSender responseSender) {
      updateScreen();
   }

   @Environment(EnvType.CLIENT)
   private static void updateScreen() {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player != null && Minecraft.getInstance().screen instanceof GunRefitScreen screen) {
         screen.init();
         AttachmentPropertyManager.postChangeEvent(player, player.getMainHandItem());
      }
   }
}
