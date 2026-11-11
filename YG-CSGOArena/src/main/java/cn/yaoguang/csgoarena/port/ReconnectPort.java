package cn.yaoguang.csgoarena.port;

import cn.yaoguang.csgoarena.domain.Team;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Durable reconnect tickets. One ticket per player, replaced on every
 * disconnect; a ticket is claimed exactly once and survives server restarts.
 */
public interface ReconnectPort {
    enum ClaimStatus { CLAIMED, NOT_FOUND, EXPIRED, MISMATCH, ALREADY_CLAIMED }

    /** Disconnect location; {@code world} identifies the Bukkit world by name. */
    record Position(String world, double x, double y, double z, float yaw, float pitch) {
        public Position {
            java.util.Objects.requireNonNull(world, "world");
        }
    }

    record Ticket(UUID roomId, String matchId, String roundId, UUID playerId,
                  Team team, boolean alive, long rosterRevision, String nonce,
                  Instant createdAt, Instant expiresAt, Position position) {
        public Ticket {
            java.util.Objects.requireNonNull(roomId, "roomId");
            java.util.Objects.requireNonNull(matchId, "matchId");
            java.util.Objects.requireNonNull(roundId, "roundId");
            java.util.Objects.requireNonNull(playerId, "playerId");
            java.util.Objects.requireNonNull(team, "team");
            java.util.Objects.requireNonNull(nonce, "nonce");
            java.util.Objects.requireNonNull(createdAt, "createdAt");
            java.util.Objects.requireNonNull(expiresAt, "expiresAt");
            // position may be null when the disconnect location was unavailable
        }

        public boolean expired(Instant now) { return now.isAfter(expiresAt); }
    }

    record Claim(ClaimStatus status, Ticket ticket) {}

    void save(Ticket ticket);
    Optional<Ticket> peek(UUID playerId, Instant now);
    Claim claim(UUID playerId, String matchId, long rosterRevision, String nonce, Instant now);
    void acknowledge(UUID playerId, String nonce);
    void releaseClaim(UUID playerId, String nonce);
    void remove(UUID playerId);
}
