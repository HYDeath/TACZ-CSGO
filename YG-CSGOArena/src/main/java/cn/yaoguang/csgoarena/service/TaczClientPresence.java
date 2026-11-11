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
 */
public final class TaczClientPresence {
    public static final String CHANNEL_PREFIX = "tacz:";

    public enum Status { PRESENT, ABSENT, UNKNOWN }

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

    public static Status statusOf(Player player) {
        if (player == null || !player.isOnline()) return Status.ABSENT;
        boolean handshake = false;
        var registration = player.getServer().getServicesManager().getRegistration(TaczClientPort.class);
        if (registration != null) {
            handshake = registration.getProvider().hasConfirmedHandshake(player.getUniqueId());
        }
        return evaluate(player.getListeningPluginChannels(), handshake);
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
        if (status == Status.UNKNOWN) {
            return "§e[Arena] 客户端尚未就绪。请稍等几秒再试；未安装 TACZ 枪械模组则无法加入房间。";
        }
        return "§c[Arena] 未检测到 TACZ 枪械模组。请安装配套枪械客户端后才能加入房间。";
    }

    public static String denyStartMessage() {
        return "§c[Arena] 房间内有玩家未安装 TACZ 枪械模组，无法开赛。";
    }
}
