package cn.sh1rocu.tacz.api.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.NotNull;

/**
 * 26.1.2: Fabric 旧 FabricPacket API 已被 CustomPacketPayload 取代。
 * 此接口保持 TACZ 消息类的旧写法（write + getType），并桥接到新 payload 体系。
 */
public interface FabricPacket extends CustomPacketPayload {
    void write(FriendlyByteBuf buf);

    PacketType<?> getType();

    @Override
    @NotNull
    default CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return getType().payloadType();
    }
}
