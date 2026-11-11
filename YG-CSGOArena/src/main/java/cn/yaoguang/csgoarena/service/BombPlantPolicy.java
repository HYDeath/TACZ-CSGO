package cn.yaoguang.csgoarena.service;

/**
 * C4 plant scope: free placement outside a live arena match; A/B sites only
 * while a defusal round actually authorizes planting.
 *
 * Treating every non-{@code NOT_MANAGED} authorization as "in arena" is too
 * broad: lobby and "room exists but match not started" are DENY, and must not
 * inherit bomb-site rules.
 */
public final class BombPlantPolicy {
    public enum Mode { FREE, ARENA_SITES, DENY }

    private BombPlantPolicy() {}

    public static Mode of(CombatActionService.Authorization auth) {
        if (auth == null || auth.decision() == CombatActionService.Decision.NOT_MANAGED) {
            return Mode.FREE;
        }
        if (auth.decision() == CombatActionService.Decision.ALLOW) {
            return Mode.ARENA_SITES;
        }
        return switch (auth.reason()) {
            case ROOM_NOT_LIVE, NO_ACTIVE_MATCH, PLAYER_NOT_MANAGED -> Mode.FREE;
            default -> Mode.DENY;
        };
    }
}
