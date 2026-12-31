package cn.yaoguang.csgoarena.visual;

import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.RoomSession;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.regex.Pattern;

/** Team → YSM appearance and companion-channel packets. */
public final class ArenaYsmTeamModelPolicy {
    public static final String CHANNEL = "openysm:bridge";
    public static final int M2P_FORCE_MODEL = 7;
    public static final int M2P_CLEAR_FORCE = 8;

    public static final String DEFAULT_T_MODEL = "misc/4_default_controllers";
    public static final String DEFAULT_T_TEXTURE = "texture";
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

    /** Older versions shipped a texture that {@link #DEFAULT_T_MODEL} does not have. */
    private static final Pattern SHIPPED_T = Pattern.compile("(?m)^(\\s+t-model:\\s*[\"']?" + Pattern.quote(DEFAULT_T_MODEL)
            + "[\"']?[ \\t]*(?:#.*)?\\R(?:[ \\t]*(?:#.*)?\\R)*\\s+t-texture:[ \\t]*)([\"']?)default\\2(?=[ \\t]*(?:#.*)?$)");

    private ArenaYsmTeamModelPolicy() {}

    /** @return the text of the config with a texture that exists; a texture of another model stays as it is */
    public static String withExistingTexture(String config) {
        return SHIPPED_T.matcher(config).replaceFirst("$1$2" + DEFAULT_T_TEXTURE + "$2");
    }

    public static Appearance appearanceOf(Team team, Settings settings) {
        if (settings == null || team == null) return null;
        if (team == Team.T) return settings.t();
        if (team == Team.CT) return settings.ct();
        return null;
    }

    /** The team model of somebody in {@code session}; null once the match is decided. */
    public static Appearance appearanceIn(RoomSession session, Team team, Settings settings) {
        if (session != null && session.decided()) return null;
        return appearanceOf(team, settings);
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
