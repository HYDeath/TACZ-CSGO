package cn.yaoguang.csgoarena.service;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ticket-driven TDM respawns. A death issues exactly one ticket; the respawn
 * event claims it one-shot. Tickets are bound to a room and a match
 * generation, so respawns from a finished or replaced match can never fire,
 * and stale tickets are swept when the room's match ends.
 *
 * <p>Thread-safe: issue/claim run on different Folia threads (global scheduler
 * vs the player's region thread).
 */
public final class TdmRespawnService {

    public record Ticket(UUID playerId, UUID roomId, long matchGeneration,
                         String nonce, long createdAtMillis) {}

    private final ConcurrentHashMap<UUID, Ticket> tickets = new ConcurrentHashMap<>();

    /** Issues (or replaces) the player's respawn ticket for the given match. */
    public Ticket issue(UUID playerId, UUID roomId, long matchGeneration) {
        Ticket ticket = new Ticket(playerId, roomId, matchGeneration,
                UUID.randomUUID().toString(), System.currentTimeMillis());
        tickets.put(playerId, ticket);
        return ticket;
    }

    public Optional<Ticket> peek(UUID playerId) {
        return Optional.ofNullable(tickets.get(playerId));
    }

    /**
     * One-shot atomic claim. Succeeds only when a ticket exists for exactly
     * this room and match generation; concurrent claims get at most one win.
     */
    public Optional<Ticket> claim(UUID playerId, UUID roomId, long matchGeneration) {
        Ticket ticket = tickets.get(playerId);
        if (ticket == null || !ticket.roomId().equals(roomId)
                || ticket.matchGeneration() != matchGeneration) {
            return Optional.empty();
        }
        return tickets.remove(playerId, ticket) ? Optional.of(ticket) : Optional.empty();
    }

    public void cancel(UUID playerId) { tickets.remove(playerId); }

    /** Cancels every outstanding ticket of a room (match end, room close). */
    public void cancelRoom(UUID roomId) {
        tickets.values().removeIf(ticket -> ticket.roomId().equals(roomId));
    }

    public int size() { return tickets.size(); }
}
