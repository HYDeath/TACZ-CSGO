package com.tacz.guns.network.message;

import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.bridge.BridgeBallisticTrailClient;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.gui.GunSmithTableScreen;
import com.tacz.guns.client.particle.BulletHoleParticle;
import com.tacz.guns.inventory.GunSmithTableMenu;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * What some messages do on the client. A dedicated server loads the messages as well, and there every method of theirs
 * is checked but the ones for the client alone. The body of a lambda in such a method is not taken out with it: one that
 * hands on a client class as another one keeps the server from starting.
 */
@Environment(EnvType.CLIENT)
final class OnClient {
    private OnClient() {}

    static void run(ServerMessageOpenWorkbench message) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (minecraft.player == null) return;
            GunSmithTableMenu menu = new GunSmithTableMenu(message.sessionId, minecraft.player.getInventory(), message.blockId);
            minecraft.player.containerMenu = menu;
            TaczClientAccess.setScreen(minecraft, new GunSmithTableScreen(
                    menu, minecraft.player.getInventory(), Component.translatable("block.tacz.gun_smith_table")));
        });
    }

    static void run(ServerMessageBridgeBlockImpacts message) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            ClientLevel level = minecraft.level;
            if (level == null || minecraft.player == null) return;
            // The gun of whoever has shot, which is not always the one in the own hand.
            net.minecraft.resources.Identifier gunId = net.minecraft.resources.Identifier.parse(message.gunId);
            IGun gun = IGun.getIGunOrNull(minecraft.player.getMainHandItem());
            String displayId = gun != null && gun.getGunId(minecraft.player.getMainHandItem()).equals(gunId)
                    ? gun.getGunDisplayId(minecraft.player.getMainHandItem()).toString()
                    : com.tacz.guns.api.DefaultAssets.DEFAULT_GUN_DISPLAY_ID.toString();
            String ammoId = TimelessAPI.getClientGunIndex(gunId)
                    .map(index -> index.getGunData().getAmmoId().toString()).orElse(message.gunId);
            for (ServerMessageBridgeBlockImpacts.Impact impact : message.impacts) {
                if (!level.hasChunkAt(impact.blockPos()) || level.getBlockState(impact.blockPos()).isAir()) continue;
                minecraft.particleEngine.add(new BulletHoleParticle(level, impact.x(), impact.y(), impact.z(), impact.face(), impact.blockPos(),
                        ammoId, message.gunId, displayId));
            }
        });
    }

    static void run(ServerMessageBridgeBallisticTrail message, LocalPlayer player) {
        Minecraft.getInstance().execute(() -> {
            if (Minecraft.getInstance().level == null || player.isRemoved()) return;
            Entity owner = Minecraft.getInstance().level.getEntity(message.shooterEntityId);
            BridgeBallisticTrailClient.enqueue(message.startX, message.startY, message.startZ, message.endX, message.endY, message.endZ,
                    message.duration, message.gravity, message.friction, message.speed, message.gunId, message.gunDisplayId, message.ammoId,
                    new Vec3(message.velocityX, message.velocityY, message.velocityZ), owner, message.rocket);
        });
    }

    static void run(ServerMessageSyncGunPack message, LocalPlayer player) {
        // Network delivery need not be on the client event loop. Cache installation, index rebuilding,
        // and optional recipe-viewer registration all touch client-owned state, so keep their order
        // together on Minecraft's executor.
        Minecraft.getInstance().execute(() -> ServerMessageSyncGunPack.doSync(message,
                player.connection.getConnection() != null && !player.connection.getConnection().isMemoryConnection()));
    }
}
