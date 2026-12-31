package com.tacz.guns.client.input;

import cn.sh1rocu.tacz.api.event.InputEvent;
import cn.sh1rocu.tacz.util.ItemNbt;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.item.GunSmithTableItem;
import com.tacz.guns.config.util.InteractKeyConfigRead;
import com.tacz.guns.csgo.client.CsgoMapUse;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Display;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import static com.tacz.guns.util.InputExtraCheck.isInGame;

@Environment(EnvType.CLIENT)
public class InteractKey {
    public static final KeyMapping INTERACT_KEY = TaczKeys.create("key.tacz.interact.desc", "key.keyboard.o");

    /** The key's own click is running. Its event comes before the key counts as held. */
    private static boolean clicking;
    /** The event of the keyboard that is running has used a block or an entity. */
    private static boolean usedByPress;

    /**
     * Whether a use click may reach blocks and entities although a gun is in the hand. The key's own click is for what is
     * in front only: it does not go on to throw or place what is in the other hand.
     */
    public static boolean allowsUse(InteractionHand hand) {
        return clicking ? ownClick(hand) : INTERACT_KEY.isDown();
    }

    /** The click that the key itself makes, not one of the mouse while the key is held. */
    public static boolean ownClick(InteractionHand hand) {
        return clicking && hand == InteractionHand.MAIN_HAND;
    }

    /** Vanilla 26.3 opens its friends screen with the same key. A press that has used something does not open it as well. */
    public static boolean usedByPress() {
        return usedByPress;
    }

    private static void use(Minecraft mc) {
        usedByPress = true;
        clicking = true;
        try {
            mc.startUseItem();
        } finally {
            clicking = false;
        }
    }

    public static void onInteractKeyPress(InputEvent.Key event) {
        usedByPress = false;
        if (isInGame() && event.isPress() && INTERACT_KEY.matches(new KeyEvent(event.getKey(), event.getScanCode(), event.getModifiers()))) {
            doInteractLogic();
        }
    }

    public static void onInteractMousePress(InputEvent.MouseButton.Post event) {
        if (isInGame() && event.isPress() && INTERACT_KEY.matchesMouse(new MouseButtonEvent(0, 0, new MouseButtonInfo(event.getButton(), event.getModifiers())))) {
            doInteractLogic();
            usedByPress = false;
        }
    }

    public static boolean onInteractControllerPress(boolean isPress) {
        if (isInGame() && isPress) {
            Minecraft mc = Minecraft.getInstance();
            LocalPlayer player = mc.player;
            if (player == null || player.isSpectator()) {
                return false;
            }
            if (!IGun.mainHandHoldGun(player)) {
                return false;
            }
            HitResult hitResult = mc.hitResult;
            if (hitResult == null) {
                return false;
            }
            if (hitResult instanceof BlockHitResult blockHitResult) {
                interactBlock(blockHitResult, player, mc);
                usedByPress = false;
                return true;
            }
            if (hitResult instanceof EntityHitResult entityHitResult) {
                interactEntity(entityHitResult, mc);
                usedByPress = false;
                return true;
            }
        }
        return false;
    }

    private static void doInteractLogic() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || player.isSpectator()) {
            return;
        }
        if (!IGun.mainHandHoldGun(player)) {
            return;
        }
        HitResult hitResult = mc.hitResult;
        if (hitResult == null) {
            return;
        }
        if (hitResult instanceof BlockHitResult blockHitResult) {
            interactBlock(blockHitResult, player, mc);
            return;
        }
        if (hitResult instanceof EntityHitResult entityHitResult) {
            interactEntity(entityHitResult, mc);
        }
    }

    private static void interactBlock(BlockHitResult blockHitResult, LocalPlayer player, Minecraft mc) {
        BlockPos blockPos = blockHitResult.getBlockPos();
        BlockState block = player.level().getBlockState(blockPos);
        if (!CsgoMapUse.usable(block)) return;
        if (InteractKeyConfigRead.canInteractBlock(block) || isProxyWorkbench(player, blockPos)) {
            use(mc);
        }
    }

    /** Barrier footprint of a TACZ proxy workbench. Right-click while holding a gun does not open it. */
    public static boolean isProxyWorkbench(LocalPlayer player, BlockPos pos) {
        if (player == null || pos == null || !player.level().getBlockState(pos).is(Blocks.BARRIER)) {
            return false;
        }
        AABB box = new AABB(pos).inflate(1.6, 1.6, 1.6);
        for (Display.ItemDisplay display : player.level().getEntitiesOfClass(Display.ItemDisplay.class, box)) {
            ItemStack shown = display.getSlot(0).get();
            if (shown.getItem() instanceof GunSmithTableItem) {
                return true;
            }
            CompoundTag tag = ItemNbt.readTag(shown);
            if (tag != null && !tag.getString("BlockId").orElse("").isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static void interactEntity(EntityHitResult entityHitResult, Minecraft mc) {
        Entity entity = entityHitResult.getEntity();
        if (CsgoMapUse.usableEntities() && InteractKeyConfigRead.canInteractEntity(entity)) {
            use(mc);
        }
    }
}