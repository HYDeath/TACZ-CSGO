package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.util.BufUtil;
import com.tacz.guns.GunMod;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import cn.sh1rocu.tacz.api.network.FabricPacket;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import cn.sh1rocu.tacz.api.network.PacketType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

public class ServerMessageLevelUp implements FabricPacket {
    public static final PacketType<ServerMessageLevelUp> TYPE = PacketType.create(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_levelup"), ServerMessageLevelUp::new);

    private final ItemStack gun;
    private final int level;

    public ServerMessageLevelUp(FriendlyByteBuf buf) {
        this(BufUtil.readItem(buf), buf.readInt());
    }

    public ServerMessageLevelUp(ItemStack gun, int level) {
        this.gun = gun;
        this.level = level;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        BufUtil.writeItem(buf, gun);
        buf.writeInt(level);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender responseSender) {
        onLevelUp(this);
    }

    @Environment(EnvType.CLIENT)
    private static void onLevelUp(ServerMessageLevelUp message) {
        /*
         * Reserved protocol from upstream TACZ 1.1.8. There is no GunLevelManager, no experience
         * writer and no server-side sender in either the official 1.20.1 tree or Refabricated
         * 1.21.1, so inventing a toast here would falsely imply that progression exists. Keep the
         * payload decoder for binary/API compatibility, but deliberately perform no client action.
         */
    }

    public ItemStack getGun() {
        return this.gun;
    }

    public int getLevel() {
        return this.level;
    }
}
