package cn.sh1rocu.tacz.client;

/** Scripted match clients (-PtaczArenaRole) take no real mouse or keyboard input: one stray click changes the match. */
public final class TaczDevInputLock {
    public static final boolean ON = !System.getProperty("tacz.dev.arena.role", "").isBlank();

    /** The script itself presses a key as the system would. */
    static boolean scripted;

    private TaczDevInputLock() {}

    public static boolean locked() { return ON && !scripted; }
}
