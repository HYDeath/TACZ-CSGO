package com.tacz.guns.network;

import cn.sh1rocu.tacz.api.extension.IEntityAdditionalSpawnData;
import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.compat.lrtactical.ClientMessageMeleeAttack;
import com.tacz.guns.compat.lrtactical.ClientMessageThrow;
import com.tacz.guns.compat.lrtactical.ClientMessageBombCancelPlant;
import com.tacz.guns.compat.lrtactical.ClientMessageBombPlant;
import com.tacz.guns.compat.lrtactical.ClientMessageBombDefuse;
import com.tacz.guns.compat.lrtactical.ClientMessageBombCancelDefuse;
import com.tacz.guns.compat.lrtactical.ServerMessageMeleeAttackAccepted;
import com.tacz.guns.network.message.*;
import com.tacz.guns.network.message.event.*;
import com.tacz.guns.network.message.handshake.AcknowledgeC2SPacket;
import com.tacz.guns.network.message.handshake.SyncedEntityDataMappingS2CPacket;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.networking.v1.ClientLoginNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.*;
import net.fabricmc.fabric.mixin.networking.client.accessor.ClientHandshakePacketListenerImplAccessor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

public class NetworkHandler {
    @FunctionalInterface
    public interface C2SHandler<T extends FabricPacket> {
        void handle(T packet, ServerPlayer player, PacketSender responseSender);
    }

    @FunctionalInterface
    public interface S2CHandler<T extends FabricPacket> {
        void handle(T packet, LocalPlayer player, PacketSender responseSender);
    }

    private static final Map<net.minecraft.resources.Identifier, Long> CLIENT_RATE_LIMITS = new HashMap<>();
    private static final long AIM_PACKET_MIN_INTERVAL_MS = 50L;
    private static final long CRAWL_PACKET_MIN_INTERVAL_MS = 100L;

    private static boolean allowClientPacket(net.minecraft.resources.Identifier id, long intervalMs) {
        long now = System.currentTimeMillis();
        synchronized (CLIENT_RATE_LIMITS) {
            Long previous = CLIENT_RATE_LIMITS.get(id);
            if (previous != null && now - previous < intervalMs) {
                return false;
            }
            CLIENT_RATE_LIMITS.put(id, now);
            return true;
        }
    }

    private static <T extends FabricPacket> void registerC2S(PacketType<T> type, C2SHandler<T> handler) {
        PayloadTypeRegistry.serverboundPlay().register(type.payloadType(), type.codec());
        ServerPlayNetworking.registerGlobalReceiver(type.payloadType(),
                (payload, context) -> handler.handle(payload, context.player(), context.responseSender()));
    }

    /**
     * Only a server with the plugins of the matches has something to do with it. A Fabric server and a world of one
     * player do not listen, so {@code canSend} tells whether there are matches.
     */
    private static <T extends FabricPacket> void registerForArena(PacketType<T> type) {
        PayloadTypeRegistry.serverboundPlay().register(type.payloadType(), type.codec());
    }

    private static <T extends FabricPacket> void registerS2CType(PacketType<T> type) {
        PayloadTypeRegistry.clientboundPlay().register(type.payloadType(), type.codec());
    }

    @Environment(EnvType.CLIENT)
    private static <T extends FabricPacket> void registerS2CReceiver(PacketType<T> type, S2CHandler<T> handler) {
        ClientPlayNetworking.registerGlobalReceiver(type.payloadType(),
                (payload, context) -> handler.handle(payload, (LocalPlayer) context.player(), context.responseSender()));
    }

    public static void registerC2SPackets() {
        registerC2S(ClientMessagePlayerShoot.TYPE, ClientMessagePlayerShoot::handle);
        registerC2S(ClientMessageShotAim.TYPE, ClientMessageShotAim::handle);
        registerC2S(ClientMessagePlayerReloadGun.TYPE, ClientMessagePlayerReloadGun::handle);
        registerC2S(ClientMessagePlayerCancelReload.TYPE, ClientMessagePlayerCancelReload::handle);
        registerC2S(ClientMessagePlayerFireSelect.TYPE, ClientMessagePlayerFireSelect::handle);
        registerC2S(ClientMessagePlayerAim.TYPE, ClientMessagePlayerAim::handle);
        registerC2S(ClientMessagePlayerCrawl.TYPE, ClientMessagePlayerCrawl::handle);
        registerC2S(ClientMessagePlayerDrawGun.TYPE, ClientMessagePlayerDrawGun::handle);
        registerC2S(ClientMessageCraft.TYPE, ClientMessageCraft::handle);
        registerForArena(ClientMessageCsgoAction.TYPE);
        registerC2S(ClientMessagePlayerZoom.TYPE, ClientMessagePlayerZoom::handle);
        registerC2S(ClientMessageRefitGun.TYPE, ClientMessageRefitGun::handle);
        registerC2S(ClientMessageUnloadAttachment.TYPE, ClientMessageUnloadAttachment::handle);
        registerC2S(ClientMessagePlayerBoltGun.TYPE, ClientMessagePlayerBoltGun::handle);
        registerC2S(ClientMessagePlayerMelee.TYPE, ClientMessagePlayerMelee::handle);
        registerC2S(ClientMessageMeleeAttack.TYPE, ClientMessageMeleeAttack::handle);
        registerC2S(ClientMessageThrow.TYPE, ClientMessageThrow::handle);
        registerC2S(ClientMessageBombPlant.TYPE, ClientMessageBombPlant::handle);
        registerC2S(ClientMessageBombCancelPlant.TYPE, ClientMessageBombCancelPlant::handle);
        registerC2S(ClientMessageBombDefuse.TYPE, ClientMessageBombDefuse::handle);
        registerC2S(ClientMessageBombCancelDefuse.TYPE, ClientMessageBombCancelDefuse::handle);
        registerForArena(ClientMessageCsgoWalk.TYPE);
        registerForArena(ClientMessageCsgoUse.TYPE);
        registerForArena(ClientMessageCsgoPin.TYPE);
        registerForArena(ClientMessageCsgoPing.TYPE);
        registerForArena(ClientMessageCsgoRadio.TYPE);
        registerForArena(ClientMessageCsgoSilencer.TYPE);
        registerForArena(ClientMessageProxyLaserColor.TYPE);
        registerForArena(ClientMessageCsgoMinimap.TYPE);
        registerC2S(ClientMessageSyncBaseTimestamp.TYPE, ClientMessageSyncBaseTimestamp::handle);
        registerC2S(ClientMessageLaserColor.TYPE, ClientMessageLaserColor::handle);

        // S2C 的 payload 编解码器必须在服务端也注册（发送侧），接收器仅客户端注册
        registerS2CType(ServerMessageSound.TYPE);
        registerS2CType(ServerMessageCraft.TYPE);
        registerS2CType(ServerMessageCraftRefused.TYPE);
        registerS2CType(ServerMessageGunNumbers.TYPE);
        registerS2CType(ServerMessageRefreshRefitScreen.TYPE);
        registerS2CType(ServerMessageOpenWorkbench.TYPE);
        registerS2CType(ServerMessageCsgoSnapshot.TYPE);
        registerS2CType(ServerMessageCsgoMatchHud.TYPE);
        registerS2CType(ServerMessageCsgoKill.TYPE);
        registerS2CType(ServerMessageCsgoResult.TYPE);
        registerS2CType(ServerMessageCsgoMoney.TYPE);
        registerS2CType(ServerMessageC4Sounds.TYPE);
        registerS2CType(ServerMessageCsgoMatchDetails.TYPE);
        registerS2CType(ServerMessageCsgoCalls.TYPE);
        registerS2CType(ServerMessageCsgoDamage.TYPE);
        registerS2CType(ServerMessageCsgoMates.TYPE);
        registerS2CType(ServerMessageCsgoFlashSeen.TYPE);
        registerS2CType(ServerMessageCsgoHurtFrom.TYPE);
        registerS2CType(ServerMessageCsgoPing.TYPE);
        registerS2CType(ServerMessageCsgoRadar.TYPE);
        registerS2CType(ServerMessageCsgoRadarMap.TYPE);
        registerS2CType(ServerMessageCsgoRadarPage.TYPE);
        registerS2CType(ServerMessageFire.TYPE);
        registerS2CType(ServerMessageCsgoShopDetails.TYPE);
        registerS2CType(ServerMessageCsgoRefunds.TYPE);
        registerS2CType(ServerMessageCsgoRoom.TYPE);
        registerS2CType(ServerMessageBridgeBallisticTrail.TYPE);
        registerS2CType(ServerMessageBridgeBlockImpacts.TYPE);
        registerS2CType(ServerMessageBridgeThrowableState.TYPE);
        registerS2CType(ServerMessageSmokeVolumeV1.TYPE);
        registerS2CType(ServerMessageSmokeCells.TYPE);
        registerS2CType(ServerMessageCs2FlashV1.TYPE);
        registerS2CType(ServerMessageBombStateV1.TYPE);
        registerS2CType(ServerMessageCorpseV1.TYPE);
        registerS2CType(ServerMessageBombPlantState.TYPE);
        registerS2CType(ServerMessageSwapItem.TYPE);
        registerS2CType(ServerMessageLevelUp.TYPE);
        registerS2CType(ServerMessageGunHurt.TYPE);
        registerS2CType(ServerMessageGunKill.TYPE);
        registerS2CType(ServerMessageUpdateEntityData.TYPE);
        registerS2CType(ServerMessageSyncGunPack.TYPE);
        registerS2CType(ServerMessageSyncGunPackChunk.TYPE);
        registerS2CType(ServerMessageClientIndexReady.TYPE);
        registerS2CType(ServerMessageMeleeAttackAccepted.TYPE);
        registerS2CType(ServerMessageGunDraw.TYPE);
        registerS2CType(ServerMessageGunFire.TYPE);
        registerS2CType(ServerMessageGunFireSelect.TYPE);
        registerS2CType(ServerMessageGunMelee.TYPE);
        registerS2CType(ServerMessageGunReload.TYPE);
        registerS2CType(ServerMessageGunShoot.TYPE);
        registerS2CType(ServerMessageActionTimeline.TYPE);
        registerS2CType(ServerMessageSyncBaseTimestamp.TYPE);
        PayloadTypeRegistry.clientboundPlay().register(IEntityAdditionalSpawnData.ExtraDataPayload.TYPE, IEntityAdditionalSpawnData.ExtraDataPayload.STREAM_CODEC);

        HandshakeNetworking.register(AcknowledgeC2SPacket.ID, AcknowledgeC2SPacket.class);
        HandshakeNetworking.register(SyncedEntityDataMappingS2CPacket.TYPE, SyncedEntityDataMappingS2CPacket.class);
    }

    @Environment(EnvType.CLIENT)
    public static void registerS2CPackets() {
        ClientPlayNetworking.registerGlobalReceiver(IEntityAdditionalSpawnData.ExtraDataPayload.TYPE, (payload, context) -> {
            Entity entity = Objects.requireNonNull(context.client().level).getEntity(payload.entityId());
            if (entity instanceof IEntityAdditionalSpawnData extra) {
                extra.readSpawnData(payload.toBuf());
            }
        });

        registerS2CReceiver(ServerMessageSound.TYPE, ServerMessageSound::handle);
        registerS2CReceiver(ServerMessageCraft.TYPE, ServerMessageCraft::handle);
        registerS2CReceiver(ServerMessageCraftRefused.TYPE, ServerMessageCraftRefused::handle);
        registerS2CReceiver(ServerMessageGunNumbers.TYPE, ServerMessageGunNumbers::handle);
        registerS2CReceiver(ServerMessageRefreshRefitScreen.TYPE, ServerMessageRefreshRefitScreen::handle);
        registerS2CReceiver(ServerMessageOpenWorkbench.TYPE, ServerMessageOpenWorkbench::handle);
        registerS2CReceiver(ServerMessageCsgoSnapshot.TYPE, ServerMessageCsgoSnapshot::handle);
        registerS2CReceiver(ServerMessageCsgoMatchHud.TYPE, ServerMessageCsgoMatchHud::handle);
        registerS2CReceiver(ServerMessageCsgoKill.TYPE, ServerMessageCsgoKill::handle);
        registerS2CReceiver(ServerMessageCsgoResult.TYPE, ServerMessageCsgoResult::handle);
        registerS2CReceiver(ServerMessageCsgoMoney.TYPE, ServerMessageCsgoMoney::handle);
        registerS2CReceiver(ServerMessageC4Sounds.TYPE, ServerMessageC4Sounds::handle);
        registerS2CReceiver(ServerMessageCsgoMatchDetails.TYPE, ServerMessageCsgoMatchDetails::handle);
        registerS2CReceiver(ServerMessageCsgoCalls.TYPE, ServerMessageCsgoCalls::handle);
        registerS2CReceiver(ServerMessageCsgoDamage.TYPE, ServerMessageCsgoDamage::handle);
        registerS2CReceiver(ServerMessageCsgoMates.TYPE, ServerMessageCsgoMates::handle);
        registerS2CReceiver(ServerMessageCsgoFlashSeen.TYPE, ServerMessageCsgoFlashSeen::handle);
        registerS2CReceiver(ServerMessageCsgoHurtFrom.TYPE, ServerMessageCsgoHurtFrom::handle);
        registerS2CReceiver(ServerMessageCsgoPing.TYPE, ServerMessageCsgoPing::handle);
        registerS2CReceiver(ServerMessageCsgoRadar.TYPE, ServerMessageCsgoRadar::handle);
        registerS2CReceiver(ServerMessageCsgoRadarMap.TYPE, ServerMessageCsgoRadarMap::handle);
        registerS2CReceiver(ServerMessageCsgoRadarPage.TYPE, ServerMessageCsgoRadarPage::handle);
        registerS2CReceiver(ServerMessageFire.TYPE, ServerMessageFire::handle);
        registerS2CReceiver(ServerMessageCsgoShopDetails.TYPE, ServerMessageCsgoShopDetails::handle);
        registerS2CReceiver(ServerMessageCsgoRefunds.TYPE, ServerMessageCsgoRefunds::handle);
        registerS2CReceiver(ServerMessageCsgoRoom.TYPE, ServerMessageCsgoRoom::handle);
        registerS2CReceiver(ServerMessageBridgeBallisticTrail.TYPE, ServerMessageBridgeBallisticTrail::handle);
        registerS2CReceiver(ServerMessageBridgeBlockImpacts.TYPE, ServerMessageBridgeBlockImpacts::handle);
        registerS2CReceiver(ServerMessageBridgeThrowableState.TYPE, ServerMessageBridgeThrowableState::handle);
        registerS2CReceiver(ServerMessageSmokeVolumeV1.TYPE, ServerMessageSmokeVolumeV1::handle);
        registerS2CReceiver(ServerMessageSmokeCells.TYPE, ServerMessageSmokeCells::handle);
        registerS2CReceiver(ServerMessageCs2FlashV1.TYPE, ServerMessageCs2FlashV1::handle);
        registerS2CReceiver(ServerMessageBombStateV1.TYPE, ServerMessageBombStateV1::handle);
        registerS2CReceiver(ServerMessageCorpseV1.TYPE, ServerMessageCorpseV1::handle);
        registerS2CReceiver(ServerMessageBombPlantState.TYPE, ServerMessageBombPlantState::handle);
        registerS2CReceiver(ServerMessageSwapItem.TYPE, ServerMessageSwapItem::handle);
        registerS2CReceiver(ServerMessageLevelUp.TYPE, ServerMessageLevelUp::handle);
        registerS2CReceiver(ServerMessageGunHurt.TYPE, ServerMessageGunHurt::handle);
        registerS2CReceiver(ServerMessageGunKill.TYPE, ServerMessageGunKill::handle);
        registerS2CReceiver(ServerMessageUpdateEntityData.TYPE, ServerMessageUpdateEntityData::handle);
        registerS2CReceiver(ServerMessageSyncGunPack.TYPE, ServerMessageSyncGunPack::handle);
        registerS2CReceiver(ServerMessageSyncGunPackChunk.TYPE, ServerMessageSyncGunPackChunk::handle);
        registerS2CReceiver(ServerMessageClientIndexReady.TYPE, ServerMessageClientIndexReady::handle);
        registerS2CReceiver(ServerMessageMeleeAttackAccepted.TYPE, ServerMessageMeleeAttackAccepted::handle);
        registerS2CReceiver(ServerMessageGunDraw.TYPE, ServerMessageGunDraw::handle);
        registerS2CReceiver(ServerMessageGunFire.TYPE, ServerMessageGunFire::handle);
        registerS2CReceiver(ServerMessageGunFireSelect.TYPE, ServerMessageGunFireSelect::handle);
        registerS2CReceiver(ServerMessageGunMelee.TYPE, ServerMessageGunMelee::handle);
        registerS2CReceiver(ServerMessageGunReload.TYPE, ServerMessageGunReload::handle);
        registerS2CReceiver(ServerMessageGunShoot.TYPE, ServerMessageGunShoot::handle);
        registerS2CReceiver(ServerMessageActionTimeline.TYPE, ServerMessageActionTimeline::handle);
        registerS2CReceiver(ServerMessageSyncBaseTimestamp.TYPE, ServerMessageSyncBaseTimestamp::handle);
    }

    @Environment(EnvType.CLIENT)
    static <T extends IHandshakeMessage> void registerHandshake(PacketType<T> type) {
        ClientLoginNetworking.registerGlobalReceiver(type.getId(), (client, handler, buf, listenerAdder) -> {
            T packet = type.read(buf);
            Connection connection = ((ClientHandshakePacketListenerImplAccessor) handler).getConnection();
            IHandshakeMessage.IResponsePacket responsePacket = packet.handle(connection, listenerAdder);
            FriendlyByteBuf response = FriendlyByteBufs.create();
            if (responsePacket != null) {
                response.writeIdentifier(responsePacket.getId());
                responsePacket.write(response);
            }
            return CompletableFuture.completedFuture(response);
        });
    }

    /** Every packet of the client goes this way. While a proxy changes the server there is no game to send it to. */
    public static <T extends FabricPacket> void sendToServer(T packet) {
        if (net.minecraft.client.Minecraft.getInstance().getConnection() == null) return;
        ClientPlayNetworking.send(packet);
    }

    public static <T extends FabricPacket> boolean sendToServerRateLimited(T packet, long intervalMs) {
        if (!allowClientPacket(packet.getType().getId(), intervalMs)) {
            return false;
        }
        sendToServer(packet);
        return true;
    }


    public static <T extends FabricPacket> void sendToClientPlayer(T packet, ServerPlayer player) {
        ServerPlayNetworking.send(player, packet);
    }

    public static <T extends FabricPacket> void sendToTrackingEntity(T packet, Entity entity) {
        for (ServerPlayer player : PlayerLookup.tracking(entity)) {
            ServerPlayNetworking.send(player, packet);
        }
        if (entity instanceof ServerPlayer serverPlayer) {
            ServerPlayNetworking.send(serverPlayer, packet);
        }
    }

    public static <T extends FabricPacket> void sendToDimension(T packet, Entity entity) {
        if (entity.level() instanceof ServerLevel serverLevel) {
            for (ServerPlayer player : PlayerLookup.level(serverLevel)) {
                ServerPlayNetworking.send(player, packet);
            }
        }
    }

    public static <T extends FabricPacket> void sendToAllPlayers(T packet, MinecraftServer server) {
        for (ServerPlayer player : PlayerLookup.all(server)) {
            ServerPlayNetworking.send(player, packet);
        }
    }
}
