package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.ParticipantRewardState;
import cn.yaoguang.csgoarena.domain.RewardDistribution;
import cn.yaoguang.csgoarena.domain.Team;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class RewardAllocator {
    public static final long DEFAULT_ROUND_REWARD = 200L;

    public record Allocation(long totalPool, long winnerPool, long loserPool,
                             Map<UUID, Long> payments, long returnedToTreasury) {}

    public Allocation allocate(int committedRounds, Team winner,
                               RewardDistribution distribution,
                               List<ParticipantRewardState> participants) {
        if (committedRounds < 0) throw new IllegalArgumentException("committedRounds");
        if (winner == Team.SPECTATOR) throw new IllegalArgumentException("winner");
        long total = Math.multiplyExact(committedRounds, DEFAULT_ROUND_REWARD);
        long winnerPool = total * 70L / 100L;
        long loserPool = total - winnerPool;
        Map<UUID, Long> payments = new HashMap<>();
        long paid = 0L;
        for (Team team : List.of(Team.T, Team.CT)) {
            long teamPool = team == winner ? winnerPool : loserPool;
            List<ParticipantRewardState> eligible = participants.stream()
                    .filter(p -> p.team() == team && p.receivesReward())
                    .toList();
            Map<UUID, Long> shares = distribute(teamPool, distribution, eligible);
            for (ParticipantRewardState participant : eligible) {
                long share = shares.getOrDefault(participant.playerId(), 0L);
                if (team != winner && participant.losesHalfOnDefeat()) share /= 2L;
                payments.put(participant.playerId(), share);
                paid += share;
            }
        }
        return new Allocation(total, winnerPool, loserPool, Map.copyOf(payments), total - paid);
    }

    /** Worth ten rounds when a team needs 100 kills; a shorter match is worth less, a longer one no more. */
    public static long tdmPool(int killsToWin) {
        return DEFAULT_ROUND_REWARD * 10L * Math.max(0, Math.min(100, killsToWin)) / 100L;
    }

    /** Official treasury allocation for TDM; independent from rounds and player stakes. */
    public Allocation allocateTdm(long totalPool, Team winner,
                                  Map<UUID, cn.yaoguang.csgoarena.domain.TdmMatch.PlayerStats> stats,
                                  Map<UUID, Team> teams) {
        return allocateTdm(totalPool, winner, stats, teams, List.of());
    }

    public Allocation allocateTdm(long totalPool, Team winner,
                                  Map<UUID, cn.yaoguang.csgoarena.domain.TdmMatch.PlayerStats> stats,
                                  Map<UUID, Team> teams,
                                  List<ParticipantRewardState> participants) {
        if (totalPool < 0L) throw new IllegalArgumentException("totalPool");
        if (winner == Team.SPECTATOR) throw new IllegalArgumentException("winner");
        long winnerPool = totalPool * 70L / 100L;
        long loserPool = totalPool - winnerPool;
        Map<UUID, ParticipantRewardState> states = new HashMap<>();
        for (ParticipantRewardState participant : participants) {
            states.put(participant.playerId(), participant);
        }
        boolean filterEligibility = !participants.isEmpty();
        Map<UUID, Long> payments = new HashMap<>();
        long paid = 0L;
        for (Team team : List.of(Team.T, Team.CT)) {
            List<UUID> members = teams.entrySet().stream().filter(entry -> entry.getValue() == team)
                    .map(Map.Entry::getKey)
                    .filter(id -> !filterEligibility || eligibleTdm(states.get(id)))
                    .sorted(Comparator.comparing(UUID::toString)).toList();
            if (members.isEmpty()) continue;
            long pool = team == winner ? winnerPool : loserPool;
            long weight = members.stream().map(stats::get).filter(java.util.Objects::nonNull)
                    .mapToLong(value -> Math.max(1, value.kills())).sum();
            if (weight <= 0L) weight = members.size();
            long assigned = 0L;
            for (int i = 0; i < members.size(); i++) {
                UUID player = members.get(i);
                var value = stats.get(player);
                long share = i == members.size() - 1 ? pool - assigned
                        : pool * Math.max(1, value == null ? 0 : value.kills()) / weight;
                assigned += share;
                ParticipantRewardState state = states.get(player);
                if (team != winner && state != null && state.losesHalfOnDefeat()) share /= 2L;
                payments.put(player, share);
                paid += share;
            }
        }
        return new Allocation(totalPool, winnerPool, loserPool, Map.copyOf(payments), totalPool - paid);
    }

    private static boolean eligibleTdm(ParticipantRewardState state) {
        return state != null && state.receivesReward();
    }

    private Map<UUID, Long> distribute(long pool, RewardDistribution distribution,
                                       List<ParticipantRewardState> participants) {
        if (participants.isEmpty() || pool == 0L) return Map.of();
        RewardDistribution effectiveDistribution = distribution;
        long totalWeight = totalWeight(effectiveDistribution, participants);
        if (totalWeight == 0L) {
            effectiveDistribution = RewardDistribution.EQUAL;
            totalWeight = totalWeight(effectiveDistribution, participants);
        }

        Map<UUID, Long> base = new HashMap<>();
        List<Remainder> remainders = new ArrayList<>();
        long assigned = 0L;
        for (ParticipantRewardState participant : participants) {
            long weight = weight(effectiveDistribution, participant);
            long numerator = pool * weight;
            long share = numerator / totalWeight;
            base.put(participant.playerId(), share);
            assigned += share;
            remainders.add(new Remainder(participant.playerId(), numerator % totalWeight));
        }
        remainders.sort(Comparator.comparingLong(Remainder::value).reversed()
                .thenComparing(remainder -> remainder.playerId().toString()));
        for (int i = 0; i < pool - assigned; i++) {
            UUID playerId = remainders.get(i).playerId();
            base.compute(playerId, (ignored, value) -> value + 1L);
        }
        return base;
    }

    private static long totalWeight(RewardDistribution distribution,
                                    List<ParticipantRewardState> participants) {
        long total = 0L;
        for (ParticipantRewardState participant : participants) {
            total += weight(distribution, participant);
        }
        return total;
    }

    private static long weight(RewardDistribution distribution, ParticipantRewardState participant) {
        long participation = participant.eligibleCommittedRounds();
        return distribution == RewardDistribution.BY_KILLS
                ? participation * participant.kills() : participation;
    }

    private record Remainder(UUID playerId, long value) {}
}
