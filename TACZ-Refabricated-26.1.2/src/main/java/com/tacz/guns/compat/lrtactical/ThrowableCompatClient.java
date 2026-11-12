package com.tacz.guns.compat.lrtactical;

import cn.sh1rocu.tacz.api.event.InputEvent;
import com.tacz.guns.csgo.client.CsgoNametagHider;
import com.tacz.guns.csgo.client.CsgoThrowSwitchPolicy;
import com.tacz.guns.resource.CommonAssetsManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;

/** Left-click full-power throw for LR Tactical throwables. */
public final class ThrowableCompatClient {
    private static long nextThrowAt;
    private static String lastThrowableId = "";
    private static int lastThrowSlot = -1;

    private ThrowableCompatClient() {}

    public static void onClick(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isAttack() && !event.isUseItem()) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !(player.getMainHandItem().getItem() instanceof ThrowableCompatItem item)) return;
        Identifier throwableId = item.getThrowableId(player.getMainHandItem());
        ThrowableCompatData data = CommonAssetsManager.get().getThrowableIndex(throwableId);
        if (data == null) return;
        if ("lrtactical:sticky".equals(data.type())) {
            event.setCanceled(true);
            event.setSwingHand(false);
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        String id = throwableId == null ? "" : throwableId.toString();
        int slot = player.getInventory().getSelectedSlot();
        boolean match = CsgoNametagHider.matchActive();
        if (match && CsgoThrowSwitchPolicy.switchedThrowable(lastThrowableId, lastThrowSlot, id, slot)) {
            nextThrowAt = 0L;
        }
        lastThrowableId = id;
        lastThrowSlot = slot;
        long now = System.currentTimeMillis();
        if (now < nextThrowAt) return;
        nextThrowAt = now + CsgoThrowSwitchPolicy.clickDelayMs(match, data.data().cooldown());
        ThrowableCompatRuntime.throwItemClient(player, player.getMainHandItem(), data, event.isUseItem());
    }
}
