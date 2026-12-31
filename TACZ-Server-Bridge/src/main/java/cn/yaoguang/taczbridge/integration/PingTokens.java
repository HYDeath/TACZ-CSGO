package cn.yaoguang.taczbridge.integration;

import java.util.ArrayDeque;

/** How often one player can ping: five times, and each of them comes back by itself (player_ping_token_cooldown). */
final class PingTokens {
    static final int MOST = 5;
    static final long BACK_NANOS = 20_000_000_000L;

    private final ArrayDeque<Long> used = new ArrayDeque<>(MOST);

    /** @return whether there was one left, which is used now */
    boolean take(long now) {
        while (!used.isEmpty() && now - used.peek() >= BACK_NANOS) used.remove();
        if (used.size() >= MOST) return false;
        used.add(now);
        return true;
    }
}
