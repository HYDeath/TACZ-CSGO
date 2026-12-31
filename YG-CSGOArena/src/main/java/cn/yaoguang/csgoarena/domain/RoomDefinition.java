package cn.yaoguang.csgoarena.domain;

import java.util.Objects;

public record RoomDefinition(String id, String displayName, String mapTemplateId, int minPlayers,
                             int maxPlayers, MatchRules rules,
                             GameMode gameMode, boolean allowMidJoin,
                             boolean allowSpectate, long stakeAmount,
                             boolean officialRewardFallback,
                             String boundsSpec, String tBuyzoneSpec, String ctBuyzoneSpec) {
    public enum GameMode { DEFUSAL, TEAM_DEATHMATCH }

    public RoomDefinition {
        Objects.requireNonNull(id, "id");
        displayName = displayName == null || displayName.isBlank() ? id : displayName;
        Objects.requireNonNull(mapTemplateId, "mapTemplateId");
        Objects.requireNonNull(rules, "rules");
        Objects.requireNonNull(gameMode, "gameMode");
        boundsSpec = boundsSpec == null ? "" : boundsSpec;
        tBuyzoneSpec = tBuyzoneSpec == null ? "" : tBuyzoneSpec;
        ctBuyzoneSpec = ctBuyzoneSpec == null ? "" : ctBuyzoneSpec;
        if (minPlayers < 1 || maxPlayers < minPlayers) throw new IllegalArgumentException("invalid room limits");
        if (stakeAmount < 0) throw new IllegalArgumentException("stake must not be negative");
    }

    public RoomDefinition(String id, String mapTemplateId, int minPlayers,
                          int maxPlayers, int roundsToWin) {
        this(id, id, mapTemplateId, minPlayers, maxPlayers,
                MatchRules.competitive(roundsToWin), GameMode.DEFUSAL,
                true, true, 0L, true, "", "", "");
    }

    public RoomDefinition(String id, String mapTemplateId, int minPlayers,
                          int maxPlayers, int roundsToWin, GameMode gameMode,
                          boolean allowMidJoin, boolean allowSpectate,
                          long stakeAmount) {
        this(id, id, mapTemplateId, minPlayers, maxPlayers,
                rulesFor(gameMode, roundsToWin), gameMode,
                allowMidJoin, allowSpectate, stakeAmount, stakeAmount <= 0L,
                "", "", "");
    }

    public RoomDefinition(String id, String displayName, String mapTemplateId, int minPlayers,
                          int maxPlayers, int roundsToWin, GameMode gameMode,
                          boolean allowMidJoin, boolean allowSpectate,
                          long stakeAmount, String boundsSpec,
                          String tBuyzoneSpec, String ctBuyzoneSpec) {
        this(id, displayName, mapTemplateId, minPlayers, maxPlayers,
                rulesFor(gameMode, roundsToWin), gameMode,
                allowMidJoin, allowSpectate, stakeAmount, stakeAmount <= 0L,
                boundsSpec, tBuyzoneSpec, ctBuyzoneSpec);
    }

    public int roundsToWin() { return rules.roundsToWin(); }

    /** Brings in what the map asks for; {@code oldMap} is what an earlier map had asked for. */
    public RoomDefinition onMap(RoomRules oldMap, RoomRules newMap) {
        return withRules(rules.withRoom(rules.room().movedTo(oldMap, newMap)));
    }

    public RoomDefinition withRules(MatchRules changed) {
        return new RoomDefinition(id, displayName, mapTemplateId, minPlayers, maxPlayers, changed, gameMode,
                allowMidJoin, allowSpectate, stakeAmount, officialRewardFallback, boundsSpec, tBuyzoneSpec, ctBuyzoneSpec);
    }

    public RoomDefinition withMidJoin(boolean allowed) {
        return new RoomDefinition(id, displayName, mapTemplateId, minPlayers, maxPlayers, rules, gameMode,
                allowed, allowSpectate, stakeAmount, officialRewardFallback, boundsSpec, tBuyzoneSpec, ctBuyzoneSpec);
    }

    private static MatchRules rulesFor(GameMode mode, int target) {
        return mode == GameMode.TEAM_DEATHMATCH ? MatchRules.teamDeathmatch(target) : MatchRules.competitive(target);
    }
}
