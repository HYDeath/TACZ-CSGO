package cn.yaoguang.csgoarena.port;

import cn.yaoguang.csgoarena.domain.BombSite;
import cn.yaoguang.csgoarena.domain.Team;

import java.util.Map;
import java.util.UUID;

/** Arena-owned C4 lifecycle used by protocol and visual adapters such as TACZ Bridge. */
public interface ArenaBombPort {
    record PlantDecision(boolean allowed, String reason, UUID roomId, String roundId,
                         UUID planterId, BombSite site, int fuseTicks, double beepRadius,
                         cn.yaoguang.csgoarena.domain.MatchRules rules) {
        public static PlantDecision deny(String reason) {
            return new PlantDecision(false, reason, null, null, null, null, 0, 0.0, null);
        }
    }

    record ActiveBomb(UUID roomId, String roundId, UUID planterId, BombSite site,
                      String world, double x, double y, double z, int fuseTicks,
                      double beepRadius, long revision, Map<UUID, Team> participants,
                      cn.yaoguang.csgoarena.domain.MatchRules rules) {
        public ActiveBomb {
            participants = Map.copyOf(participants);
        }
    }

    PlantDecision preparePlant(UUID playerId, String world, double x, double y, double z);

    ActiveBomb completePlant(PlantDecision decision, String world, double x, double y, double z);

    ActiveBomb findDefusable(UUID playerId, String world, double x, double y, double z, double maxDistance);

    boolean completeDefuse(UUID playerId, UUID roomId, String roundId);

    boolean explode(UUID roomId, String roundId);
}
