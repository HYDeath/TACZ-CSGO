package com.tacz.guns.compat.lrtactical;

import cn.sh1rocu.tacz.api.event.InputEvent;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.input.BombDefuseClient;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoNametagHider;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessageCsgoPin;
import com.tacz.guns.resource.CommonAssetsManager;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;

/** Throws LR Tactical throwables: in a match on release as in CS2, outside at once with the click. */
public final class ThrowableCompatClient {
    /** The server refuses a second grenade of the same kind for this long in a match. */
    private static final long MATCH_COOLDOWN_MS = 1_000L;
    private static final long CLICK_DEBOUNCE_MS = 100L;

    private static final GrenadePull PULL = new GrenadePull();
    private static long nextThrowAt;
    private static Identifier lastThrown;
    /** What the server knows about the pin. */
    private static boolean told;

    private ThrowableCompatClient() {}

    public static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack() && !event.isUseItem()) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !(player.getMainHandItem().getItem() instanceof ThrowableCompatItem item)) return;
        Identifier id = item.getThrowableId(player.getMainHandItem());
        ThrowableCompatData data = CommonAssetsManager.get().getThrowableIndex(id);
        if (data == null) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if ("lrtactical:sticky".equals(data.type())) return;
        long now = System.currentTimeMillis();
        if (CsgoNametagHider.matchActive()) {
            // A click can be over before the next tick looks at the buttons.
            if (mayPull(player, id, now)) PULL.press(id, player.getInventory().getSelectedSlot(), event.isUseItem());
            return;
        }
        if (now < nextThrowAt) return;
        nextThrowAt = now + Math.max(CLICK_DEBOUNCE_MS, data.data().cooldown() * 50L);
        ThrowableCompatRuntime.throwItemClient(player, player.getMainHandItem(), data, ThrowForce.speed(event.isUseItem()));
    }

    private static boolean mayPull(LocalPlayer player, Identifier id, long now) {
        return (now >= nextThrowAt || !id.equals(lastThrown)) && com.tacz.guns.csgo.client.MatchDraw.ready(player);
    }

    /** Lets a grenade go once the buttons are up. Another weapon, a menu, a dead thrower or E keep it in the hand. */
    public static void tick(Minecraft client) {
        LocalPlayer player = client.player;
        Identifier id = null;
        ThrowableCompatData data = null;
        if (player != null && CsgoNametagHider.matchActive() && player.getMainHandItem().getItem() instanceof ThrowableCompatItem item
                && TaczClientAccess.screen(client) == null && !player.isSpectator() && !player.isDeadOrDying()
                && !BombDefuseClient.isHolding()) {
            id = item.getThrowableId(player.getMainHandItem());
            data = CommonAssetsManager.get().getThrowableIndex(id);
        }
        boolean left = client.options.keyAttack.isDown();
        boolean right = client.options.keyUse.isDown();
        if (data == null || "lrtactical:sticky".equals(data.type())) {
            PULL.cancel();
        } else {
            int slot = player.getInventory().getSelectedSlot();
            if ((left || right) && mayPull(player, id, System.currentTimeMillis())) PULL.press(id, slot, right);
            else if (!PULL.holds(id, slot)) PULL.cancel();
        }
        float speed = PULL.tick(left, right);
        // The pin may be out before the round starts, but the grenade stays in the hand until then.
        if (speed > 0.0f && !CsgoMatchHudState.freezeLocked()) {
            lastThrown = id;
            nextThrowAt = System.currentTimeMillis() + MATCH_COOLDOWN_MS;
            ThrowableCompatRuntime.throwItemClient(player, player.getMainHandItem(), data, speed);
        }
        tellPin(player);
    }

    /** Others see the arm go back; an older server does not pass it on. */
    private static void tellPin(LocalPlayer player) {
        if (told == PULL.pulled()) return;
        told = PULL.pulled();
        if (player != null && ClientPlayNetworking.canSend(ClientMessageCsgoPin.TYPE.payloadType())) {
            NetworkHandler.sendToServer(new ClientMessageCsgoPin(told));
        }
    }

    /** For how many ticks the pin is out. */
    public static int held() {
        return PULL.held();
    }

    /** How far the hand is drawn back with the pin out, 0 to 1. */
    public static float drawnBack(float partialTick) {
        return PULL.drawnBack(partialTick);
    }
}
