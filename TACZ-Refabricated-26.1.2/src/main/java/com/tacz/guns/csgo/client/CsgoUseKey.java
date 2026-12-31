package com.tacz.guns.csgo.client;

import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.input.BombDefuseClient;
import com.tacz.guns.client.util.ProxyGunRebuilder;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import com.tacz.guns.cs2data.Cs2Match;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessageCsgoUse;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The keys of the game that mean something else in a match. The inventory key takes the gun in the sight, and with a
 * full slot the own one stays in its place; a planted C4 goes first ({@link BombDefuseClient}). It never opens the
 * backpack there: CS2 has none, and whoever misses a gun by a little would have it over the screen in a fight.
 */
public final class CsgoUseKey {
    /** So long nobody can take a thing that was just dropped. */
    private static final int FRESH_TICKS = 16;
    private static final int PRIMARY = 0;
    private static final int PISTOL = 1;
    private static final int KNIFE = 2;

    private static ItemEntity target;
    private static ItemStack seen = ItemStack.EMPTY;
    private static boolean swaps;
    private static int names = -1;
    private static String key = "";
    private static String line = "";
    private static final Line TEXT = new Line();
    private static int handSlot;
    private static boolean handFull;

    /** A mapping that can be given one press back. */
    public interface Clicks {
        void tacz$click();
    }

    private CsgoUseKey() {}

    /** Once per tick, at its end: what the sight is on. */
    public static void tick(Minecraft client) {
        nextWeapon(client.player);
        ItemEntity now = MatchHud.active() ? look(client, client.player) : null;
        if (now == null) {
            target = null;
            seen = ItemStack.EMPTY;
            return;
        }
        String pressed = client.options.keyInventory.getTranslatedKeyMessage().getString();
        boolean swap = occupied(client.player, now.getItem());
        if (now == target && now.getItem() == seen && swap == swaps && names == CsgoBuyClientState.namesVersion() && pressed.equals(key)) return;
        target = now;
        seen = now.getItem();
        swaps = swap;
        names = CsgoBuyClientState.namesVersion();
        key = pressed;
        ItemStack real = ProxyGunRebuilder.tryRebuild(seen);
        line = "[" + (pressed.length() == 1 ? pressed.toUpperCase(java.util.Locale.ROOT) : pressed) + "] " + (swap ? "换成 " : "拾取 ")
                + CsgoWatchHud.nameOf(real, CsgoWatchHud.idOf(real));
        TEXT.set(line);
    }

    private static ItemEntity look(Minecraft client, LocalPlayer player) {
        if (player.isSpectator() || player.isDeadOrDying() || BombDefuseClient.canDefuse(player) || !ClientPlayNetworking.canSend(ClientMessageCsgoUse.TYPE.payloadType())) return null;
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        ItemEntity best = null;
        double closest = UseReach.ASIDE;
        for (ItemEntity item : player.level().getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(UseReach.BLOCKS))) {
            if (item.tickCount < FRESH_TICKS || !UseReach.reaches(player.getBoundingBox(), item.position())) continue;
            double aside = UseReach.aside(eye, look, item.position().add(0.0, 0.1, 0.0));
            if (aside >= closest || !wanted(player, item.getItem()) || !visible(player, eye, item)) continue;
            closest = aside;
            best = item;
        }
        return best;
    }

    private static boolean visible(LocalPlayer player, Vec3 eye, ItemEntity item) {
        return player.level().clip(CsgoMapUse.pastBarriers(eye, item.position().add(0.0, item.getBbHeight(), 0.0),
                ClipContext.Block.COLLIDER, player)).getType() == HitResult.Type.MISS;
    }

    /** Everything else of a match is taken up by walking over it, and whoever has no room for it cannot swap it. */
    private static boolean wanted(LocalPlayer player, ItemStack stack) {
        ItemStack real = ProxyGunRebuilder.tryRebuild(stack);
        if (real.getItem() instanceof IGun) return slotOf(real) >= 0;
        if (real.is(Items.SHEARS)) {
            return CsgoMatchHudState.isCounterTerrorist(player.getUUID()) && !carries(player, real);
        }
        return real.getItem() instanceof ThrowableCompatItem && !carries(player, real)
                && (!CsgoWatchHud.idOf(real).contains("c4") || CsgoMatchHudState.sideOf(player.getUUID()) == 0);
    }

    private static boolean carries(LocalPlayer player, ItemStack real) {
        String id = CsgoWatchHud.idOf(real);
        for (int i = 0; i < 36; i++) {
            ItemStack own = player.getInventory().getItem(i);
            if (own.getItem() == real.getItem() && CsgoWatchHud.idOf(own).equals(id)) return true;
        }
        return false;
    }

    /** @return the slot a gun of a match belongs into, -1 for a knife and the like */
    private static int slotOf(ItemStack stack) {
        // What the server has just sent is not a gun yet.
        ItemStack gun = ProxyGunRebuilder.tryRebuild(stack);
        Cs2WeaponDefinition weapon = gun.getItem() instanceof IGun type ? Cs2Match.weapon(type.getGunId(gun)) : null;
        return weapon == null ? -1 : weapon.category.equals("pistol") ? PISTOL : PRIMARY;
    }

    private static boolean occupied(LocalPlayer player, ItemStack stack) {
        int slot = slotOf(stack);
        return slot >= 0 && find(player, slot) >= 0;
    }

    /** @return where the primary or the pistol of the player is, -1 without one */
    private static int find(LocalPlayer player, int kind) {
        for (int i = 0; i < 9; i++) if (slotOf(player.getInventory().getItem(i)) == kind) return i;
        return -1;
    }

    static boolean holdsKnife(LocalPlayer player) {
        ItemStack held = player.getMainHandItem();
        return held.getItem() instanceof IGun && player.getInventory().getSelectedSlot() == KNIFE && slotOf(held) < 0;
    }

    /**
     * After the last grenade, a dropped gun and the planted C4 the best weapon that is left comes up, as in CS2. The
     * server does the same a little later, for clients without this; a key pressed meanwhile would be undone by it.
     */
    private static void nextWeapon(LocalPlayer player) {
        if (!MatchHud.active() || player == null || player.isSpectator() || player.isDeadOrDying()) {
            handFull = false;
            return;
        }
        var inventory = player.getInventory();
        int slot = inventory.getSelectedSlot();
        if (handFull && slot == handSlot && inventory.getItem(slot).isEmpty()) {
            int next = find(player, PRIMARY);
            if (next < 0) next = find(player, PISTOL);
            if (next < 0 && ProxyGunRebuilder.tryRebuild(inventory.getItem(KNIFE)).getItem() instanceof IGun) next = KNIFE;
            if (next >= 0) {
                inventory.setSelectedSlot(next);
                slot = next;
            }
        }
        handSlot = slot;
        handFull = !inventory.getItem(slot).isEmpty();
    }

    /** Before the game looks at its keys. */
    public static void takeKeys(Minecraft client) {
        if (!MatchHud.active()) return;
        boolean pressed = false;
        while (client.options.keyInventory.consumeClick()) pressed = true;
        if (pressed && target != null && target.isAlive()) NetworkHandler.sendToServer(new ClientMessageCsgoUse(target.getId()));
        else if (pressed && !BombDefuseClient.canDefuse(client.player)) CsgoMapUse.open(client, client.player);
        // Nor does a gun go into the off hand; out of it something may still come. In CS2 this is the key to look at a weapon.
        if (!client.player.getMainHandItem().isEmpty() || client.player.getOffhandItem().isEmpty()) {
            boolean look = false;
            while (client.options.keySwapOffhand.consumeClick()) look = true;
            if (look && !client.player.isSpectator() && !client.player.isDeadOrDying() && !BombDefuseClient.handsBusy()) {
                IClientPlayerGunOperator.fromLocalPlayer(client.player).inspect();
            }
        }
    }

    /** Whether the key is held for the C4 in the hand and not for a thing on the ground. */
    public static boolean plants(Minecraft client) {
        return MatchHud.active() && target == null && client.options.keyInventory.isDown();
    }

    static void render(Canvas canvas, MatchHudLayout at) {
        if (target == null) return;
        canvas.centered(TEXT, at.input.width() / 2, at.sight.bottom() - at.scale.px(20, 8), at.scale.text(20), at.input.width() / 2, HudStyle.TEXT, true);
    }

    /** What the line says now, empty without one. */
    public static String shown() {
        return target == null ? "" : line;
    }
}
