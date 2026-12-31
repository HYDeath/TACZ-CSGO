package com.tacz.guns.client.input;

import cn.sh1rocu.tacz.util.ItemNbt;
import com.tacz.guns.compat.lrtactical.C4Variants;
import com.tacz.guns.compat.lrtactical.ClientMessageBombCancelPlant;
import com.tacz.guns.compat.lrtactical.ClientMessageBombPlant;
import com.tacz.guns.compat.lrtactical.ThrowableCompatData;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.util.InputExtraCheck;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Hold left-click, in a match also the use key, with C4 to plant. Movement stays free until the server
 * actually starts the plant, so a player can walk onto site while holding.
 */
@Environment(EnvType.CLIENT)
public final class BombPlantClient {
    /** The server says nothing when it refuses this one. */
    private static final int WITH_USE_KEY = 1;

    private static boolean holding;
    private static boolean serverPlanting;
    private static int retryTicks;

    private BombPlantClient() {}

    public static boolean isHolding() {
        return holding;
    }

    public static boolean shouldRootMovement() {
        return serverPlanting;
    }

    public static void setServerPlanting(boolean planting) {
        serverPlanting = planting;
        if (!planting) retryTicks = 0;
    }

    public static void endTick(Minecraft client) {
        LocalPlayer player = client.player;
        boolean can = InputExtraCheck.isInGame() && canHoldPlant(client, player);
        boolean attack = can && client.options.keyAttack.isDown();
        // The use key plants, too, unless it takes up what lies there.
        boolean down = attack || can && com.tacz.guns.csgo.client.CsgoUseKey.plants(client);
        if (down && !holding) {
            holding = true;
            retryTicks = 0;
            NetworkHandler.sendToServer(new ClientMessageBombPlant(attack ? 0 : WITH_USE_KEY));
        } else if (holding && !down) {
            holding = false;
            serverPlanting = false;
            retryTicks = 0;
            NetworkHandler.sendToServer(new ClientMessageBombCancelPlant());
        } else if (holding && !serverPlanting) {
            retryTicks++;
            if (retryTicks >= 5) {
                retryTicks = 0;
                NetworkHandler.sendToServer(new ClientMessageBombPlant(attack ? 0 : WITH_USE_KEY));
            }
        }
        if (shouldRootMovement()) {
            rootInput(player);
        }
    }

    public static void rootInput(LocalPlayer player) {
        if (player == null || player.input == null) return;
        ClientInput input = player.input;
        Input keys = input.keyPresses;
        boolean shift = keys != null && keys.shift();
        input.keyPresses = new Input(false, false, false, false, false, shift, false);
        Vec3 motion = player.getDeltaMovement();
        player.setDeltaMovement(0.0, motion.y, 0.0);
        player.setSprinting(false);
        player.jumping = false;
    }

    private static boolean canHoldPlant(Minecraft client, LocalPlayer player) {
        if (client == null || com.tacz.guns.client.compat.TaczClientAccess.screen(client) != null || player == null) return false;
        if (player.isSpectator() || player.getHealth() <= 0.0f) return false;
        if (CsgoMatchHudState.freezeLocked()) return false;
        return holdingC4(player) && com.tacz.guns.csgo.client.MatchDraw.ready(player);
    }

    private static boolean holdingC4(LocalPlayer player) {
        Identifier id = throwableId(player.getMainHandItem());
        if (id == null) return false;
        if (C4Variants.isC4Family(id)) {
            return true;
        }
        ThrowableCompatData data = CommonAssetsManager.get().getThrowableIndex(id);
        return data != null && "lrtactical:sticky".equals(data.type());
    }

    private static Identifier throwableId(ItemStack stack) {
        if (stack.getItem() instanceof ThrowableCompatItem item) {
            return item.getThrowableId(stack);
        }
        CompoundTag tag = ItemNbt.getTag(stack);
        if (tag == null) return null;
        String raw = tag.getStringOr(ThrowableCompatItem.THROWABLE_ID_TAG, "");
        if (raw.isBlank()) raw = tag.getStringOr(ThrowableCompatItem.UPSTREAM_THROWABLE_ID_TAG, "");
        Identifier id = Identifier.tryParse(raw);
        return ThrowableCompatItem.LEGACY_C4_ID.equals(id) ? ThrowableCompatItem.C4_ID : id;
    }
}
