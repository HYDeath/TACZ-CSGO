package com.tacz.guns.csgo.client;

import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;

public final class CsgoNametagHider {
   private CsgoNametagHider() {
   }

   public static boolean matchActive() {
      return CsgoBuyClientState.inMatch() || CsgoMatchHudState.matchActive();
   }

   public static boolean blockThirdPerson(boolean spectator) {
      return !spectator && matchActive();
   }

   public static boolean shouldHide(Entity entity) {
      if (entity == null) {
         return false;
      }

      if (!matchActive()) {
         return false;
      }

      Minecraft client = Minecraft.getInstance();
      return client.player != null && entity == client.player ? false : entity instanceof Player || entity instanceof ArmorStand;
   }

   public static boolean shouldHidePassengerNameplate(Entity entity) {
      if (entity == null || !matchActive()) {
         return false;
      }

      if (!(entity.getVehicle() instanceof Player)) {
         return false;
      }

      String type = String.valueOf(entity.getType());
      String className = entity.getClass().getName();
      return type.contains("text_display") || className.contains("TextDisplay");
   }

   public static boolean shouldHideOnXaero(Entity entity) {
      if (entity instanceof Player player) {
         if (!matchActive()) {
            return false;
         }

         Minecraft client = Minecraft.getInstance();
         return client.player != null && entity == client.player ? false : !isTeammate(player.getUUID());
      } else {
         return false;
      }
   }

   public static boolean hideXaeroTrackedPlayers() {
      return matchActive();
   }

   public static boolean isTeammate(UUID otherId) {
      Minecraft client = Minecraft.getInstance();
      if (client.player != null && otherId != null) {
         UUID self = client.player.getUUID();
         if (self.equals(otherId)) {
            return true;
         } else if (listed(CsgoMatchHudState.terrorists(), self)) {
            return listed(CsgoMatchHudState.terrorists(), otherId);
         } else {
            return listed(CsgoMatchHudState.counterTerrorists(), self) ? listed(CsgoMatchHudState.counterTerrorists(), otherId) : false;
         }
      } else {
         return false;
      }
   }

   private static boolean listed(List<CsgoMatchHudState.Face> faces, UUID id) {
      for (CsgoMatchHudState.Face face : faces) {
         if (id.equals(face.id())) {
            return true;
         }
      }

      return false;
   }
}
