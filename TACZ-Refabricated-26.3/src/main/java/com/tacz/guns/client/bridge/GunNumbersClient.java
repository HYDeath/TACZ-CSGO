package com.tacz.guns.client.bridge;

import java.util.Map;

/** What guns do to a player outside of matches on this server. Without a word from it nothing is shown. */
public final class GunNumbersClient {
    /**
     * @param base       what the attachments start from
     * @param minus      taken off after them
     * @param body       health for each point that is left, a whole trigger pull, before the balance of the server
     * @param bodyFactor what the server makes of it
     * @param limit      the most one trigger pull does, 0 for none
     * @param blast      what the explosion of an explosive round adds
     * @param headBase   what the attachments start from for a head shot, 0 when they do not change it
     * @param headCap    the most that may come of it, 0 for no limit
     * @param explodes   with every round, not only with explosive ones
     */
    public record Numbers(float base, float minus, float body, float head, float bodyFactor, float headFactor,
                          float limit, float blast, float headBase, float headCap, boolean explodes) {
        /** @param attached what the attachments make of {@link #base} */
        public double body(double attached, boolean explosive) {
            return hit(attached, 1.0, body * bodyFactor, explosive);
        }

        /** @param headAttached what the attachments make of {@link #headBase} */
        public double head(double attached, double headAttached, boolean explosive) {
            double more = headBase <= 0 ? 1.0 : headCap > 0
                    ? Math.min(headCap, headAttached) / Math.min(headCap, headBase) : headAttached / headBase;
            return hit(attached, more, head * headFactor, explosive);
        }

        /**
         * These numbers in a fire mode of the gun, which changes them before the attachments do. CS2 numbers do not change.
         *
         * @param damage   added to {@link #base}
         * @param headMore added to {@link #headBase}
         */
        public Numbers inMode(float damage, float headMore) {
            if (headBase <= 0) return this;
            float now = Math.max(0, headBase + headMore);
            float part = headCap > 0 ? Math.min(headCap, now) / Math.min(headCap, headBase) : now / headBase;
            return new Numbers(Math.max(0, base + damage), minus, body, head * part, bodyFactor, headFactor, limit, blast, now, headCap, explodes);
        }

        /** The same steps as TaczShootHandler and GunBalance.bullet of the server plugin, without armour. */
        private double hit(double attached, double headGain, double point, boolean explosive) {
            double hit = Math.min(Math.max(0.0, attached - minus) * headGain, MOST_GAIN * Math.max(0.0, base - minus)) * point;
            if (limit > 0) hit = Math.min(limit, hit);
            return Math.min(most, hit + (explosive || explodes ? blast : 0.0));
        }
    }

    /** Attachments make a hit at most this many times as hard, on the head as well. */
    private static final double MOST_GAIN = 1.4;
    private static volatile double most = 20.0;
    private static volatile Map<String, Numbers> guns = Map.of();
    private static volatile boolean heard;

    private GunNumbersClient() {
    }

    /** @param mostOfAHit the limit of the server for one hit */
    public static void set(double mostOfAHit, Map<String, Numbers> numbers) {
        most = Math.min(20.0, mostOfAHit);
        guns = Map.copyOf(numbers);
        heard = true;
    }

    /**
     * Whether this server runs a plugin that knows the fire modes outside of matches: it fires one round for each packet of
     * a burst, and a gun that is put away keeps the time of its next shot. A server with the mod does neither.
     */
    public static boolean heard() {
        return heard;
    }

    public static void clear() {
        guns = Map.of();
        heard = false;
    }

    /** @return null when the server has said nothing about this gun */
    public static Numbers of(String gunId) {
        return guns.get(gunId);
    }
}
