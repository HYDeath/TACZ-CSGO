package com.tacz.guns.compat.lrtactical;

import cn.sh1rocu.tacz.compat.YsmActionBridge;
import cn.sh1rocu.tacz.api.event.InputEvent;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.input.InteractKey;
import com.tacz.guns.network.NetworkHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

public final class MeleeCompatClient {
    private static int nextSequence;
    private static int lastAcceptedSequence;
    private static long nextRequestAt;
    private static long lastCooldownMs;
    private static int lastLocallyAnimatedSequence;
    private static boolean leftWasDown;
    private static boolean rightWasDown;

    private MeleeCompatClient() {}

    public static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || cannotMelee(player) || (!event.isAttack() && !event.isUseItem())) return;
        if (!MeleeCompatItem.isCompatItem(player.getMainHandItem())) return;
        if (event.isUseItem() && InteractKey.ownClick(event.getHand())) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if (event.isUseItem()) {
            return;
        }
        if (!leftWasDown) {
            melee(MeleeAction.LEFT);
        }
        leftWasDown = true;
    }

    public static void tick() {
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        if (player == null || cannotMelee(player) || !MeleeCompatItem.isCompatItem(player.getMainHandItem())
                || client.options == null) {
            leftWasDown = false;
            rightWasDown = false;
            return;
        }
        boolean attack = client.options.keyAttack.isDown();
        boolean use = client.options.keyUse.isDown();
        boolean leftEdge = attack && !leftWasDown;
        boolean rightEdge = use && !rightWasDown;
        leftWasDown = attack;
        rightWasDown = use;
        if (System.currentTimeMillis() < nextRequestAt) return;
        if (attack && (leftEdge || !rightEdge)) {
            melee(MeleeAction.LEFT);
        } else if (use) {
            melee(MeleeAction.RIGHT);
        }
    }

    public static boolean melee(MeleeAction action) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || cannotMelee(player) || !MeleeCompatItem.isCompatStack(player.getMainHandItem())) return false;
        var assets = com.tacz.guns.resource.CommonAssetsManager.get();
        if (assets == null) return false;
        MeleeCompatData data = assets.getMeleeIndex(
                ((MeleeCompatItem) player.getMainHandItem().getItem()).getGunId(player.getMainHandItem()));
        if (data == null || data.data() == null) return false;
        MeleeCompatData.Attack attack = data.data().attack().get(action, 0);
        if (attack == null) return false;
        long now = System.currentTimeMillis();
        if (now < nextRequestAt) return true;
        if (!com.tacz.guns.csgo.client.MatchDraw.ready(player)) return false;
        // 与 Bridge 的 KnifeDamage 间隔一致：轻击 0.5 秒、重击 1 秒。对局内固定用这组数值，
        // 对局外枪包自带的冷却只能更慢，不能更快。
        long localCooldown = action == MeleeAction.LEFT ? 500L : 1000L;
        if (!com.tacz.guns.csgo.client.CsgoNametagHider.matchActive()) {
            localCooldown = Math.max(localCooldown, attack.cooldown() * 50L);
        }
        nextRequestAt = now + localCooldown;
        lastCooldownMs = localCooldown;
        YsmActionBridge.mark(player, action == MeleeAction.LEFT ? "melee_left" : "melee_right",
                Math.max(250L, localCooldown));

        ItemStack stack = player.getMainHandItem();
        TimelessAPI.getGunDisplay(stack)
                .map(display -> display.getAnimationStateMachine())
                .ifPresent(machine -> machine.trigger(
                        action == MeleeAction.LEFT ? "attack_left" : "attack_right"));

        int sequence = ++nextSequence;
        lastLocallyAnimatedSequence = sequence;
        com.tacz.guns.network.message.ClientMessageShotAim.send(player);
        NetworkHandler.sendToServer(new ClientMessageMeleeAttack(sequence, action, attack.delay(), attack.cooldown()));
        return true;
    }

    public static float cooldownProgress() {
        if (lastCooldownMs <= 0L) return 0.0f;
        long remain = nextRequestAt - System.currentTimeMillis();
        if (remain <= 0L) return 0.0f;
        return Math.min(1.0f, remain / (float) lastCooldownMs);
    }

    static boolean accept(int sequence) {
        if (sequence <= lastAcceptedSequence) return false;
        lastAcceptedSequence = sequence;
        return true;
    }

    static boolean wasLocallyAnimated(int sequence) {
        return sequence == lastLocallyAnimatedSequence;
    }

    static boolean cannotMelee(LocalPlayer player) {
        return player.isSpectator() || player.isDeadOrDying() || player.getHealth() <= 0.0f;
    }

    public static void clear() {
        nextSequence = 0;
        lastAcceptedSequence = 0;
        lastLocallyAnimatedSequence = 0;
        nextRequestAt = 0L;
        lastCooldownMs = 0L;
        leftWasDown = false;
        rightWasDown = false;
    }
}
