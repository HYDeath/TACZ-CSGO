package cn.yaoguang.csgoarena.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Authoritative in-match top HUD. Hidden when {@link #active()} is false. */
public record MatchHudSnapshot(
        boolean active,
        boolean tdm,
        String phase,
        int roundNumber,
        int tScore,
        int ctScore,
        int winTarget,
        int secondsLeft,
        boolean bombPlanted,
        List<Face> terrorists,
        List<Face> counterTerrorists
) {
    public static final int MAX_FACES = 10;
    /** The phase before the first round; the others are the names of {@link RoundPhase}. */
    public static final String WARMUP = "WARMUP";

    public record Face(UUID id, String name, boolean alive, boolean hasBomb) {
        public Face(UUID id, String name, boolean alive) {
            this(id, name, alive, false);
        }
    }

    public MatchHudSnapshot {
        phase = phase == null ? "" : phase;
        terrorists = List.copyOf(cap(terrorists));
        counterTerrorists = List.copyOf(cap(counterTerrorists));
        secondsLeft = Math.max(0, secondsLeft);
    }

    public static MatchHudSnapshot hidden() {
        return new MatchHudSnapshot(false, false, "", 0, 0, 0, 0, 0, false, List.of(), List.of());
    }

    public static MatchHudSnapshot of(boolean tdm, String phase, int roundNumber,
                                      int tScore, int ctScore, int winTarget,
                                      int secondsLeft, boolean bombPlanted,
                                      List<Face> terrorists, List<Face> counterTerrorists) {
        return new MatchHudSnapshot(true, tdm, phase, roundNumber, tScore, ctScore, winTarget,
                secondsLeft, bombPlanted, terrorists, counterTerrorists);
    }

    public static List<Face> faces(Map<UUID, String> names, Map<UUID, Boolean> alive) {
        return faces(names, alive, null);
    }

    public static List<Face> faces(Map<UUID, String> names, Map<UUID, Boolean> alive, UUID bombCarrier) {
        List<Face> out = new ArrayList<>();
        names.entrySet().stream()
                .sorted(Comparator.comparing((Map.Entry<UUID, String> e) -> e.getValue() == null ? "" : e.getValue())
                        .thenComparing(e -> e.getKey().toString()))
                .forEach(e -> out.add(new Face(e.getKey(),
                        e.getValue() == null || e.getValue().isBlank() ? "Player" : e.getValue(),
                        Boolean.TRUE.equals(alive.get(e.getKey())),
                        bombCarrier != null && bombCarrier.equals(e.getKey()))));
        return cap(out);
    }

    public static int bombSecondsLeft(Instant plantedAt, int fuseTicks, Instant now) {
        if (plantedAt == null || fuseTicks <= 0) return 0;
        long total = fuseTicks / 20L;
        long elapsed = Math.max(0L, Duration.between(plantedAt, now).getSeconds());
        return (int) Math.max(0L, total - elapsed);
    }

    private static List<Face> cap(List<Face> faces) {
        if (faces == null || faces.isEmpty()) return List.of();
        return faces.size() <= MAX_FACES ? faces : faces.subList(0, MAX_FACES);
    }
}
