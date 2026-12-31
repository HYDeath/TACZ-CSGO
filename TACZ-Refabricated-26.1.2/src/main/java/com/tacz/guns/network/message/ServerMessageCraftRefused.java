package com.tacz.guns.network.message;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.gui.GunSmithTableScreen;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;

/** The server did not craft, and says why in words for the player. */
public class ServerMessageCraftRefused implements FabricPacket {
    public static final PacketType<ServerMessageCraftRefused> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_craft_refused"), ServerMessageCraftRefused::new);

    private static final int MAX_TEXT = 4096;

    private final int menuId;
    private final String text;

    public ServerMessageCraftRefused(int menuId, String text) {
        this.menuId = menuId;
        this.text = text;
    }

    public ServerMessageCraftRefused(FriendlyByteBuf buf) {
        this(buf.readVarInt(), buf.readUtf(MAX_TEXT));
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(menuId);
        buf.writeUtf(text, MAX_TEXT);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender responseSender) {
        show(menuId, text);
    }

    @Environment(EnvType.CLIENT)
    private static void show(int containerId, String text) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && player.containerMenu.containerId == containerId && com.tacz.guns.client.compat.TaczClientAccess.screen(Minecraft.getInstance()) instanceof GunSmithTableScreen screen) {
            screen.showRefusal(text);
        }
    }
}
