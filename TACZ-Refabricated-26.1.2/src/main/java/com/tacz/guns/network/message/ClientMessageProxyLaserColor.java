package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.EnumMap;
import java.util.Map;

/**
 * C2S to a server with the Bridge: the colours that were chosen for the lasers on the gun in the hand. It has a name of
 * its own, because a server that listens to {@link ClientMessageLaserColor} is taken for one that has our items.
 */
public record ClientMessageProxyLaserColor(Map<AttachmentType, Integer> colors) implements FabricPacket {
    public static final PacketType<ClientMessageProxyLaserColor> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "c2s_proxy_laser_color"), ClientMessageProxyLaserColor::new);

    public ClientMessageProxyLaserColor(FriendlyByteBuf buf) { this(read(buf)); }

    private static Map<AttachmentType, Integer> read(FriendlyByteBuf buf) {
        Map<AttachmentType, Integer> colors = new EnumMap<>(AttachmentType.class);
        for (int left = buf.readUnsignedByte(); left > 0; left--) colors.put(buf.readEnum(AttachmentType.class), buf.readInt());
        return colors;
    }

    /** Of all attachments that have a colour of their own. */
    public static ClientMessageProxyLaserColor of(ItemStack stack, IGun gun) {
        Map<AttachmentType, Integer> colors = new EnumMap<>(AttachmentType.class);
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) continue;
            ItemStack attachment = gun.getAttachment(stack, type);
            if (attachment.getItem() instanceof IAttachment part && part.hasCustomLaserColor(attachment)) colors.put(type, part.getLaserColor(attachment) & 0xFFFFFF);
        }
        return new ClientMessageProxyLaserColor(colors);
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeByte(colors.size());
        colors.forEach((type, color) -> {
            buf.writeEnum(type);
            buf.writeInt(color);
        });
    }

    @Override
    public PacketType<?> getType() { return TYPE; }
}
