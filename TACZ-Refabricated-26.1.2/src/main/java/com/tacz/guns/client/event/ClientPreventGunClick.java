package com.tacz.guns.client.event;

import cn.sh1rocu.tacz.api.event.InputEvent;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.compat.lrtactical.MeleeCompatItem;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.builder.GunDurability;
import com.tacz.guns.client.input.InteractKey;
import net.minecraft.resources.Identifier;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

@Environment(EnvType.CLIENT)
public class ClientPreventGunClick {
    public static void onClickInput(InputEvent.InteractionKeyMappingTriggered event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        // 当交互键按下时，允许交互
        if (InteractKey.INTERACT_KEY.isDown() && !event.isAttack()) {
            return;
        }
        // 只要主手有枪，那么禁止交互
        ItemStack itemInHand = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (itemInHand.getItem() instanceof MeleeCompatItem) {
            return;
        }
        IGun mainHandGun = IGun.getIGunOrNull(itemInHand);
        if (mainHandGun != null) {
            if (event.isUseItem() && event.getHand() == InteractionHand.OFF_HAND) {
                event.setSwingHand(false);
                event.setCanceled(true);
                return;
            }
            if (event.isAttack()) {
                event.setSwingHand(false);
                event.setCanceled(true);
                if (GunDurability.isMeleeGun(itemInHand) && canMelee(player)) {
                    IClientPlayerGunOperator.fromLocalPlayer(player).melee();
                }
                return;
            }
            // 右键是开镜，不是交互。工作台、箱子、门只走交互键。
            if (event.isUseItem() && holdsGun(mainHandGun, itemInHand)) {
                event.setSwingHand(false);
                event.setCanceled(true);
                if (GunDurability.isMeleeGun(itemInHand) && canMelee(player)) {
                    IClientPlayerGunOperator.fromLocalPlayer(player).melee();
                }
            }
        }
    }

    private static boolean holdsGun(IGun gun, ItemStack stack) {
        Identifier gunId = gun.getGunId(stack);
        return gunId != null && !DefaultAssets.EMPTY_GUN_ID.equals(gunId);
    }

    private static boolean canMelee(LocalPlayer player) {
        return !player.isSpectator() && !player.isDeadOrDying() && player.getHealth() > 0.0f;
    }
}
