package cn.yaoguang.taczbridge.network;

/**
 * What others near by hear of the hands of a player in a match. The client has the sounds, from the animation of the gun.
 * CS2's distances are not in its files, these are ours: a step carries 36 blocks.
 */
enum HandSound {
    RELOAD(24), RELOAD_EMPTY(24), SHELL(24), RELOAD_END(24), DRAW(16), ZOOM(16),
    /** Whoever has walked away meanwhile has to hear it, too. */
    STOP(48);

    final int carries;

    HandSound(int carries) { this.carries = carries; }

    /** Clients that do not know it play nothing. */
    String id() { return "hands_" + name().toLowerCase(java.util.Locale.ROOT); }
}
