package cn.yaoguang.csgoarena.service;

/**
 * Decides how CSGO should snapshot a player when another plugin may already
 * own the survival pack. Pure so the silent-skip path can be unit-tested.
 */
public final class ForeignCapturePolicy {
    public enum ParkedPack { PRESENT, ABSENT, UNKNOWN }

    public enum Decision {
        /** CSGO is first writer: capture and claim as owner. */
        OWNED,
        /** Leftover PDC only, no parked pack: clear PDC then capture as owner. */
        STALE_PDC,
        /** Another plugin still owns the pack: capture a safety journal, then clear hands. */
        FOREIGN
    }

    private ForeignCapturePolicy() {}

    public static Decision decide(boolean inMemoryForeignOwner, boolean pdcForeign,
                                  boolean inForeignZone, ParkedPack parked) {
        boolean foreign = inMemoryForeignOwner || pdcForeign || inForeignZone;
        if (!foreign) return Decision.OWNED;
        boolean pdcOnly = pdcForeign && !inMemoryForeignOwner && !inForeignZone;
        if (pdcOnly && parked == ParkedPack.ABSENT) return Decision.STALE_PDC;
        return Decision.FOREIGN;
    }

    public static String foreignOwnerLabel(String memoryOwner, String pdcOwner, boolean inForeignZone) {
        if (notBlank(memoryOwner)) return memoryOwner;
        if (notBlank(pdcOwner)) return pdcOwner;
        if (inForeignZone) return "foreign-zone";
        return "claim-denied";
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
