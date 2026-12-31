package cn.yaoguang.csgoarena.service;

import java.util.Locale;
import java.util.Set;

/**
 * Commands allowed while a player is arena-controlled.
 * Everything else is blocked by {@code ArenaRuntimeProtectionListener}.
 */
public final class ArenaCommandPolicy {
    private static final Set<String> CSGO_LABELS = Set.of("csgo");
    /** What a player says about the match they are in. */
    private static final Set<String> MATCH_CALLS = Set.of("stake", "timeout", "surrender", "votekick", "vote", "warmup");
    /** Pages that open inside a match; the shop opens nowhere else. */
    private static final Set<String> MATCH_PAGES = Set.of("gui", "rules", "buy", "leave");
    private static final Set<String> OVERLAY_BAR_LABELS = Set.of("tpsbar", "regionbar");

    private ArenaCommandPolicy() {
    }

    public static boolean allowedDuringMatch(String rawMessage) {
        return allowedDuringMatch(rawMessage, false);
    }

    /** Stakes are confirmed and votes are held inside the room, and an admin must be able to help while playing. */
    public static boolean allowedDuringMatch(String rawMessage, boolean admin) {
        if (rawMessage == null || rawMessage.isBlank()) return false;
        String[] parts = rawMessage.trim().toLowerCase(Locale.ROOT).split("\\s+");
        String label = commandLabel(parts.length == 0 ? "" : parts[0]);
        if (OVERLAY_BAR_LABELS.contains(label)) return true;
        if (!CSGO_LABELS.contains(label)) return false;
        if (parts.length > 1 && (MATCH_CALLS.contains(parts[1]) || admin && parts[1].equals("admin"))) return true;
        return parts.length == 1 || parts.length == 2 && MATCH_PAGES.contains(parts[1]);
    }

    public static boolean isLeave(String rawMessage) {
        if (rawMessage == null) return false;
        String[] parts = rawMessage.trim().toLowerCase(Locale.ROOT).split("\\s+");
        return parts.length == 2 && CSGO_LABELS.contains(commandLabel(parts[0])) && parts[1].equals("leave");
    }

    static String commandLabel(String token) {
        String name = token.startsWith("/") ? token.substring(1) : token;
        int colon = name.indexOf(':');
        return colon >= 0 ? name.substring(colon + 1) : name;
    }
}
