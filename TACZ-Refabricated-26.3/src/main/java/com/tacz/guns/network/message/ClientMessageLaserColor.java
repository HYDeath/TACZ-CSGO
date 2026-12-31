package com.tacz.guns.network.message;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.nbt.AttachmentItemDataAccessor;
import cn.sh1rocu.tacz.api.network.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import cn.sh1rocu.tacz.api.network.PacketType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;

public class ClientMessageLaserColor implements FabricPacket {
    public static final PacketType<ClientMessageLaserColor> TYPE = PacketType.create(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_laser_color"), ClientMessageLaserColor::new);

    private final Map<AttachmentType, Integer> colorMap = new HashMap<>();
    private boolean applyGunColor = false;
    private int gunColor = 0;

    private int gunSlotIndex = -1;

    private ClientMessageLaserColor() {

    }

    public ClientMessageLaserColor(FriendlyByteBuf buf) {
        // 26.3: FriendlyByteBuf#readMap/writeMap 已移除，手写「varint 长度 + 逐条」循环，
        // 线格式与 26.2 的 readMap/writeMap 一致。
        int colorCount = buf.readVarInt();
        for (int i = 0; i < colorCount; i++) {
            AttachmentType type = buf.readEnum(AttachmentType.class);
            this.colorMap.put(type, buf.readInt());
        }
        this.applyGunColor = buf.readBoolean();
        this.gunColor = buf.readInt();
        this.gunSlotIndex = buf.readInt();
    }

    public ClientMessageLaserColor(@NotNull ItemStack gun, int gunSlotIndex) {
        if (gun.getItem() instanceof IGun iGun) {
            for (AttachmentType type : AttachmentType.values()) {
                ItemStack attachment = iGun.getAttachment(gun, type);
                if (attachment.getItem() instanceof IAttachment iAttachment) {
                    if (iAttachment.hasCustomLaserColor(attachment)) {
                        colorMap.put(type, iAttachment.getLaserColor(attachment));
                    }
                }
            }
            if (iGun.hasCustomLaserColor(gun)) {
                this.gunColor = iGun.getLaserColor(gun);
                this.applyGunColor = true;
            }
            this.gunSlotIndex = gunSlotIndex;
        }
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(colorMap.size());
        for (Map.Entry<AttachmentType, Integer> entry : colorMap.entrySet()) {
            buf.writeEnum(entry.getKey());
            buf.writeInt(entry.getValue());
        }
        buf.writeBoolean(applyGunColor);
        buf.writeInt(gunColor);
        buf.writeInt(gunSlotIndex);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    public void handle(ServerPlayer player, PacketSender responseSender) {
        if (gunSlotIndex < 0) {
            return;
        }
        Inventory inventory = player.getInventory();
        ItemStack gunItem = inventory.getItem(gunSlotIndex);
        IGun iGun = IGun.getIGunOrNull(gunItem);
        if (iGun != null) {
            for (var entry : colorMap.entrySet()) {
                AttachmentType type = entry.getKey();
                int color = entry.getValue();
                CompoundTag attachment = iGun.getAttachmentTag(gunItem, type);
                if (attachment != null) {
                    AttachmentItemDataAccessor.setLaserColorToTag(attachment, color);
                    iGun.setAttachmentTag(gunItem, type, attachment);
                }
            }
            if (applyGunColor) {
                iGun.setLaserColor(gunItem, gunColor);
            }
        }
    }
}
