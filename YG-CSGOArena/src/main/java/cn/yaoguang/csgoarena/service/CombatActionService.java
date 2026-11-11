package cn.yaoguang.csgoarena.service;

import java.util.Objects;
import java.util.UUID;

public interface CombatActionService {
    Authorization authorize(ActionRequest request);

    enum ActionType {
        GUN_FIRE,
        GUN_RELOAD,
        GUN_BOLT,
        GUN_MELEE,
        MELEE_ATTACK,
        THROWABLE_THROW,
        BOMB_PLANT,
        BOMB_DEFUSE
    }

    enum Decision { NOT_MANAGED, ALLOW, DENY }

    enum Reason {
        NONE,
        PLAYER_NOT_MANAGED,
        SPECTATOR,
        ROOM_NOT_LIVE,
        NO_ACTIVE_MATCH,
        ROUND_NOT_ACTIVE,
        ACTION_DISABLED,
        ITEM_NOT_ALLOWED
    }

    record ActionRequest(UUID playerId, ActionType type, String heldItemId) {
        public ActionRequest {
            Objects.requireNonNull(playerId, "playerId");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(heldItemId, "heldItemId");
            if (!heldItemId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
                throw new IllegalArgumentException("heldItemId must be a namespaced id");
            }
        }
    }

    record Authorization(Decision decision, Reason reason, UUID roomId,
                         String matchId, String roundId) {
        public Authorization {
            Objects.requireNonNull(decision, "decision");
            Objects.requireNonNull(reason, "reason");
            if (decision == Decision.NOT_MANAGED) {
                if (reason != Reason.PLAYER_NOT_MANAGED || roomId != null || matchId != null || roundId != null) {
                    throw new IllegalArgumentException("invalid unmanaged authorization");
                }
            } else {
                Objects.requireNonNull(roomId, "roomId");
            }
        }

        public static Authorization notManaged() {
            return new Authorization(Decision.NOT_MANAGED, Reason.PLAYER_NOT_MANAGED,
                    null, null, null);
        }

        public static Authorization allow(UUID roomId, String matchId, String roundId) {
            return new Authorization(Decision.ALLOW, Reason.NONE, roomId, matchId, roundId);
        }

        public static Authorization deny(Reason reason, UUID roomId, String matchId, String roundId) {
            if (reason == Reason.NONE || reason == Reason.PLAYER_NOT_MANAGED) {
                throw new IllegalArgumentException("deny requires a managed reason");
            }
            return new Authorization(Decision.DENY, reason, roomId, matchId, roundId);
        }
    }
}
