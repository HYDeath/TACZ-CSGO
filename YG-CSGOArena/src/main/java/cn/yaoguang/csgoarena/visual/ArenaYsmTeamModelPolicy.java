package cn.yaoguang.csgoarena.visual;

import cn.yaoguang.csgoarena.domain.Team;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Team → YSM appearance and companion-channel packets. No Bukkit types. */
public final class ArenaYsmTeamModelPolicy {
    public static final String CHANNEL = "openysm:bridge";
    public static final int M2P_FORCE_MODEL = 7;
    public static final int M2P_CLEAR_FORCE = 8;

    public static final String DEFAULT_T_MODEL = "misc/4_default_controllers";
    public static final String DEFAULT_T_TEXTURE = "default";
    public static final String DEFAULT_CT_MODEL = "misc/3_default_boy";
    public static final String DEFAULT_CT_TEXTURE = "blue";

    public record Appearance(String modelId, String textureId) {
        public boolean usable() {
            return modelId != null && !modelId.isBlank();
        }
    }

    public record Settings(boolean enabled, Appearance t, Appearance ct) {
        public static Settings defaults() {
            return new Settings(true,
                    new Appearance(DEFAULT_T_MODEL, DEFAULT_T_TEXTURE),
                    new Appearance(DEFAULT_CT_MODEL, DEFAULT_CT_TEXTURE));
        }
    }

    private ArenaYsmTeamModelPolicy() {}

    public static Appearance appearanceOf(Team team, Settings settings) {
        if (settings == null || team == null) return null;
        if (team == Team.T) return settings.t();
        if (team == Team.CT) return settings.ct();
        return null;
    }

    public static byte[] forcePacket(UUID playerId, String modelId, String textureId) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeVarInt(out, M2P_FORCE_MODEL);
        writeUuid(out, playerId);
        writeUtf(out, modelId == null ? "" : modelId);
        writeUtf(out, textureId == null ? "" : textureId);
        return out.toByteArray();
    }

    public static byte[] clearPacket(UUID playerId) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeVarInt(out, M2P_CLEAR_FORCE);
        writeUuid(out, playerId);
        return out.toByteArray();
    }

    static void writeVarInt(ByteArrayOutputStream out, int value) {
        int current = value;
        while ((current & -128) != 0) {
            out.write(current & 127 | 128);
            current >>>= 7;
        }
        out.write(current);
    }

    static void writeUtf(ByteArrayOutputStream out, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        writeVarInt(out, bytes.length);
        out.writeBytes(bytes);
    }

    static void writeUuid(ByteArrayOutputStream out, UUID uuid) {
        long msb = uuid.getMostSignificantBits();
        long lsb = uuid.getLeastSignificantBits();
        for (int i = 7; i >= 0; i--) {
            out.write((int) ((msb >>> (i * 8)) & 0xFF));
        }
        for (int i = 7; i >= 0; i--) {
            out.write((int) ((lsb >>> (i * 8)) & 0xFF));
        }
    }
}
