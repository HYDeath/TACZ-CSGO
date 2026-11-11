package cn.yaoguang.taczbridge.network;

/**
 * Pure filter for vanilla combat packets that TACZ already handles itself.
 *
 * <p>Holding a gun and spraying still produces {@code ServerboundSwingPacket}
 * plus start/abort/stop destroy-block {@code ServerboundPlayerActionPacket}.
 * Together that is ~25 extra packets/s and pushes a moving TACZ player into
 * Paper's ~71/s kick window (TickEnd 20 + move ~20 + these).
 */
public final class GunCombatPacketFilter {
    private GunCombatPacketFilter() {
    }

    public static boolean isCandidate(String packetSimpleName) {
        return "ServerboundSwingPacket".equals(packetSimpleName)
                || "ServerboundPlayerActionPacket".equals(packetSimpleName);
    }

    public static boolean shouldDrop(String packetSimpleName, String actionName, boolean holdingWeapon) {
        if (!holdingWeapon || packetSimpleName == null) {
            return false;
        }
        if ("ServerboundSwingPacket".equals(packetSimpleName)) {
            return true;
        }
        if (!"ServerboundPlayerActionPacket".equals(packetSimpleName)) {
            return false;
        }
        String action = actionName == null ? "" : actionName;
        return action.contains("START_DESTROY_BLOCK")
                || action.contains("ABORT_DESTROY_BLOCK")
                || action.contains("STOP_DESTROY_BLOCK");
    }
}
