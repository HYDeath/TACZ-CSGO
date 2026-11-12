package com.tacz.guns.network.message;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.resource.modifier.AttachmentPropertyManager;
import cn.sh1rocu.tacz.api.network.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import cn.sh1rocu.tacz.api.network.PacketType;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.util.Prediction;

public class ClientMessageUnloadAttachment implements FabricPacket {
    public static final PacketType<ClientMessageUnloadAttachment> TYPE = PacketType.create(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_unload_attachment"), ClientMessageUnloadAttachment::new);

    private final int gunSlotIndex;
    private final AttachmentType attachmentType;

    public ClientMessageUnloadAttachment(FriendlyByteBuf buf) {
        this(buf.readInt(), buf.readEnum(AttachmentType.class));
    }

    public ClientMessageUnloadAttachment(int gunSlotIndex, AttachmentType attachmentType) {
        this.gunSlotIndex = gunSlotIndex;
        this.attachmentType = attachmentType;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeInt(gunSlotIndex);
        buf.writeEnum(attachmentType);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public void handle(ServerPlayer player, PacketSender responseSender) {
        Inventory inventory = player.getInventory();
        ItemStack gunItem = inventory.getItem(gunSlotIndex);
        IGun iGun = IGun.getIGunOrNull(gunItem);
        if (iGun != null) {
            // 服务端校验配件锁
            if (iGun.hasAttachmentLock(gunItem)) {
                return;
            }
            ItemStack attachmentItem = iGun.getAttachment(gunItem, attachmentType);
            if (!attachmentItem.isEmpty()) {
                iGun.unloadAttachment(gunItem, attachmentType);
                if (!iGun.getAttachment(gunItem, attachmentType).isEmpty()) {
                    return;
                }
                if (!inventory.add(attachmentItem)) {
                    // 背包放不下 -> 掉在地上，不能让配件蒸发
                    // 26.3: drop(ItemStack, boolean) 已删，第三参 Prediction 必填。
                    // 这里是服务端处理 C2S 包的路径，客户端并未预测这次掉落，
                    // 故用 SERVER_ONLY（与 vanilla AbstractContainerMenu:616 的
                    // 服务端善后掉落同档；PREDICTED 是给「客户端已自行演算过」的
                    // 操作用的，用错会让 LivingEntity#drop 少发一次挥手同步）。
                    player.drop(attachmentItem, false, Prediction.SERVER_ONLY);
                }
                // 刷新配件数据
                AttachmentPropertyManager.postChangeEvent(player, gunItem);
                // 如果卸载的是扩容弹匣，吐出所有子弹
                if (attachmentType == AttachmentType.EXTENDED_MAG) {
                    iGun.dropAllAmmo(player, gunItem);
                }
                player.inventoryMenu.broadcastChanges();
                NetworkHandler.sendToClientPlayer(new ServerMessageRefreshRefitScreen(), player);
            }
        }
    }
}
