package com.tacz.guns.csgo.client;

import java.util.List;
import java.util.UUID;

public final class CsgoMatchHudState {
    public record Face(UUID id, String name, boolean alive, boolean hasBomb) {
        public Face(UUID id, String name, boolean alive) {
            this(id, name, alive, false);
        }
    }

    private static boolean active;
    private static boolean tdm;
    private static String phase = "";
    private static int roundNumber;
    private static int tScore;
    private static int ctScore;
    private static int winTarget;
    private static int secondsLeft;
    private static boolean bombPlanted;
    private static List<Face> terrorists = List.of();
    private static List<Face> counterTerrorists = List.of();
    private static long receivedAt;

    private CsgoMatchHudState() {}

    public static void apply(boolean matchActive, boolean teamDeathmatch, String matchPhase,
                             int round, int t, int ct, int target, int seconds, boolean planted,
                             List<Face> tFaces, List<Face> ctFaces) {
        active = matchActive;
        tdm = teamDeathmatch;
        phase = matchPhase == null ? "" : matchPhase;
        roundNumber = round;
        tScore = t;
        ctScore = ct;
        winTarget = target;
        secondsLeft = Math.max(0, seconds);
        bombPlanted = planted;
        terrorists = tFaces == null ? List.of() : List.copyOf(tFaces);
        counterTerrorists = ctFaces == null ? List.of() : List.copyOf(ctFaces);
        receivedAt = System.currentTimeMillis();
    }

    public static void clear() {
        apply(false, false, "", 0, 0, 0, 0, 0, false, List.of(), List.of());
    }

    public static boolean matchActive() {
        if (!active) return false;
        if (System.currentTimeMillis() - receivedAt > 8000L) {
            clear();
            return false;
        }
        return true;
    }

    public static boolean visible() {
        return active && System.currentTimeMillis() - receivedAt < 2500L;
    }

    public static boolean freezeLocked() {
        return visible() && "FREEZE".equalsIgnoreCase(phase);
    }

    public static boolean tdm() { return tdm; }
    public static String phase() { return phase; }
    public static int roundNumber() { return roundNumber; }
    public static int tScore() { return tScore; }
    public static int ctScore() { return ctScore; }
    public static int winTarget() { return winTarget; }
    public static int secondsLeft() { return secondsLeft; }
    public static boolean bombPlanted() { return bombPlanted; }
    public static List<Face> terrorists() { return terrorists; }
    public static List<Face> counterTerrorists() { return counterTerrorists; }

    public static boolean isCounterTerrorist(UUID playerId) {
        if (playerId == null) return false;
        for (Face face : counterTerrorists) {
            if (playerId.equals(face.id())) return true;
        }
        for (Face face : terrorists) {
            if (playerId.equals(face.id())) return false;
        }
        return bombPlanted && active && !tdm;
    }
}
