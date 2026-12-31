package com.tacz.guns.client.gameplay;

/**
 * Counts the rounds of the gun in the hand down with the shots of this client.
 *
 * <p>The server owns the magazine, but its answer is late, and now and then an older number comes once more.
 * With that alone an automatic gun goes on firing out of an empty magazine, with sound and recoil and no bullet:
 * one or two shots more at a ping of 100 ms.
 */
public final class RoundsInFlight {
    /** The gun in the hand of this client's player. */
    public static final RoundsInFlight HELD = new RoundsInFlight();
    /** This long after the last shot the server's number counts again, also when it is higher: a shot was refused. Shorter than any reload. */
    static final long SETTLED_MS = 1_200L;

    private Object gun;
    private int slot = -1;
    private int left;
    private long lastShotAt;

    /** @return the rounds that are really left when the server's magazine says {@code rounds} */
    public synchronized int left(Object gun, int slot, int rounds, long now) {
        boolean same = slot == this.slot && gun.equals(this.gun);
        if (!same || rounds < left || now - lastShotAt > SETTLED_MS) left = rounds;
        this.gun = gun;
        this.slot = slot;
        return left;
    }

    /** A shot goes out now. */
    public synchronized void fired(Object gun, int slot, int rounds, long now) {
        left = Math.max(0, left(gun, slot, rounds, now) - 1);
        lastShotAt = now;
    }
}
