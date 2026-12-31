package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.port.TaczClientPort;
import org.bukkit.entity.Player;

/**
 * Detects whether a player has the TACZ Fabric client.
 *
 * <p>Present when the client registered a {@code tacz:} plugin channel, or when
 * Bridge confirmed the timestamp / C2S handshake. An empty channel list is
 * {@link Status#UNKNOWN} (join handshake not finished) — treated as deny so a
 * vanilla client cannot sneak into a room before channels arrive.
 *
 * <p>Playing a match may ask for more than watching one: a client that knows the CS2 recoil
 * ({@link #evaluatePlay}). This keeps the match fair between honest players with different
 * versions. It is no protection against cheats, a modified client can claim to be new.
 */
public final class TaczClientPresence {
    public static final String CHANNEL_PREFIX = "tacz:";

    public enum Status { PRESENT, ABSENT, UNKNOWN, OUTDATED }

    private TaczClientPresence() {}

    public static Status evaluate(Iterable<String> channels, boolean handshakeConfirmed) {
        if (handshakeConfirmed) return Status.PRESENT;
        if (channels == null) return Status.UNKNOWN;
        boolean any = false;
        for (String channel : channels) {
            if (channel == null || channel.isEmpty()) continue;
            any = true;
            if (channel.startsWith(CHANNEL_PREFIX)) return Status.PRESENT;
        }
        return any ? Status.ABSENT : Status.UNKNOWN;
    }

    /**
     * The channels a client listens on, from any thread. The set grows on the player's own thread while he
     * joins, and Paper's copy of it can fail in that moment; on a network thread that would throw him out.
     */
    public static java.util.Set<String> channelsOf(Player player) {
        return whileGrowing(player::getListeningPluginChannels);
    }

    /** A copy of a set that grows in that moment fails in more than one way: out of bounds, null or modified. */
    static java.util.Set<String> whileGrowing(java.util.function.Supplier<java.util.Set<String>> copy) {
        for (int attempt = 0; attempt < 5; attempt++) {
            try {
                return copy.get();
            } catch (RuntimeException growing) {
                Thread.onSpinWait();
            }
        }
        return java.util.Set.of();
    }

    public static Status statusOf(Player player) {
        if (player == null || !player.isOnline()) return Status.ABSENT;
        boolean handshake = false;
        var registration = player.getServer().getServicesManager().getRegistration(TaczClientPort.class);
        if (registration != null) {
            handshake = registration.getProvider().hasConfirmedHandshake(player.getUniqueId());
        }
        return evaluate(channelsOf(player), handshake);
    }

    /**
     * @param base        what {@link #evaluate} says about the client
     * @param matchClient whether the client has announced the channels of the new match client
     * @param required    whether the server lets only such clients play
     * @return {@link Status#OUTDATED} only once the client has said what it knows; until then it is unknown
     */
    public static Status evaluatePlay(Status base, Iterable<String> channels, boolean matchClient, boolean required) {
        if (base != Status.PRESENT || !required || matchClient) return base;
        return evaluate(channels, false) == Status.PRESENT ? Status.OUTDATED : Status.UNKNOWN;
    }

    /**
     * Whether to ask again a second later. A client names its channels one after the other while it joins: until
     * it is done, one with TACZ looks like one without it, or like an old one.
     *
     * @param asked how often it was asked before
     */
    public static boolean mayStillChange(Status status, int asked) {
        return switch (status) {
            case PRESENT -> false;
            case ABSENT, UNKNOWN -> asked < 5;
            case OUTDATED -> asked < 2;
        };
    }

    public static boolean isAllowed(Status status) {
        return status == Status.PRESENT;
    }

    public static boolean require(Player player) {
        Status status = statusOf(player);
        if (isAllowed(status)) return true;
        player.sendMessage(denyJoinMessage(status));
        return false;
    }

    public static String denyJoinMessage(Status status) {
        if (status == Status.OUTDATED) {
            return "§c[Arena] 你的 TACZ 枪械模组版本太旧，不能参加比赛。请更新 TACZ 后再来；观战不受影响。";
        }
        if (status == Status.UNKNOWN) {
            return "§e[Arena] 客户端尚未就绪。请稍等几秒再试；未安装 TACZ 枪械模组则无法加入房间。";
        }
        return "§c[Arena] 未检测到 TACZ 枪械模组。请安装配套枪械客户端后才能加入房间。";
    }

    public static String denyStartMessage() {
        return "§c[Arena] 房间内有玩家未安装 TACZ 枪械模组，或版本太旧，无法开赛。";
    }
}
