package com.tacz.guns.network;

import com.tacz.guns.GunMod;
import net.fabricmc.api.EnvType;
import cn.sh1rocu.tacz.api.network.PacketType;
import net.fabricmc.fabric.api.networking.v1.FriendlyByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerLoginConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerLoginNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.NotNull;

import net.minecraft.network.chat.Component;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public class HandshakeNetworking {
    private static final List<PacketInfo<? extends IHandshakeMessage>> HANDSHAKE_PACKETS = new ArrayList<>();
    private static final Map<Identifier, Class<? extends IHandshakeMessage.IResponsePacket>> RES_PACKETS = new HashMap<>();
    private static final ConcurrentHashMap<Object, CompletableFuture<Void>> HANDSHAKE_DONE = new ConcurrentHashMap<>();

    public static void init() {
        ServerLoginConnectionEvents.QUERY_START.register((handler, server, sender, synchronizer) -> {
            if (!HANDSHAKE_PACKETS.isEmpty()) {
                CompletableFuture<Void> done = new CompletableFuture<>();
                HANDSHAKE_DONE.put(handler, done);
                synchronizer.waitFor(done.orTimeout(20, TimeUnit.SECONDS).exceptionally(error -> {
                    GunMod.LOGGER.error("[TACZ-PERF] login handshake timed out after 20s");
                    handler.disconnect(Component.literal("TACZ handshake timed out"));
                    HANDSHAKE_DONE.remove(handler, done);
                    return null;
                }));
            }
            for (PacketInfo<? extends IHandshakeMessage> packetInfo : HANDSHAKE_PACKETS) {
                try {
                    Class<? extends IHandshakeMessage> packetClass = packetInfo.packetClass;
                    IHandshakeMessage packet = packetClass.getDeclaredConstructor().newInstance();
                    // 26.1.2: 登录阶段禁止发送 CustomPayload（PacketSender.sendPacket(payload) 会直接抛
                    // UnsupportedOperationException），必须走 LoginPacketSender 的 (Identifier, FriendlyByteBuf)
                    // 登录查询通道
                    FriendlyByteBuf buf = FriendlyByteBufs.create();
                    packet.write(buf);
                    sender.sendPacket(packetInfo.type.getId(), buf);
                } catch (IllegalAccessException | InvocationTargetException | NoSuchMethodException |
                         InstantiationException e) {
                    GunMod.LOGGER.error("{} Handshake packet processing error", packetInfo.type.getId().toString(), e);
                }
            }

        });
    }

    public static <T extends IHandshakeMessage.IResponsePacket> void register(@NotNull Identifier id, @NotNull Class<T> resPacketClass) {
        RES_PACKETS.put(id, resPacketClass);
    }

    public static <T extends IHandshakeMessage> void register(@NotNull PacketType<T> type, @NotNull Class<T> packetClass) {
        HANDSHAKE_PACKETS.add(new PacketInfo<>(type, packetClass));
        ServerLoginNetworking.registerGlobalReceiver(type.getId(), (server, handler, understood, buf, synchronizer, responseSender) -> {
            if (understood) {
                try {
                    if (buf.readableBytes() > 0) {
                        Identifier packetId = buf.readIdentifier();
                        Class<? extends IHandshakeMessage.IResponsePacket> ackPacketClass = RES_PACKETS.get(packetId);
                        if (ackPacketClass == null) {
                            GunMod.LOGGER.error("{} Is the handshake response packet registered?", packetId.toString());
                            return;
                        }

                        IHandshakeMessage.IResponsePacket packet = ackPacketClass.getDeclaredConstructor().newInstance();
                        packet.read(buf);
                        packet.handle(responseSender);
                        CompletableFuture<Void> done = HANDSHAKE_DONE.remove(handler);
                        if (done != null) {
                            done.complete(null);
                        }
                    }
                } catch (IllegalAccessException | InvocationTargetException | NoSuchMethodException |
                         InstantiationException e) {
                    GunMod.LOGGER.error("Handshake response packet processing error in {}", type.getId().toString(), e);
                }

            }
        });
        if (FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT) {
            NetworkHandler.registerHandshake(type);
        }
    }

    public record PacketInfo<T extends IHandshakeMessage>(PacketType<T> type, Class<T> packetClass) {
        public PacketType<T> type() {
            return this.type;
        }

        public Class<T> packetClass() {
            return this.packetClass;
        }
    }
}
