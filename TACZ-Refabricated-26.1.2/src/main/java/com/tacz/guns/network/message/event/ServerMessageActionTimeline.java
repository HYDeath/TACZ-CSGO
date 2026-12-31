package com.tacz.guns.network.message.event;

import cn.sh1rocu.tacz.api.network.FabricPacket;
import cn.sh1rocu.tacz.api.network.PacketType;
import cn.sh1rocu.tacz.compat.YsmActionBridge;
import com.tacz.guns.GunMod;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;

/**
 * {@code tacz:s2c_action_timeline} v1: the server-authoritative third-person action timeline for observers.
 * Layout and rules: {@code docs/PROTOCOL_ACTION_TIMELINE.md}; the server encoder is the Bridge's
 * {@code cn.yaoguang.taczbridge.network.ActionTimeline}.
 *
 * <p>Unknown versions and trailing bytes are skipped so the server can append fields in later versions.
 */
public class ServerMessageActionTimeline implements FabricPacket {
    public static final PacketType<ServerMessageActionTimeline> TYPE = PacketType.create(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "s2c_action_timeline"), ServerMessageActionTimeline::new);

    public static final int VERSION = 1;
    public static final int PHASE_START = 0;
    public static final int PHASE_END = 1;
    private static final String[] ACTION_NAMES = {"fire", "reload", "melee", "melee_left", "melee_right", "aim", "draw", "pin"};
    public static final int ACTION_MELEE_LEFT = 3;
    public static final int ACTION_MELEE_RIGHT = 4;
    public static final int ACTION_AIM = 5;
    public static final int ACTION_DRAW = 6;
    public static final int ACTION_PIN = 7;
    /** LivingEntity.LIVING_ENTITY_FLAG_IS_USING. */
    private static final int USING_ITEM_FLAG = 1;
    private static final String[] END_REASONS = {"none", "completed", "cancelled", "interrupted", "aborted"};

    private final int version;
    private final int entityId;
    private final long sequence;
    private final int phase;
    private final int action;
    private final int elapsedMs;
    private final int durationMs;
    private final int flags;
    private final int endReason;

    public ServerMessageActionTimeline(FriendlyByteBuf buf) {
        this.version = buf.readUnsignedByte();
        if (version == VERSION) {
            this.entityId = buf.readVarInt();
            this.sequence = buf.readVarLong();
            this.phase = buf.readUnsignedByte();
            this.action = buf.readUnsignedByte();
            this.elapsedMs = buf.readVarInt();
            this.durationMs = buf.readVarInt();
            this.flags = buf.readUnsignedByte();
            this.endReason = buf.readUnsignedByte();
        } else {
            this.entityId = -1;
            this.sequence = 0L;
            this.phase = -1;
            this.action = -1;
            this.elapsedMs = 0;
            this.durationMs = 0;
            this.flags = 0;
            this.endReason = 0;
        }
        // Forward compatibility: later versions may append fields.
        buf.skipBytes(buf.readableBytes());
    }

    public ServerMessageActionTimeline(int entityId, long sequence, int phase, int action, int elapsedMs,
                                       int durationMs, int flags, int endReason) {
        this.version = VERSION;
        this.entityId = entityId;
        this.sequence = sequence;
        this.phase = phase;
        this.action = action;
        this.elapsedMs = elapsedMs;
        this.durationMs = durationMs;
        this.flags = flags;
        this.endReason = endReason;
    }

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeByte(version);
        buf.writeVarInt(entityId);
        buf.writeVarLong(sequence);
        buf.writeByte(phase);
        buf.writeByte(action);
        buf.writeVarInt(elapsedMs);
        buf.writeVarInt(durationMs);
        buf.writeByte(flags);
        buf.writeByte(endReason);
    }

    @Override
    public PacketType<?> getType() {
        return TYPE;
    }

    @Environment(EnvType.CLIENT)
    public void handle(LocalPlayer player, PacketSender responseSender) {
        if (version != VERSION || sequence <= 0L || action < 0 || action >= ACTION_NAMES.length) {
            return;
        }
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || !(level.getEntity(entityId) instanceof LivingEntity actor)) {
            return;
        }
        // The acting player's own client owns its timeline; the server never sends it this packet, but a
        // stray copy must not restart local animations.
        if (actor instanceof LocalPlayer) {
            return;
        }
        if (action == ACTION_AIM) {
            // A state, not a body action: it runs alongside fire/reload until its END.
            if (phase == PHASE_START) YsmActionBridge.markAimTimeline(actor, sequence);
            else if (phase == PHASE_END) YsmActionBridge.endAimTimeline(actor, sequence);
            return;
        }
        if (action == ACTION_DRAW) {
            if (phase == PHASE_START) {
                long elapsed = (long) elapsedMs + estimatedOneWayLatencyMillis(player);
                YsmActionBridge.markDrawTimeline(actor, sequence, elapsed, durationMs);
            }
            return;
        }
        if (action == ACTION_PIN) {
            // Every player model, also one of YSM, knows the arm of somebody who uses what they hold.
            boolean out = phase == PHASE_START && actor.getMainHandItem().getItem() instanceof ThrowableCompatItem;
            if (out != actor.isUsingItem()) actor.setLivingEntityFlag(USING_ITEM_FLAG, out);
            return;
        }
        String actionName = ACTION_NAMES[action];
        if (phase == PHASE_START) {
            if (action == ACTION_MELEE_LEFT || action == ACTION_MELEE_RIGHT) {
                com.tacz.guns.client.animation.third.KnifePose.strike(entityId, action == ACTION_MELEE_RIGHT);
            }
            long elapsed = (long) elapsedMs + estimatedOneWayLatencyMillis(player);
            YsmActionBridge.markTimeline(actor, actionName, sequence, elapsed, durationMs);
        } else if (phase == PHASE_END) {
            String reason = endReason >= 0 && endReason < END_REASONS.length ? END_REASONS[endReason] : "unknown";
            YsmActionBridge.endTimeline(actor, sequence, reason);
        }
    }

    /** Half of this client's smoothed round-trip time as reported in the player list. */
    @Environment(EnvType.CLIENT)
    private static long estimatedOneWayLatencyMillis(LocalPlayer player) {
        ClientPacketListener connection = Minecraft.getInstance().getConnection();
        if (connection == null || player == null) return 0L;
        PlayerInfo info = connection.getPlayerInfo(player.getUUID());
        if (info == null) return 0L;
        return Math.max(0, Math.min(1000, info.getLatency())) / 2L;
    }

    public long getSequence() {
        return sequence;
    }

    public int getFlags() {
        return flags;
    }
}
