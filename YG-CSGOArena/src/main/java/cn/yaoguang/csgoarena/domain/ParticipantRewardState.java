package cn.yaoguang.csgoarena.domain;

import java.util.UUID;

public final class ParticipantRewardState {
    private final UUID playerId;
    private Team team;
    private ParticipantState state;
    private int eligibleCommittedRounds;
    private int consecutiveAbsentCommittedRounds;
    private boolean returnedAfterThreeRoundAbsence;
    private boolean presentAtSettlement;
    private int kills;

    public ParticipantRewardState(UUID playerId, Team team, ParticipantState state) {
        this.playerId = java.util.Objects.requireNonNull(playerId, "playerId");
        this.team = java.util.Objects.requireNonNull(team, "team");
        this.state = team == Team.SPECTATOR ? ParticipantState.SPECTATING
                : java.util.Objects.requireNonNull(state, "state");
    }

    public UUID playerId() { return playerId; }
    public Team team() { return team; }
    public ParticipantState state() { return state; }
    public int eligibleCommittedRounds() { return eligibleCommittedRounds; }
    public int consecutiveAbsentCommittedRounds() { return consecutiveAbsentCommittedRounds; }
    public boolean returnedAfterThreeRoundAbsence() { return returnedAfterThreeRoundAbsence; }
    public boolean presentAtSettlement() { return presentAtSettlement; }
    public int kills() { return kills; }

    public void changeTeam(Team team) {
        this.team = java.util.Objects.requireNonNull(team, "team");
        if (team == Team.SPECTATOR) state = ParticipantState.SPECTATING;
    }
    public void activateForNextRound() { state = ParticipantState.ACTIVE; }
    public void disconnect() { state = ParticipantState.DISCONNECTED; }
    public void leave() { state = ParticipantState.LEFT; presentAtSettlement = false; }

    public void reconnect() {
        if (consecutiveAbsentCommittedRounds >= 3) returnedAfterThreeRoundAbsence = true;
        consecutiveAbsentCommittedRounds = 0;
        state = ParticipantState.SPECTATING;
        presentAtSettlement = true;
    }

    public void commitRound(boolean eligibleAndPresent) {
        if (state == ParticipantState.ACTIVE && eligibleAndPresent) {
            eligibleCommittedRounds++;
            consecutiveAbsentCommittedRounds = 0;
            presentAtSettlement = true;
        } else if (state == ParticipantState.DISCONNECTED) {
            consecutiveAbsentCommittedRounds++;
            presentAtSettlement = false;
        }
    }

    public void addKill() { kills++; }

    public boolean receivesReward() {
        return team != Team.SPECTATOR && presentAtSettlement && state != ParticipantState.LEFT && eligibleCommittedRounds > 0;
    }

    public boolean losesHalfOnDefeat() {
        return returnedAfterThreeRoundAbsence;
    }
}
