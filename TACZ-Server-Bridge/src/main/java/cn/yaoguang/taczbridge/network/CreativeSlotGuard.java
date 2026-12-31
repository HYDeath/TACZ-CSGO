package cn.yaoguang.taczbridge.network;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.item.ProxyItemReader;
import cn.yaoguang.taczbridge.listener.PlayerJoinListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.DecoderException;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * Netty inbound handler injected into each player's pipeline on join.
 *
 * <p>Handles two classes of TACZ-induced packet errors that would otherwise
 * disconnect the player:
 *
 * <ol>
 *   <li><b>Unknown registry ID in {@code set_creative_mode_slot}</b> — the TACZ
 *       Fabric client sends a TACZ gun item whose item type is not registered on
 *       this Paper/Folia server. The server's packet decoder cannot resolve the
 *       registry ID and throws a {@link DecoderException}.</li>
 *   <li><b>Oversized vanilla packets ("larger than I expected")</b> — the TACZ
 *       Fabric mod injects extra bytes (mod state flags) into certain vanilla
 *       outgoing packets via Mixin. The server reads the vanilla portion of the
 *       packet and finds leftover bytes. This manifests on packets such as
 *       {@code accept_teleportation}, {@code use_item}, and others.</li>
 * </ol>
 *
 * <p>In both cases the safest action is to silently drop the malformed packet.
 * No game state is corrupted: the server simply ignores the problematic message
 * and the player remains connected.
 *
 * <p>All other exceptions propagate normally so unrelated errors still disconnect.
 */
public final class CreativeSlotGuard extends ChannelInboundHandlerAdapter {

    /** Identifier used when adding this handler to the pipeline. */
    public static final String HANDLER_NAME = "tacz_creative_slot_guard";

    /** Minimum gap between forced inventory resyncs, per player (P5 bandwidth fix). */
    private static final long RESYNC_MIN_INTERVAL_MS = 1000L;

    private final TaczBridgePlugin plugin;

    /**
     * Timestamp (ms) of the last inventory resync scheduled for this channel.
     * This handler is injected once per player pipeline, so a plain instance
     * field is per-player. Accessed only from the Netty IO thread for this
     * channel (exceptionCaught), so no synchronization is needed.
     */
    private long lastResyncMs = 0L;

    // ── Inbound packet-rate diagnostics (问题1「发包过多被踢」根因定位) ──────────────
    //
    // 仅针对安装了 TACZ Fabric mod 的玩家做速率监控（检测到 tacz: plugin channel 即判定）。
    // 未装 MOD 的纯 vanilla 玩家正常游玩约 40-55 包/秒（20/s tick-end + 20/s 移动 + 操作），
    // 不属于 TACZ 发包问题的排查范围，直接跳过以避免误报和多余日志。
    //
    // 阈值 340/5s = 68/s：Paper 默认踢人约 355/5s，留出15包裕量早报警；
    // 正常 TACZ 玩家开枪约 50-60/s，持续高于 68/s 才意味着异常。
    //
    // 仅统计 + 日志，不丢弃、不改包；所有字段仅由本 channel 的 Netty IO 线程访问，无需同步。
    private static final long   RATE_WINDOW_MS      = 5_000L;
    /** 窗口内入站包数超过此值即打印直方图（Paper 默认约 71 包/秒 ≈ 355 包/5 秒；留出裕度早报警）。 */
    private static final int    RATE_LOG_THRESHOLD  = 340;
    private long                windowStartMs       = 0L;
    private int                 windowTotal         = 0;
    private final Map<String, Integer> windowHistogram = new HashMap<>();
    /**
     * 延迟缓存：null = 尚未确认，true = 玩家装有 TACZ Fabric mod，false = 纯 vanilla。
     * 通过 getListeningPluginChannels() 检测 tacz: 频道来判断，首次确认后不再重复查询。
     */
    private Boolean hasTaczMod = null;

    /** At most one decode-error line per connection per interval; a client can send these in a loop. */
    private static final long DECODE_ERROR_LOG_INTERVAL_MS = 5_000L;
    private long lastDecodeErrorLogMs = 0L;
    private int suppressedDecodeErrors = 0;

    public CreativeSlotGuard(TaczBridgePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (shouldDropVanillaCombat(ctx, msg) || movesTheCamera(ctx, msg)) {
            return;
        }
        recordInbound(ctx, msg);
        watchAim(ctx, msg);
        super.channelRead(ctx, msg);
    }

    /** The looks of a player and the ends of their ticks, in the order in which the shots between them came. */
    private void watchAim(ChannelHandlerContext ctx, Object msg) {
        if (msg == null) return;
        LookPackets.Kind kind = LookPackets.kindOf(msg);
        if (kind == LookPackets.Kind.OTHER) return;
        Player player = ctx.channel().attr(PlayerJoinListener.PLAYER_KEY).get();
        if (player == null || plugin.getShootHandler() == null) return;
        if (kind == LookPackets.Kind.TICK_END) {
            plugin.getShootHandler().endedTick(player);
        } else {
            ShotAim look = LookPackets.look(msg);
            if (look != null) plugin.getShootHandler().looked(player, look);
        }
    }

    /**
     * The spectator menu takes a dead player to anybody, also to an enemy, and so does a click on whoever
     * is in the sight of the one they watch. Paper asks the match through events; Folia has none for this,
     * so the request ends here. The match goes to the player of the menu itself when they may be watched.
     */
    private boolean movesTheCamera(ChannelHandlerContext ctx, Object msg) {
        if (msg == null || !CameraPackets.isOne(msg)) return false;
        Player player = ctx.channel().attr(PlayerJoinListener.PLAYER_KEY).get();
        if (player == null || plugin.getCombatGate() == null || !plugin.getCombatGate().controlsCamera(player)) return false;
        java.util.UUID wanted = CameraPackets.wanted(msg);
        if (wanted != null) plugin.getCombatGate().watch(player, wanted);
        return true;
    }

    /**
     * TACZ already owns left-click. Forwarding vanilla swing / destroy-block
     * while a proxy gun or knife is held is what pushed 9995W to ~71/s.
     */
    private boolean shouldDropVanillaCombat(ChannelHandlerContext ctx, Object msg) {
        String packetName = msg == null ? "" : msg.getClass().getSimpleName();
        if (!GunCombatPacketFilter.isCandidate(packetName)) {
            return false;
        }
        Player player = ctx.channel().attr(PlayerJoinListener.PLAYER_KEY).get();
        if (player == null || !player.isOnline()) {
            return false;
        }
        ItemStack hand;
        try {
            hand = player.getInventory().getItemInMainHand();
        } catch (Throwable ignored) {
            return false;
        }
        boolean holdingWeapon = ProxyItemReader.isProxyGun(hand)
                || ProxyItemReader.readMeleeId(hand) != null;
        return GunCombatPacketFilter.shouldDrop(packetName, readActionName(msg), holdingWeapon);
    }

    private static String readActionName(Object msg) {
        for (String methodName : new String[]{"getAction", "action"}) {
            try {
                Object action = msg.getClass().getMethod(methodName).invoke(msg);
                return action == null ? "" : String.valueOf(action);
            } catch (ReflectiveOperationException ignored) {
            }
        }
        return "";
    }

    /**
     * 记录一个入站包到滚动窗口直方图。
     * <p>仅对安装了 TACZ Fabric mod 的玩家统计：
     * 未装 MOD 的纯 vanilla 玩家正常游玩约 40-55 包/秒，不在 TACZ 发包问题的排查范围内，
     * 直接跳过以避免误报。窗口到期时，若入站总数达到告警阈值，打印 Top-8 入站包类型。
     */
    private void recordInbound(ChannelHandlerContext ctx, Object msg) {
        // 跳过未装 TACZ mod 的纯 vanilla 玩家，避免对正常游玩行为误报
        if (!resolveHasTaczMod(ctx)) return;

        long now = System.currentTimeMillis();
        if (windowStartMs == 0L) {
            windowStartMs = now;
        } else if (now - windowStartMs >= RATE_WINDOW_MS) {
            flushWindow(ctx, now);
        }
        windowTotal++;
        String key = msg == null ? "null" : msg.getClass().getSimpleName();
        windowHistogram.merge(key, 1, Integer::sum);
    }

    /**
     * 延迟检测本玩家是否安装了 TACZ Fabric mod。
     * <p>通过 {@link Player#getListeningPluginChannels()} 查询客户端已注册的 plugin channel：
     * TACZ Fabric mod 在加入时会注册 {@code tacz:} 频道。当前客户端只注册 {@code tacz:mux}。
     * 首次确认后结果缓存，不再重复查询。
     *
     * <p>若 player 为 null 或频道列表尚为空（join 流程未完成），保守地返回 {@code true}（继续监控）
     * 但不缓存，以便下次再试。
     */
    private boolean resolveHasTaczMod(ChannelHandlerContext ctx) {
        if (hasTaczMod != null) return hasTaczMod;
        Player player = ctx.channel().attr(PlayerJoinListener.PLAYER_KEY).get();
        if (player == null) return true; // 尚未绑定 player，保守监控，不缓存
        java.util.Set<String> channels = TaczMux.channelsOf(player); // this is the network thread
        if (channels == null || channels.isEmpty()) return true; // 频道列表尚未到达，不缓存
        // 频道列表已到达，可以做最终判断并缓存
        hasTaczMod = channels.stream().anyMatch(ch -> ch.startsWith("tacz:"));
        return hasTaczMod;
    }

    /** 打印（如超阈值）并重置当前统计窗口。 */
    private void flushWindow(ChannelHandlerContext ctx, long now) {
        if (windowTotal >= RATE_LOG_THRESHOLD) {
            Player player = ctx.channel().attr(PlayerJoinListener.PLAYER_KEY).get();
            String name = player != null ? player.getName() : "<unknown>";
            long elapsed = Math.max(1L, now - windowStartMs);
            double perSec = windowTotal * 1000.0 / elapsed;
            StringBuilder sb = new StringBuilder();
            sb.append("[TaczBridge] 入站发包速率告警: ").append(name)
              .append(" 在 ").append(elapsed).append("ms 内收到 ").append(windowTotal)
              .append(" 包 (≈").append(String.format("%.1f", perSec)).append("/s). Top 类型:");
            windowHistogram.entrySet().stream()
                    .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                    .limit(8)
                    .forEach(e -> sb.append(' ').append(e.getKey()).append('=').append(e.getValue()));
            plugin.getLogger().warning(sb.toString());
        }
        windowStartMs = now;
        windowTotal = 0;
        windowHistogram.clear();
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        // Netty path deliberately performs no Bukkit lookup or inventory resync.
        if (isTaczPacketError(cause)) {
            long now = System.currentTimeMillis();
            if (lastDecodeErrorLogMs == 0L || now - lastDecodeErrorLogMs >= DECODE_ERROR_LOG_INTERVAL_MS) {
                Player player = ctx.channel().attr(PlayerJoinListener.PLAYER_KEY).get();
                String name = player == null ? "<unknown>" : player.getName();
                plugin.getLogger().warning("[TaczBridge][TACZ-DIAG][decode-error] player=" + name
                        + " cause=" + cause.getClass().getSimpleName() + ":" + cause.getMessage()
                        + (suppressedDecodeErrors > 0 ? " (+" + suppressedDecodeErrors + " suppressed)" : ""));
                lastDecodeErrorLogMs = now;
                suppressedDecodeErrors = 0;
            } else {
                suppressedDecodeErrors++;
            }
            // 创造栏中的 TACZ 原始物品在 Paper 无法解析时，只丢弃这一帧。
            // 不做 updateInventory，避免错误帧触发库存回写洪水。
            if (isCreativeSlotDecodeError(cause)) {
                return;
            }
            super.exceptionCaught(ctx, cause);
            return;
        }
        super.exceptionCaught(ctx, cause);
    }

    private static boolean isCreativeSlotDecodeError(Throwable cause) {
        if (cause == null) return false;
        String msg = cause.getMessage();
        if (msg != null && (msg.contains("set_creative_mode_slot")
                || msg.contains("bundle_item_selected")
                || msg.contains("accept_teleportation")
                || msg.contains("use_item"))) return true;
        return isCreativeSlotDecodeError(cause.getCause());
    }

    /**
     * Returns true only for a creative-slot decode failure caused by an unknown TACZ item.
     */
    private static boolean isTaczPacketError(Throwable cause) {
        if (cause == null) return false;
        String msg = cause.getMessage();
        if (msg != null && (msg.contains("set_creative_mode_slot")
                || msg.contains("bundle_item_selected")
                || msg.contains("accept_teleportation")
                || msg.contains("use_item"))) return true;
        return isTaczPacketError(cause.getCause());
    }
}

