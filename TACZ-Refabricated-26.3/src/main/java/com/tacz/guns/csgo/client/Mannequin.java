package com.tacz.guns.csgo.client;

import com.mojang.authlib.GameProfile;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.client.animation.third.ShownPlayer;
import com.tacz.guns.compat.ysm.YsmWardrobe;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.init.ModItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * A player as the pages of the match show them. It is not in the world, so nothing a page does with it reaches
 * the real player.
 */
final class Mannequin {
    /** How much higher the picture of a standing body is than the body: room for hair and hats. */
    private static final float ROOM = 1.95f;

    private static final long DRESS_MS = 500L;
    /** One for every player shown so far in this world; YSM remembers every body it has seen. */
    private static final Map<UUID, Body> BODIES = new HashMap<>();
    /** The players of the match as last seen: at its end some are too far away for the client to know them. */
    private static final Map<UUID, Seen> SEEN = new HashMap<>();

    private record Seen(WeakReference<Player> player, int entity) {}

    /** The server did not say which entity it is. */
    static final int UNKNOWN = -2;
    /** They are not on the server any more. */
    private static final int OFFLINE = -1;

    private final UUID id;
    private final String name;
    private final int entity;
    private boolean received;
    private boolean failed;

    /** The player of this game. */
    Mannequin() { this(null, "", UNKNOWN); }

    Mannequin(UUID id, String name, int entity) {
        this.id = id;
        this.name = name;
        this.entity = entity;
    }

    /** Called now and then. */
    static void remember(Minecraft client, boolean match) {
        // A body would keep the whole world it was made in.
        BODIES.values().removeIf(body -> body.level() != client.level);
        if (!match || !YsmWardrobe.PRESENT) return;
        for (Player player : client.level.players()) SEEN.put(player.getUUID(), new Seen(new WeakReference<>(player), player.getId()));
        // The packets for who is not here are thrown away after half a minute, and the page may come later than that.
        if ("ENDED".equals(CsgoMatchHudState.phase())) SEEN.values().forEach(seen -> YsmWardrobe.keepPackets(seen.entity));
    }

    static void forget() {
        BODIES.clear();
        SEEN.clear();
    }

    /** The player with the weapon that the mouse is on in the hand; that is at their right. */
    void draw(GuiGraphicsExtractor g, Rect place, int gui, String item, float turn, float nod) {
        // A little more than the body is high, for hair, hats and a barrel that points up.
        draw(g, place, gui, item, turn, nod, place.h() / 2.25f, new Vector3f(-0.3f, 0.95f, 0.0f));
    }

    /** Somebody who stands at the lower edge with empty hands. */
    void stand(GuiGraphicsExtractor g, Rect place, int gui, int height) {
        float block = height / ROOM;
        draw(g, place, gui, "", 0.0f, 0.0f, block, new Vector3f(0.0f, place.h() / block / 2.0f, 0.0f));
    }

    private GameProfile profile(Minecraft client) {
        if (id == null || id.equals(client.player.getUUID())) return client.player.getGameProfile();
        var info = client.getConnection() == null ? null : client.getConnection().getPlayerInfo(id);
        return info == null ? new GameProfile(id, name) : info.getProfile();
    }

    private void draw(GuiGraphicsExtractor g, Rect place, int gui, String item, float turn, float nod, float block, Vector3f middle) {
        Minecraft client = Minecraft.getInstance();
        if (failed || place.empty() || client.player == null || client.level == null) return;
        try {
            LocalPlayer self = client.player;
            GameProfile profile = profile(client);
            Body body = BODIES.get(profile.id());
            if (body == null || body.level() != client.level) {
                body = new Body(client.level, profile, profile.id().equals(self.getUUID()));
                BODIES.put(profile.id(), body);
            }
            if (!body.held.equals(item)) {
                body.held = item;
                body.setItemSlot(EquipmentSlot.MAINHAND, stack(item));
            }
            long now = System.currentTimeMillis();
            if (now - body.dressedAt > DRESS_MS) {
                body.dressedAt = now;
                dress(body, body.own ? self : client.level.getPlayerByUUID(profile.id()));
            }
            body.snapTo(self.getX(), self.getY(), self.getZ(), 0.0f, 0.0f);
            // The poses with a gun are left out at age 0, which is that of a player in a menu.
            body.tickCount = Math.max(1, self.tickCount);
            EntityRenderState state = client.getEntityRenderDispatcher().getRenderer(body).createRenderState(body, 1.0f);
            state.shadowPieces.clear();
            state.outlineColor = 0;
            if (state instanceof LivingEntityRenderState living) {
                living.bodyRot = 180.0f + turn;
                living.yRot = 0.0f;
                living.xRot = nod;
                living.boundingBoxWidth /= living.scale;
                living.boundingBoxHeight /= living.scale;
                living.scale = 1.0f;
            }
            Quaternionf rotation = new Quaternionf().rotateZ((float) Math.PI);
            g.entity(state, block / gui, middle, rotation, new Quaternionf(),
                    place.x() / gui, place.y() / gui, place.right() / gui, place.bottom() / gui);
        } catch (RuntimeException e) {
            // Another mod may not like a player that is not in the world; the page works without the picture.
            failed = true;
            GunMod.LOGGER.warn("[TACZ] a page of the match cannot show a player", e);
        }
    }

    private void dress(Body body, Player real) {
        if (real == null) {
            // Nobody knows what somebody wears who is gone: the skin.
            if (entity == OFFLINE) return;
            // What they wore when they were here last, and then what the server has said since.
            Seen seen = received ? null : SEEN.get(body.profile.id());
            real = seen == null ? null : seen.player.get();
            if (real != null) YsmWardrobe.dress(body, body.outfit, real);
            if (entity != UNKNOWN && YsmWardrobe.dressFromPackets(body, body.outfit, entity)) received = true;
            return;
        }
        YsmWardrobe.dress(body, body.outfit, real);
    }

    private static final class Body extends RemotePlayer implements ShownPlayer {
        private final GameProfile profile;
        private final boolean own;
        private final YsmWardrobe.Outfit outfit = new YsmWardrobe.Outfit();
        private String held = "";
        private long dressedAt;

        private Body(ClientLevel level, GameProfile profile, boolean own) {
            super(level, profile);
            this.profile = profile;
            this.own = own;
            // Neither id is sent or looked up, but they must not be those of a real player: other mods keep things by them.
            setUUID(UUID.nameUUIDFromBytes(("tacz:shown:" + profile.id()).getBytes(StandardCharsets.UTF_8)));
            setId(Integer.MIN_VALUE + 77 + (profile.id().hashCode() & 0xFFFF));
            setOnGround(true);
        }

        @Override
        public PlayerSkin getSkin() {
            var connection = Minecraft.getInstance().getConnection();
            PlayerInfo info = connection == null ? null : connection.getPlayerInfo(profile.id());
            return info == null ? DefaultPlayerSkin.get(profile) : info.getSkin();
        }

        /** Of the own player the parts that the settings show, of others all. */
        @Override
        public boolean isModelPartShown(PlayerModelPart part) {
            LocalPlayer self = Minecraft.getInstance().player;
            return !own || self == null || self.isModelPartShown(part);
        }

        @Override
        public boolean isSpectator() { return false; }

        @Override
        public boolean shouldShowName() { return false; }
    }

    private static ItemStack stack(String item) {
        Identifier id = item.indexOf(':') < 0 ? null : Identifier.tryParse(item);
        if (id == null) return ItemStack.EMPTY;
        if (id.getNamespace().equals("lrtactical")) return ModItems.LRTACTICAL_THROWABLE.createStack(id);
        return TimelessAPI.getClientGunIndex(id).isEmpty() ? ItemStack.EMPTY : GunItemBuilder.create().setId(id).build();
    }
}
