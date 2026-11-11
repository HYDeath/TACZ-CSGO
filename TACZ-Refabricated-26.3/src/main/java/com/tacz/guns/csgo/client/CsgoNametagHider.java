package com.tacz.guns.csgo.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;

import java.util.List;
import java.util.UUID;

/** Hide nearby vanilla / TAB overhead labels while a CSGO match is active. */
public final class CsgoNametagHider {
    private CsgoNametagHider() {}

    public static boolean matchActive() {
        return CsgoBuyClientState.inMatch() || CsgoMatchHudState.matchActive();
    }

    /** CSGO 竞技场对局中禁止 F5。旁观者不锁。 */
    public static boolean blockThirdPerson(boolean spectator) {
        return !spectator && matchActive();
    }

    public static boolean shouldHide(Entity entity) {
        if (entity == null) return false;
        if (!matchActive()) return false;
        Minecraft client = Minecraft.getInstance();
        if (client.player != null && entity == client.player) return false;
        return entity instanceof Player || entity instanceof ArmorStand;
    }

    /** CustomNameplates 3 unlimited mode rides a TextDisplay on the player. */
    public static boolean shouldHidePassengerNameplate(Entity entity) {
        if (entity == null || !matchActive()) return false;
        if (!(entity.getVehicle() instanceof Player)) return false;
        String type = String.valueOf(entity.getType());
        String className = entity.getClass().getName();
        return type.contains("text_display") || className.contains("TextDisplay");
    }

    /** Xaero entity-radar dots: teammates stay visible; enemies stay hidden. */
    public static boolean shouldHideOnXaero(Entity entity) {
        if (!(entity instanceof Player player)) return false;
        if (!matchActive()) return false;
        Minecraft client = Minecraft.getInstance();
        if (client.player != null && entity == client.player) return false;
        return !isTeammate(player.getUUID());
    }

    /** Xaero tracked-player overlays (minimap + world map). Lobby/other worlds stay untouched. */
    public static boolean hideXaeroTrackedPlayers() {
        return matchActive();
    }

    public static boolean isTeammate(UUID otherId) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || otherId == null) return false;
        UUID self = client.player.getUUID();
        if (self.equals(otherId)) return true;
        if (listed(CsgoMatchHudState.terrorists(), self)) {
            return listed(CsgoMatchHudState.terrorists(), otherId);
        }
        if (listed(CsgoMatchHudState.counterTerrorists(), self)) {
            return listed(CsgoMatchHudState.counterTerrorists(), otherId);
        }
        return false;
    }

    private static boolean listed(List<CsgoMatchHudState.Face> faces, UUID id) {
        for (CsgoMatchHudState.Face face : faces) {
            if (id.equals(face.id())) return true;
        }
        return false;
    }
}
