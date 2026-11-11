package cn.sh1rocu.tacz.mixin.client;

import cn.sh1rocu.tacz.util.ItemNbt;
import cn.sh1rocu.tacz.util.ProxyItemStackUtil;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IBlock;
import com.tacz.guns.api.item.gun.AbstractGunItem;
import com.tacz.guns.compat.lrtactical.MeleeCompatItem;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MultiPlayerGameMode.class)
public abstract class CreativeSlotProxyMixin {
   private static final String PROXY_TYPE_TAG = "TaczBridgeProxyType";
   private static final String TYPE_GUN = "gun";
   private static final String TYPE_ATTACHMENT = "attachment";
   private static final String TYPE_MELEE = "melee";
   private static final String TYPE_THROWABLE = "throwable";
   private static final String TYPE_AMMO = "ammo";
   private static final String TYPE_BLOCK = "block";

   @Inject(method = "handleCreativeModeItemAdd", at = @At("HEAD"), cancellable = true)
   private void tacz$suppressGameplayCreativeSync(ItemStack stack, int slot, CallbackInfo ci) {
      if (isTaczRelated(stack) && !(Minecraft.getInstance().screen instanceof CreativeModeInventoryScreen)) {
         ci.cancel();
      }
   }

   private static boolean isGameplayGunSync(ItemStack stack) {
      if (stack.isEmpty()) {
         return false;
      } else {
         CompoundTag tag = ItemNbt.getTag(stack);
         if (tag != null && tag.getBooleanOr("TaczBridgeProxy", false)) {
            String type = tag.getString("TaczBridgeProxyType").orElse("gun");
            return "gun".equals(type);
         } else {
            return stack.getItem() instanceof AbstractGunItem;
         }
      }
   }

   private static boolean isTaczRelated(ItemStack stack) {
      if (stack.isEmpty()) {
         return false;
      }

      CompoundTag tag = ItemNbt.getTag(stack);
      return tag != null && tag.getBooleanOr("TaczBridgeProxy", false)
         ? true
         : stack.getItem() instanceof AbstractGunItem
            || stack.getItem() instanceof IAmmo
            || stack.getItem() instanceof IAttachment
            || stack.getItem() instanceof MeleeCompatItem
            || stack.getItem() instanceof ThrowableCompatItem
            || stack.getItem() instanceof IBlock;
   }

   @WrapOperation(
      method = "handleCreativeModeItemAdd",
      at = @At(value = "NEW", target = "net/minecraft/network/protocol/game/ServerboundSetCreativeModeSlotPacket")
   )
   private ServerboundSetCreativeModeSlotPacket tacz$wrapCreativeSlotPacket(int slot, ItemStack stack, Operation<ServerboundSetCreativeModeSlotPacket> original) {
      return (ServerboundSetCreativeModeSlotPacket)original.call(new Object[]{slot, ProxyItemStackUtil.toProxyIfNeeded(stack)});
   }

   @WrapOperation(
      method = "handleCreativeModeItemDrop",
      at = @At(value = "NEW", target = "net/minecraft/network/protocol/game/ServerboundSetCreativeModeSlotPacket")
   )
   private ServerboundSetCreativeModeSlotPacket tacz$wrapCreativeDropPacket(int slot, ItemStack stack, Operation<ServerboundSetCreativeModeSlotPacket> original) {
      return (ServerboundSetCreativeModeSlotPacket)original.call(new Object[]{slot, ProxyItemStackUtil.toProxyIfNeeded(stack)});
   }
}
