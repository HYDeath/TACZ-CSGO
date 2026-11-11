package cn.sh1rocu.tacz.api.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.function.Function;

/**
 * 26.1.2 桥接：旧 Fabric PacketType -> CustomPacketPayload.Type + StreamCodec。
 */
@SuppressWarnings("unchecked")
public final class PacketType<T extends FabricPacket> {
    private final CustomPacketPayload.Type<T> payloadType;
    private final StreamCodec<FriendlyByteBuf, T> codec;

    private PacketType(Identifier id, Function<FriendlyByteBuf, T> reader) {
        this.payloadType = new CustomPacketPayload.Type<>(id);
        this.codec = StreamCodec.of((buf, packet) -> packet.write(buf), reader::apply);
    }

    public static <T extends FabricPacket> PacketType<T> create(Identifier id, Function<FriendlyByteBuf, T> reader) {
        return new PacketType<>(id, reader);
    }

    public CustomPacketPayload.Type<T> payloadType() {
        return payloadType;
    }

    public StreamCodec<FriendlyByteBuf, T> codec() {
        return codec;
    }

    public Identifier getId() {
        return payloadType.id();
    }

    public T read(FriendlyByteBuf buf) {
        return codec.decode(buf);
    }
}
