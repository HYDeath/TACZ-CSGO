package cn.yaoguang.csgoarena.service;

/**
 * Pure join-routing decisions so login can be tested without a Bukkit player.
 *
 * <p>An {@code ACTIVE} journal is restored unless a live 30s reconnect
 * ticket still applies. KEEP remains only as a router passthrough.
 */
public final class ArenaJoinRouter {
    public enum Action { RESTORE, RECONNECT, KEEP, STRIP_KIT }

    private ArenaJoinRouter() {}

    public static Action decide(boolean needsRestore,
                                boolean roomPresent,
                                boolean disconnected,
                                boolean reconnectAllowed,
                                boolean liveOrRoundEnd,
                                boolean snapshotActive) {
        return decide(needsRestore, roomPresent, disconnected, reconnectAllowed,
                liveOrRoundEnd, snapshotActive, false);
    }

    public static Action decide(boolean needsRestore,
                                boolean roomPresent,
                                boolean disconnected,
                                boolean reconnectAllowed,
                                boolean liveOrRoundEnd,
                                boolean snapshotActive,
                                boolean insideSite) {
        return switch (ArenaSitePolicy.onJoin(needsRestore, snapshotActive, roomPresent,
                disconnected, reconnectAllowed, liveOrRoundEnd, insideSite)) {
            case RESTORE -> Action.RESTORE;
            case RECONNECT -> Action.RECONNECT;
            case KEEP -> Action.KEEP;
            case STRIP_KIT -> Action.STRIP_KIT;
        };
    }
}
