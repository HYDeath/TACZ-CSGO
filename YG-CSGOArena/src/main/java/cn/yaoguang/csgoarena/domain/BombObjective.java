package cn.yaoguang.csgoarena.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Pure-domain bomb objective. Holds the logical state machine and a tick-driven
 * fuse countdown; it deliberately carries no Bukkit types so it stays unit
 * testable. Server-side rendering (bossbars, item/text displays, sounds) lives
 * in the Bridge C4 runtime, which mirrors this model.
 */
public final class BombObjective {
    public enum State { CARRIED, DROPPED, PLANTING, PLANTED, DEFUSING, DEFUSED, EXPLODED }

    private State state;
    private UUID carrier;
    private BombSite site;
    private Instant plantedAt;
    private int fuseTicks;
    private int ticksRemaining;
    private long revision;
    private String dropWorld;
    private double dropX;
    private double dropY;
    private double dropZ;
    private boolean hasDropLocation;

    public BombObjective(UUID carrier) {
        this.carrier = Objects.requireNonNull(carrier, "carrier");
        this.state = State.CARRIED;
    }

    public State state() { return state; }
    public long revision() { return revision; }
    public Optional<UUID> carrier() { return Optional.ofNullable(carrier); }
    public Optional<BombSite> site() { return Optional.ofNullable(site); }
    public Optional<Instant> plantedAt() { return Optional.ofNullable(plantedAt); }
    public int fuseTicks() { return fuseTicks; }
    public int ticksRemaining() { return ticksRemaining; }
    public boolean isPlanted() { return state == State.PLANTED; }

    /** True once the bomb has been planted this round, including after defuse/explode. */
    public boolean countsAsPlantedForEconomy() {
        return state == State.PLANTED || state == State.DEFUSING
                || state == State.DEFUSED || state == State.EXPLODED;
    }

    public void drop() {
        if (state != State.CARRIED) throw new IllegalStateException("only a carried bomb can be dropped");
        carrier = null;
        state = State.DROPPED;
        revision++;
    }

    public void markDrop(String world, double x, double y, double z) {
        if (world == null || world.isBlank() || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            return;
        }
        this.dropWorld = world;
        this.dropX = x;
        this.dropY = y;
        this.dropZ = z;
        this.hasDropLocation = true;
        revision++;
    }

    public Optional<DropLocation> dropLocation() {
        return hasDropLocation ? Optional.of(new DropLocation(dropWorld, dropX, dropY, dropZ)) : Optional.empty();
    }

    private void clearDropLocation() {
        dropWorld = null;
        dropX = 0;
        dropY = 0;
        dropZ = 0;
        hasDropLocation = false;
    }

    public void pickup(UUID playerId) {
        if (state != State.DROPPED) throw new IllegalStateException("only a dropped bomb can be picked up");
        carrier = Objects.requireNonNull(playerId, "playerId");
        state = State.CARRIED;
        clearDropLocation();
        revision++;
    }

    public void plant(BombSite site, Instant when) {
        if (state != State.CARRIED && state != State.DROPPED && state != State.PLANTING) {
            throw new IllegalStateException("bomb cannot be planted from state " + state);
        }
        this.site = Objects.requireNonNull(site, "site");
        this.plantedAt = Objects.requireNonNull(when, "when");
        this.state = State.PLANTED;
        this.ticksRemaining = fuseTicks > 0 ? fuseTicks : ticksRemaining;
        this.carrier = null;
        clearDropLocation();
        revision++;
    }

    /** Arms the fuse duration used for {@link #tickFuse()} once planted. */
    public void armFuse(int totalTicks) {
        this.fuseTicks = Math.max(0, totalTicks);
        if (state == State.PLANTED) this.ticksRemaining = this.fuseTicks;
        revision++;
    }

    /** Advances the planted countdown by one tick. Returns true when it hits zero this tick. */
    public boolean tickFuse() {
        if (state != State.PLANTED || ticksRemaining <= 0) return false;
        ticksRemaining--;
        revision++;
        return ticksRemaining <= 0;
    }

    public record DropLocation(String world, double x, double y, double z) {}

    public void defuse() {
        if (state != State.PLANTED && state != State.DEFUSING) {
            throw new IllegalStateException("only a planted bomb can be defused");
        }
        state = State.DEFUSED;
        ticksRemaining = 0;
        revision++;
    }

    public void explode() {
        if (state != State.PLANTED) throw new IllegalStateException("only a planted bomb can explode");
        state = State.EXPLODED;
        ticksRemaining = 0;
        revision++;
    }
}
