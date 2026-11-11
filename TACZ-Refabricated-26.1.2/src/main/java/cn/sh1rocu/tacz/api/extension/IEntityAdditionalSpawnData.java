package cn.sh1rocu.tacz.api.extension;

import com.tacz.guns.GunMod;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.NotNull;

import java.util.List;

// Porting_Lib
public interface IEntityAdditionalSpawnData {
    void readSpawnData(FriendlyByteBuf buf);

    void writeSpawnData(FriendlyByteBuf buf);

    @SuppressWarnings("unchecked")
    static Packet<ClientGamePacketListener> getEntitySpawningPacket(Entity entity, Packet<ClientGamePacketListener> base) {
        if (entity instanceof IEntityAdditionalSpawnData extra) {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            extra.writeSpawnData(buf);
            byte[] data = new byte[buf.readableBytes()];
            buf.readBytes(data);
            ExtraDataPayload payload = new ExtraDataPayload(entity.getId(), data);
            // 26.1.2: 附加数据打包成 CustomPayload，与原始 spawn 包捆绑发送
            return (Packet<ClientGamePacketListener>) (Packet<?>) new ClientboundBundlePacket(List.of(
                    (Packet<? super ClientGamePacketListener>) (Packet<?>) base,
                    (Packet<? super ClientGamePacketListener>) (Packet<?>) new net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket(payload)
            ));
        }
        return base;
    }

    record ExtraDataPayload(int entityId, byte[] data) implements CustomPacketPayload {
        public static final Identifier ID = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "extra_spawn_data");
        public static final CustomPacketPayload.Type<ExtraDataPayload> TYPE = new CustomPacketPayload.Type<>(ID);
        public static final StreamCodec<FriendlyByteBuf, ExtraDataPayload> STREAM_CODEC = StreamCodec.of(
                (buf, payload) -> {
                    buf.writeVarInt(payload.entityId);
                    buf.writeByteArray(payload.data);
                },
                buf -> new ExtraDataPayload(buf.readVarInt(), buf.readByteArray())
        );

        @Override
        @NotNull
        public CustomPacketPayload.Type<ExtraDataPayload> type() {
            return TYPE;
        }
        public FriendlyByteBuf toBuf() {
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            buf.writeBytes(data);
            return buf;
        }
    }
}
