package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.resource.modifier.AttachmentPropertyManager;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

public class ClientMessageUnloadAttachment implements FabricPacket {
   public static final PacketType<ClientMessageUnloadAttachment> TYPE = PacketType.create(
      Identifier.fromNamespaceAndPath("tacz", "c2s_unload_attachment"), ClientMessageUnloadAttachment::new
   );
   private final int gunSlotIndex;
   private final AttachmentType attachmentType;

   public ClientMessageUnloadAttachment(FriendlyByteBuf buf) {
      this(buf.readInt(), (AttachmentType)buf.readEnum(AttachmentType.class));
   }

   public ClientMessageUnloadAttachment(int gunSlotIndex, AttachmentType attachmentType) {
      this.gunSlotIndex = gunSlotIndex;
      this.attachmentType = attachmentType;
   }

   @Override
   public void write(FriendlyByteBuf buf) {
      buf.writeInt(this.gunSlotIndex);
      buf.writeEnum(this.attachmentType);
   }

   @Override
   public PacketType<?> getType() {
      return TYPE;
   }

   public void handle(ServerPlayer player, PacketSender responseSender) {
      Inventory inventory = player.getInventory();
      ItemStack gunItem = inventory.getItem(this.gunSlotIndex);
      IGun iGun = IGun.getIGunOrNull(gunItem);
      if (iGun != null) {
         if (iGun.hasAttachmentLock(gunItem)) {
            return;
         }

         ItemStack attachmentItem = iGun.getAttachment(gunItem, this.attachmentType);
         if (!attachmentItem.isEmpty()) {
            iGun.unloadAttachment(gunItem, this.attachmentType);
            if (!iGun.getAttachment(gunItem, this.attachmentType).isEmpty()) {
               return;
            }

            if (!inventory.add(attachmentItem)) {
               player.drop(attachmentItem, false);
            }

            AttachmentPropertyManager.postChangeEvent(player, gunItem);
            if (this.attachmentType == AttachmentType.EXTENDED_MAG) {
               iGun.dropAllAmmo(player, gunItem);
            }

            player.inventoryMenu.broadcastChanges();
            NetworkHandler.sendToClientPlayer(new ServerMessageRefreshRefitScreen(), player);
         }
      }
   }
}
