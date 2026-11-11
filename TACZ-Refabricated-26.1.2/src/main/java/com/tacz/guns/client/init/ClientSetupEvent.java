package com.tacz.guns.client.init;

import com.tacz.guns.api.client.other.ThirdPersonManager;
import com.tacz.guns.client.bridge.Cs2FlashOverlay;
import com.tacz.guns.client.bridge.SmokeVisualStore;
import com.tacz.guns.client.gui.overlay.GunHudOverlay;
import com.tacz.guns.client.gui.overlay.HeatBarOverlay;
import com.tacz.guns.client.gui.overlay.InteractKeyTextOverlay;
import com.tacz.guns.client.gui.overlay.KillAmountOverlay;
import com.tacz.guns.client.input.AimKey;
import com.tacz.guns.client.input.ConfigKey;
import com.tacz.guns.client.input.CrawlKey;
import com.tacz.guns.client.input.FireSelectKey;
import com.tacz.guns.client.input.InspectKey;
import com.tacz.guns.client.input.InteractKey;
import com.tacz.guns.client.input.MeleeKey;
import com.tacz.guns.client.input.RefitKey;
import com.tacz.guns.client.input.ReloadKey;
import com.tacz.guns.client.input.ShootKey;
import com.tacz.guns.client.input.ZoomKey;
import com.tacz.guns.client.resource.ClientAssetsManager;
import com.tacz.guns.client.tooltip.ClientAmmoBoxTooltip;
import com.tacz.guns.client.tooltip.ClientAttachmentItemTooltip;
import com.tacz.guns.client.tooltip.ClientBlockItemTooltip;
import com.tacz.guns.client.tooltip.ClientGunTooltip;
import com.tacz.guns.compat.ar.ARCompat;
import com.tacz.guns.compat.controllable.ControllableCompat;
import com.tacz.guns.compat.immediatelyfast.ImmediatelyFastCompat;
import com.tacz.guns.compat.playeranimator.PlayerAnimatorCompat;
import com.tacz.guns.compat.shouldersurfing.ShoulderSurfingCompat;
import com.tacz.guns.compat.zoomify.ZoomifyCompat;
import com.tacz.guns.csgo.client.CsgoBuyKey;
import com.tacz.guns.csgo.client.CsgoFreecamOverlay;
import com.tacz.guns.csgo.client.CsgoHealthHudOverlay;
import com.tacz.guns.csgo.client.CsgoLobbyKey;
import com.tacz.guns.csgo.client.CsgoMatchHudOverlay;
import com.tacz.guns.csgo.client.CsgoToastOverlay;
import com.tacz.guns.csgo.client.CsgoWalkKey;
import com.tacz.guns.inventory.tooltip.AmmoBoxTooltip;
import com.tacz.guns.inventory.tooltip.AttachmentItemTooltip;
import com.tacz.guns.inventory.tooltip.BlockItemTooltip;
import com.tacz.guns.inventory.tooltip.GunTooltip;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.ClientStarted;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.ClientTooltipComponentCallback;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;

@Environment(EnvType.CLIENT)
public class ClientSetupEvent {
   private static boolean initialized;

   public static void init() {
      if (!initialized) {
         initialized = true;
         registerKeyMappings();
         registerClientTooltips();
         registerGuiOverlays();
         ClientLifecycleEvents.CLIENT_STARTED.register((ClientStarted)client -> onClientSetup());
         onClientResourceReload();
      }
   }

   public static void registerKeyMappings() {
      registerKeyBinding(InspectKey.INSPECT_KEY);
      registerKeyBinding(ReloadKey.RELOAD_KEY);
      registerKeyBinding(ShootKey.SHOOT_KEY);
      registerKeyBinding(InteractKey.INTERACT_KEY);
      registerKeyBinding(FireSelectKey.FIRE_SELECT_KEY);
      registerKeyBinding(AimKey.AIM_KEY);
      registerKeyBinding(CrawlKey.CRAWL_KEY);
      registerKeyBinding(RefitKey.REFIT_KEY);
      registerKeyBinding(ZoomKey.ZOOM_KEY);
      registerKeyBinding(MeleeKey.MELEE_KEY);
      registerKeyBinding(ConfigKey.OPEN_CONFIG_KEY);
      registerKeyBinding(CsgoBuyKey.BUY_KEY);
      registerKeyBinding(CsgoLobbyKey.OPEN_KEY);
      registerKeyBinding(CsgoWalkKey.WALK_KEY);
   }

   private static void registerKeyBinding(KeyMapping keyMapping) {
      KeyMappingHelper.registerKeyMapping(keyMapping);
   }

   public static void registerClientTooltips() {
      ClientTooltipComponentCallback.EVENT.register((ClientTooltipComponentCallback)tooltip -> {
         if (tooltip instanceof GunTooltip gunTooltip) {
            return new ClientGunTooltip(gunTooltip);
         } else if (tooltip instanceof AmmoBoxTooltip ammoBoxTooltip) {
            return new ClientAmmoBoxTooltip(ammoBoxTooltip);
         } else if (tooltip instanceof AttachmentItemTooltip attachmentItemTooltip) {
            return new ClientAttachmentItemTooltip(attachmentItemTooltip);
         } else {
            return tooltip instanceof BlockItemTooltip blockItemTooltip ? new ClientBlockItemTooltip(blockItemTooltip) : null;
         }
      });
   }

   public static void registerGuiOverlays() {
      HudElementRegistry.attachElementAfter(
         VanillaHudElements.CROSSHAIR,
         Identifier.parse("tacz:csgo_match_hud"),
         (graphics, delta) -> CsgoMatchHudOverlay.render(graphics, delta.getGameTimeDeltaPartialTick(true))
      );
      HudElementRegistry.attachElementAfter(
         VanillaHudElements.CROSSHAIR,
         Identifier.parse("tacz:csgo_toast"),
         (graphics, delta) -> CsgoToastOverlay.render(graphics, delta.getGameTimeDeltaPartialTick(true))
      );
      HudElementRegistry.attachElementAfter(
         VanillaHudElements.CROSSHAIR,
         Identifier.parse("tacz:gun_hud"),
         (graphics, delta) -> GunHudOverlay.render(graphics, delta.getGameTimeDeltaPartialTick(true))
      );
      HudElementRegistry.attachElementAfter(
         VanillaHudElements.CROSSHAIR,
         Identifier.parse("tacz:heat_bar"),
         (graphics, delta) -> HeatBarOverlay.render(graphics, delta.getGameTimeDeltaPartialTick(true))
      );
      HudElementRegistry.attachElementAfter(
         VanillaHudElements.CROSSHAIR,
         Identifier.parse("tacz:interact_key"),
         (graphics, delta) -> InteractKeyTextOverlay.render(graphics, delta.getGameTimeDeltaPartialTick(true))
      );
      HudElementRegistry.attachElementAfter(
         VanillaHudElements.CROSSHAIR,
         Identifier.parse("tacz:kill_amount"),
         (graphics, delta) -> KillAmountOverlay.render(graphics, delta.getGameTimeDeltaPartialTick(true))
      );
      HudElementRegistry.addLast(
         Identifier.parse("tacz:cs_smoke"), (graphics, delta) -> SmokeVisualStore.renderOverlay(graphics, delta.getGameTimeDeltaPartialTick(true))
      );
      HudElementRegistry.addLast(
         Identifier.parse("tacz:csgo_freecam"), (graphics, delta) -> CsgoFreecamOverlay.render(graphics, delta.getGameTimeDeltaPartialTick(true))
      );
      HudElementRegistry.addLast(
         Identifier.parse("tacz:cs2_flash"), (graphics, delta) -> Cs2FlashOverlay.render(graphics, delta.getGameTimeDeltaPartialTick(true))
      );
      HudElementRegistry.addLast(
         Identifier.parse("tacz:csgo_health"), (graphics, delta) -> CsgoHealthHudOverlay.render(graphics, delta.getGameTimeDeltaPartialTick(true))
      );
   }

   public static void onClientSetup() {
      ThirdPersonManager.registerDefault();
      ShoulderSurfingCompat.init();
      ControllableCompat.init();
      ARCompat.init();
      ZoomifyCompat.init();
      ImmediatelyFastCompat.init();
   }

   public static void onClientResourceReload() {
      PlayerAnimatorCompat.init();
      ClientAssetsManager.INSTANCE.reloadAndRegister(ResourceManagerHelper.get(PackType.CLIENT_RESOURCES)::registerReloadListener);
      if (PlayerAnimatorCompat.isInstalled()) {
         PlayerAnimatorCompat.registerReloadListener(ResourceManagerHelper.get(PackType.CLIENT_RESOURCES)::registerReloadListener);
      }
   }
}
