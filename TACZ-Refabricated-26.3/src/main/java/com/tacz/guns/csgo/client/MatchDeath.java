package com.tacz.guns.csgo.client;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.Screen;

/** In a match nobody sees the page of the game that says "You died": the server brings them back or lets them watch by itself. */
public final class MatchDeath {
    /** Whoever still lies there after that gets the page with its button: something has gone wrong. */
    static final long LONGEST_MS = 5_000L;
    /** The question comes with every tick as long as somebody is dead. */
    static final long PAUSE_MS = 1_000L;

    private static long since;
    private static long asked;

    private MatchDeath() {}

    /** Asked only for a player who is dead. */
    public static boolean noPage() {
        return CsgoNametagHider.matchActive() && noPage(System.currentTimeMillis());
    }

    static boolean noPage(long now) {
        if (now - asked > PAUSE_MS) since = now;
        asked = now;
        return now - since < LONGEST_MS;
    }

    /** @return what opens instead of this page */
    public static Screen instead(Screen screen) {
        if (!(screen instanceof DeathScreen) || !noPage()) return screen;
        // As the page would have done.
        KeyMapping.releaseAll();
        return null;
    }
}
