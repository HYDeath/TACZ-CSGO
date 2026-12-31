package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import org.bukkit.entity.Player;
import org.bukkit.plugin.ServicePriority;

import java.util.UUID;

/**
 * 与 YG-CSGOArena 的所有硬类型耦合（WeaponGiverPort / WeaponGiverService / CsgoArenaPlugin）
 * 集中在本类。TaczBridgePlugin 只在确认 Arena 插件已加载后才「调用」本类的静态方法——
 * JVM 对 invokestatic 目标类的解析是惰性的（执行时才加载本类及其 Arena 依赖），
 * 因此 Arena 缺失/过期时本类根本不会被加载，Bridge 主类可正常加载、其余功能（含枪械弹道/
 * 换弹/开火模式等）照常工作，只是跳过发枪集成并记一条警告。
 */
public final class ArenaIntegration {
    private ArenaIntegration() {}

    /**
     * 注册 WeaponGiverPort 服务并注入 Arena。仅当 YG-CSGOArena 已加载时由 TaczBridgePlugin 调用。
     * 内部再包一层 try/catch，防止 Arena 版本不匹配（方法签名变动等）导致抛错中断 onEnable。
     */
    public static void wire(TaczBridgePlugin plugin) {
        try {
            WeaponGiverService weaponGiver = new WeaponGiverService(plugin);
            plugin.getServer().getServicesManager().register(
                    cn.yaoguang.csgoarena.port.WeaponGiverPort.class,
                    weaponGiver, plugin, ServicePriority.Normal);

            cn.yaoguang.csgoarena.CsgoArenaPlugin arenaPlugin =
                    (cn.yaoguang.csgoarena.CsgoArenaPlugin)
                            plugin.getServer().getPluginManager().getPlugin("YG-CSGOArena");
            if (arenaPlugin != null) {
                arenaPlugin.injectWeaponGiver(weaponGiver);
                ArenaClientService clientService = new ArenaClientService(plugin, arenaPlugin);
                plugin.getServer().getServicesManager().register(
                        cn.yaoguang.csgoarena.port.ArenaClientPort.class,
                        clientService, plugin, ServicePriority.Normal);
                plugin.getServer().getPluginManager().registerEvents(clientService, plugin);
                plugin.getServer().getServicesManager().register(
                        cn.yaoguang.csgoarena.port.BombVisualPort.class,
                        new BombVisualService(plugin), plugin, ServicePriority.Normal);
                plugin.getServer().getServicesManager().register(
                        cn.yaoguang.csgoarena.port.TaczClientPort.class,
                        plugin.taczClients()::hasConfirmedHandshake, plugin, ServicePriority.Normal);
                var buyPort = plugin.getServer().getServicesManager().getRegistration(
                        cn.yaoguang.csgoarena.port.ArenaBuyPort.class);
                if (buyPort != null) {
                    plugin.getLogger().info("TACZServerBridge: ArenaBuyPort available for CSGO purchase adapter.");
                }
                plugin.getLogger().info("TACZServerBridge: WeaponGiverPort injected into YG-CSGOArena.");
                plugin.getSmokeVolumes().setMatchLos(matchLos());
                RadarService radar = new RadarService(plugin, arenaPlugin);
                clientService.setRadar(radar);
                plugin.setPings(new PingService(plugin, arenaPlugin, radar));
                plugin.setRadio(new RadioService(plugin, arenaPlugin, radar));
                plugin.setMates(new MatesService(plugin, arenaPlugin, radar));
            }
        } catch (Throwable t) {
            // Arena 版本不匹配或注入钩子变动：降级而非崩溃。
            plugin.getLogger().warning("TACZServerBridge: skipped YG-CSGOArena weapon-giver integration "
                    + "(version mismatch or hook changed): " + t);
        }
    }

    /** An open page asks for news again and again, also when nobody is there any more. */
    static boolean asksByItself(String action, String value) {
        return action.equals("refresh") || action.equals("lobby") || action.equals("admin") || action.equals("admin_radar") || "refresh".equals(value);
    }

    /**
     * CSGO lobby/admin/buy actions. Kept here so {@code TaczShootHandler} never
     * mentions Arena types; opening the GUI on a server without YG-CSGOArena
     * must not throw {@link NoClassDefFoundError} and kick the player.
     */
    public static void handleCsgoAction(TaczBridgePlugin plugin, Player player,
                                        String rawAction, String value, UUID requestId) {
        if (player == null || !player.isOnline()) return;
        var client = plugin.getServer().getServicesManager().load(cn.yaoguang.csgoarena.port.ArenaClientPort.class);
        if (client == null) {
            player.sendMessage("§c[TACZ] 本服未启用 CSGO 竞技场");
            return;
        }
        String action = rawAction == null ? "" : rawAction.toLowerCase(java.util.Locale.ROOT);
        var arenaPlugin = plugin.getServer().getPluginManager().getPlugin("YG-CSGOArena");
        if (!(arenaPlugin instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena)) {
            client.sendSnapshot(player, action, "CSGO Arena 未加载");
            return;
        }
        if (!asksByItself(action, value)) plugin.getCombatGate().active(player);
        switch (action) {
            case "refresh", "lobby", "admin" -> {
                if (action.equals("lobby")) arena.getRoomRulesGui().sendRoom(player);
                client.sendSnapshot(player, action, "");
            }
            case "rules" -> player.getScheduler().run(plugin, task -> arena.getRoomRulesGui().open(player), null);
            case "rule_set", "rule_reset", "rules_reset_all", "rule_midjoin", "rules_close" -> {
                String[] parts = value.split("\\|", -1);
                arena.getRoomRulesGui().request(player, action, parts[0], parts.length > 1 ? parts[1] : "", parts.length > 2 ? parts[2] : "");
            }
            case "admin_radar", "admin_radar_read" -> {
                if (!cn.yaoguang.csgoarena.ArenaPermissions.isAdmin(player)) {
                    client.sendSnapshot(player, "admin", "权限不足");
                    return;
                }
                if (!(client instanceof ArenaClientService own) || own.radar() == null) return;
                String[] parts = value.split("\\|", -1);
                int has = 0;
                try {
                    if (parts.length > 1) has = Integer.parseInt(parts[1]);
                } catch (NumberFormatException ignored) {
                }
                own.radar().tell(player, parts[0], has, action.equals("admin_radar_read"));
            }
            case "admin_map_rules" -> {
                if (!cn.yaoguang.csgoarena.ArenaPermissions.isAdmin(player)) {
                    client.sendSnapshot(player, "admin", "权限不足");
                    return;
                }
                var map = arena.publishedMap(value).orElse(null);
                if (map == null) client.sendSnapshot(player, "admin", "找不到已发布的地图: " + value);
                else player.getScheduler().run(plugin, task -> arena.getRoomRulesGui().openMap(player, map), null);
            }
            case "buy" -> {
                var session = arena.getRoomRegistry().findByPlayer(player.getUniqueId()).orElse(null);
                boolean inMatch = session != null && session.match().isPresent();
                if (!inMatch) {
                    client.sendSnapshot(player, "lobby", "不在比赛中");
                    return;
                }
                boolean freeze = session.match()
                        .flatMap(cn.yaoguang.csgoarena.domain.Match::currentRound)
                        .map(round -> round.phase() == cn.yaoguang.csgoarena.domain.RoundPhase.FREEZE)
                        .orElse(false);
                boolean canBrowse = arena.getArenaBuyService() != null
                        && arena.getArenaBuyService().canBrowse(player);
                if ((canBrowse || freeze) && "refresh".equals(value)) {
                    // The open menu asks for new prices; it can have been closed since.
                    client.sendSnapshot(player, "buy", "");
                } else if (canBrowse || freeze) {
                    client.openScreen(player, "buy", "");
                } else {
                    client.sendSnapshot(player, "buy", "不在购买区/购买时间已结束");
                }
            }
            case "join_room" -> {
                UUID roomId = resolveRoomId(arena, value);
                if (roomId == null) {
                    client.sendSnapshot(player, "lobby", "rgb:E56B6B:FB7299:找不到房间");
                    return;
                }
                var target = arena.getRoomRegistry().find(roomId).orElse(null);
                var playTeam = target == null
                        ? cn.yaoguang.csgoarena.domain.Team.CT
                        : cn.yaoguang.csgoarena.service.RoomJoinPolicy.autoPlayTeam(
                                target.teamCount(cn.yaoguang.csgoarena.domain.Team.T),
                                target.teamCount(cn.yaoguang.csgoarena.domain.Team.CT));
                boolean ok = arena.getArenaListener().joinRoom(player, roomId, playTeam);
                boolean live = target != null && target.match().isPresent();
                arena.getRoomRulesGui().membersChanged(player);
                client.sendSnapshot(player, "lobby", !ok
                        ? refused(arena, player)
                        : live
                        ? "rgb:FFC247:FFE08A:已中途加入，下一回合参赛。大厅可继续打开。"
                        : "rgb:FFC247:FFE08A:已进入房间大厅");
            }
            case "spectate" -> {
                UUID roomId = resolveRoomId(arena, value);
                if (roomId != null) arena.getArenaListener().joinRoom(player, roomId, cn.yaoguang.csgoarena.domain.Team.SPECTATOR);
                arena.getRoomRulesGui().membersChanged(player);
                client.sendSnapshot(player, "lobby", roomId == null ? "rgb:E56B6B:FB7299:找不到房间" : "rgb:8A97A5:C5D0DA:已加入观战，已进入观察者模式");
            }
            case "join_t", "join_ct" -> {
                UUID roomId = resolveRoomId(arena, value);
                boolean ok = roomId != null && arena.getArenaListener().joinRoom(player, roomId,
                        action.endsWith("_t") ? cn.yaoguang.csgoarena.domain.Team.T : cn.yaoguang.csgoarena.domain.Team.CT);
                arena.getRoomRulesGui().membersChanged(player);
                String joined = !ok ? refused(arena, player) : action.endsWith("_t")
                        ? "rgb:ECC86F:FF8A3A:已加入潜伏者"
                        : "rgb:71B7FF:4A8CFF:已加入保卫者";
                client.sendSnapshot(player, "lobby", roomId == null ? "rgb:E56B6B:FB7299:找不到房间" : joined);
            }
            case "team_t", "team_ct" -> {
                boolean ok = arena.getArenaListener().switchTeam(player,
                        action.endsWith("_t") ? cn.yaoguang.csgoarena.domain.Team.T : cn.yaoguang.csgoarena.domain.Team.CT);
                arena.getRoomRulesGui().membersChanged(player);
                client.sendSnapshot(player, "lobby", !ok ? refused(arena, player) : action.endsWith("_t")
                        ? "rgb:ECC86F:FF8A3A:已切换到潜伏者"
                        : "rgb:71B7FF:4A8CFF:已切换到保卫者");
            }
            case "watch" -> {
                if (arena.getSpectators() == null) return;
                if ("next".equals(value) || "prev".equals(value)) arena.getSpectators().cycle(player, "prev".equals(value) ? -1 : 1);
                else try {
                    arena.getSpectators().watch(player, java.util.UUID.fromString(value));
                } catch (IllegalArgumentException noPlayer) {
                    // Nobody to look at.
                }
            }
            case "warmup_end" -> arena.getMatchCalls().endWarmup(player);
            case "timeout" -> arena.getMatchCalls().timeout(player);
            case "surrender" -> arena.getMatchCalls().surrender(player);
            case "votekick" -> {
                try {
                    arena.getMatchCalls().kick(player, java.util.UUID.fromString(value));
                } catch (IllegalArgumentException noPlayer) {
                    client.sendSnapshot(player, "lobby", "找不到这个玩家");
                }
            }
            case "vote" -> arena.getMatchCalls().vote(player, "yes".equals(value));
            case "leave" -> {
                var left = arena.getRoomRegistry().findByPlayer(player.getUniqueId()).orElse(null);
                arena.getArenaListener().leaveRoom(player);
                arena.getRoomRulesGui().membersChanged(player);
                if (left != null) arena.getRoomRulesGui().membersChanged(left);
                client.sendSnapshot(player, "lobby", "rgb:8A97A5:C5D0DA:已离开房间");
            }
            case "ready", "unready" -> {
                boolean ready = action.equals("ready");
                var session = arena.getRoomRegistry().findByPlayer(player.getUniqueId()).orElse(null);
                if (session == null || session.state() != cn.yaoguang.csgoarena.domain.RoomState.LOBBY) {
                    client.sendSnapshot(player, "lobby", "当前状态无法更改准备");
                    return;
                }
                session.setReady(player.getUniqueId(), ready);
                arena.getRoomRulesGui().membersChanged(player);
                client.sendSnapshot(player, "lobby", ready
                        ? "rgb:38D9A9:86F06C:已准备"
                        : "rgb:8A97A5:C5D0DA:已取消准备");
            }
            case "stake_confirm" -> {
                var session = arena.getRoomRegistry().findByPlayer(player.getUniqueId()).orElse(null);
                var stakes = arena.getStakeEscrows();
                if (session == null || session.def().stakeAmount() <= 0 || stakes == null) {
                    client.sendSnapshot(player, "lobby", "你不在押注房间中");
                    return;
                }
                stakes.ensurePending(session, player.getUniqueId());
                boolean confirmed = stakes.confirm(session, player.getUniqueId());
                arena.getRoomRulesGui().membersChanged(player);
                client.sendSnapshot(player, "lobby", confirmed ? "已确认押注 " + session.def().stakeAmount() : "当前状态无法确认押注");
            }
            case "stake_cancel" -> {
                var session = arena.getRoomRegistry().findByPlayer(player.getUniqueId()).orElse(null);
                var stakes = arena.getStakeEscrows();
                if (session == null || stakes == null
                        || session.state() != cn.yaoguang.csgoarena.domain.RoomState.LOBBY) {
                    client.sendSnapshot(player, "lobby", "当前状态无法撤销押注");
                    return;
                }
                stakes.cancel(session, player.getUniqueId(), "player-cancel").whenComplete((done, error) ->
                        plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> arena.getRoomRulesGui().membersChanged(player)));
                client.sendSnapshot(player, "lobby", "押注撤销请求已提交");
            }
            case "start" -> {
                var session = arena.getRoomRegistry().findByPlayer(player.getUniqueId()).orElse(null);
                if (session == null) {
                    client.sendSnapshot(player, "lobby", "你不在房间中");
                    return;
                }
                if (!session.isOwner(player.getUniqueId()) && !cn.yaoguang.csgoarena.ArenaPermissions.isAdmin(player)) {
                    client.sendSnapshot(player, "lobby", "只有房主可以开赛");
                    return;
                }
                session.setReady(player.getUniqueId(), true);
                plugin.getLogger().info("[TaczBridge] CSGO start by " + player.getName()
                        + " room=" + session.def().id() + " state=" + session.state());
                String reason = arena.getCoordinator().startMatchReason(session.id());
                client.sendSnapshot(player, "lobby", reason == null ? "比赛开始中" : reason);
            }
            case "admin_start" -> {
                if (!cn.yaoguang.csgoarena.ArenaPermissions.isAdmin(player)) {
                    client.sendSnapshot(player, "admin", "权限不足");
                    return;
                }
                UUID roomId = resolveRoomId(arena, value);
                if (roomId == null) {
                    client.sendSnapshot(player, "admin", "找不到房间");
                    return;
                }
                arena.getRoomRegistry().find(roomId).ifPresent(session ->
                        session.setReady(player.getUniqueId(), true));
                String reason = arena.getCoordinator().startMatchReason(roomId);
                client.sendSnapshot(player, "admin", reason == null ? "比赛开始中" : reason);
            }
            case "admin_pause" -> {
                if (!cn.yaoguang.csgoarena.ArenaPermissions.isAdmin(player)) {
                    client.sendSnapshot(player, "admin", "权限不足");
                    return;
                }
                UUID roomId = resolveRoomId(arena, value);
                if (roomId != null) arena.getCoordinator().pauseRoom(roomId);
                client.sendSnapshot(player, "admin", roomId == null ? "找不到房间" : "已发送暂停请求");
            }
            case "admin_close" -> {
                if (!cn.yaoguang.csgoarena.ArenaPermissions.isAdmin(player)) {
                    client.sendSnapshot(player, "admin", "权限不足");
                    return;
                }
                UUID roomId = resolveRoomId(arena, value);
                if (roomId != null) arena.getCoordinator().closeRoom(roomId);
                client.sendSnapshot(player, "admin", roomId == null ? "找不到房间" : "已发送关闭请求");
            }
            case "create_room" -> {
                String[] parts = value.split("\\|", -1);
                if (parts.length < 6) {
                    client.sendSnapshot(player, "lobby", "房间参数不完整");
                    return;
                }
                try {
                    String roomId = parts[0];
                    String roomName = parts.length >= 2 && !parts[1].isBlank() ? parts[1] : roomId;
                    boolean tdm = "TEAM_DEATHMATCH".equalsIgnoreCase(parts[2]);
                    int min = Math.max(1, Integer.parseInt(parts[3]));
                    int max = Math.max(min, Integer.parseInt(parts[4]));
                    int parsedTarget = Integer.parseInt(parts[5]);
                    int target = tdm ? cn.yaoguang.csgoarena.domain.RoomRule.KILLS_TO_WIN.clamp(parsedTarget)
                            : cn.yaoguang.csgoarena.domain.RoomRule.ROUNDS_TO_WIN.clamp(parsedTarget);
                    long stake = parts.length >= 7 ? Math.max(0L, Long.parseLong(parts[6])) : 0L;
                    boolean allowMidJoin = parts.length < 9 || Boolean.parseBoolean(parts[8]);
                    boolean allowSpectate = parts.length < 10 || Boolean.parseBoolean(parts[9]);
                    String mapTemplateId = parts.length >= 11 && !parts[10].isBlank()
                            ? parts[10] : player.getWorld().getName();
                    var mode = tdm
                            ? cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.TEAM_DEATHMATCH
                            : cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.DEFUSAL;
                    String reason = arena.createRoomReason(roomId, roomName, mapTemplateId, min, max, target,
                            mode, allowMidJoin, allowSpectate, stake, player.getUniqueId());
                    if (reason == null) {
                        // An older form sends "off" for a box nobody touched: only a form that says "ff" is believed.
                        if (parts.length >= 12 && "ff".equals(parts[11])) {
                            arena.setFriendlyFire(player.getUniqueId(), Boolean.parseBoolean(parts[7]));
                        }
                        var ownedSession = arena.getRoomRegistry().findByPlayer(player.getUniqueId()).orElse(null);
                        if (ownedSession == null) {
                            UUID roomUid = resolveRoomId(arena, roomId);
                            if (roomUid != null) arena.getArenaListener().joinRoom(player, roomUid,
                                    cn.yaoguang.csgoarena.domain.Team.CT);
                        }
                    }
                    client.sendSnapshot(player, "lobby", reason == null ? "房间已创建" : reason);
                } catch (NumberFormatException ex) {
                    client.sendSnapshot(player, "lobby", "人数或目标格式错误");
                }
            }
            case "update_room" -> {
                String[] parts = value.split("\\|", -1);
                if (parts.length < 6) {
                    client.sendSnapshot(player, "lobby", "房间参数不完整");
                    return;
                }
                try {
                    String roomName = parts.length >= 2 && !parts[1].isBlank() ? parts[1] : parts[0];
                    boolean tdm = "TEAM_DEATHMATCH".equalsIgnoreCase(parts[2]);
                    int min = Math.max(1, Integer.parseInt(parts[3]));
                    int max = Math.max(min, Integer.parseInt(parts[4]));
                    int parsedTarget = Integer.parseInt(parts[5]);
                    int target = tdm ? cn.yaoguang.csgoarena.domain.RoomRule.KILLS_TO_WIN.clamp(parsedTarget)
                            : cn.yaoguang.csgoarena.domain.RoomRule.ROUNDS_TO_WIN.clamp(parsedTarget);
                    long stake = parts.length >= 7 ? Math.max(0L, Long.parseLong(parts[6])) : 0L;
                    boolean friendlyFire = parts.length >= 8 && Boolean.parseBoolean(parts[7]);
                    boolean allowMidJoin = parts.length < 9 || Boolean.parseBoolean(parts[8]);
                    boolean allowSpectate = parts.length < 10 || Boolean.parseBoolean(parts[9]);
                    String mapTemplateId = parts.length >= 11 && !parts[10].isBlank()
                            ? parts[10] : player.getWorld().getName();
                    var mode = tdm
                            ? cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.TEAM_DEATHMATCH
                            : cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.DEFUSAL;
                    String reason = arena.updateOwnedRoom(player.getUniqueId(), roomName, mapTemplateId,
                            min, max, target, mode, allowMidJoin, allowSpectate, stake, friendlyFire);
                    client.sendSnapshot(player, "lobby", reason == null ? "规则已更新" : reason);
                } catch (NumberFormatException ex) {
                    client.sendSnapshot(player, "lobby", "人数或目标格式错误");
                }
            }
            case "admin_begin_draft" -> {
                if (!cn.yaoguang.csgoarena.ArenaPermissions.isAdmin(player)) {
                    client.sendSnapshot(player, "admin", "权限不足");
                    return;
                }
                String rawId = value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT);
                if (!rawId.matches("[a-z0-9][a-z0-9_-]{1,63}")) {
                    client.sendSnapshot(player, "admin", "地图ID必须是小写字母、数字、下划线或短横线");
                    return;
                }
                var draft = arena.getDraftService().begin(player, rawId, player.getWorld().getName());
                client.sendSnapshot(player, "admin", draft == null
                        ? "该草稿正被其他人编辑"
                        : "草稿已创建: " + draft.id() + " | " + draft.checklist());
            }
            case "admin_capture" -> {
                if (!cn.yaoguang.csgoarena.ArenaPermissions.isAdmin(player)) {
                    client.sendSnapshot(player, "admin", "权限不足");
                    return;
                }
                String[] parts = value.split("\\|", -1);
                if (parts.length < 2) {
                    client.sendSnapshot(player, "admin", "点位参数不完整");
                    return;
                }
                String arenaId = parts[0].trim().toLowerCase(java.util.Locale.ROOT);
                if (arena.getDraftService().draft(arenaId, player.getUniqueId()) == null
                        && arena.getDraftService().draftOf(player.getUniqueId()) == null) {
                    arena.getDraftService().begin(player, arenaId, player.getWorld().getName());
                }
                player.getScheduler().run(plugin, task -> {
                    player.closeInventory();
                    arena.getCaptureListener().begin(player, arenaId, parts[1]);
                }, null);
                client.sendSnapshot(player, "admin", "请点击方块并在聊天栏输入确认");
            }
            case "admin_discard_draft" -> {
                if (!cn.yaoguang.csgoarena.ArenaPermissions.isAdmin(player)) {
                    client.sendSnapshot(player, "admin", "权限不足");
                    return;
                }
                arena.getDraftService().discard(player.getUniqueId());
                client.sendSnapshot(player, "admin", "草稿已丢弃");
            }
            case "admin_publish_map" -> {
                if (!cn.yaoguang.csgoarena.ArenaPermissions.isAdmin(player)) {
                    client.sendSnapshot(player, "admin", "权限不足");
                    return;
                }
                String rawId = value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT);
                var drafts = arena.getDraftService();
                var draft = drafts.draft(rawId, player.getUniqueId());
                if (draft == null) draft = drafts.draftOf(player.getUniqueId());
                if (draft == null) {
                    client.sendSnapshot(player, "admin", "没有进行中的草稿，请先点创建地图并保存点位");
                    return;
                }
                var errors = drafts.commit(player, draft);
                if (errors.isEmpty()) {
                    client.sendSnapshot(player, "admin", "地图已发布: " + draft.id());
                } else {
                    client.sendSnapshot(player, "admin", "发布失败: " + String.join("；", errors));
                }
            }
            case "admin_delete_map" -> {
                if (!cn.yaoguang.csgoarena.ArenaPermissions.isAdmin(player)) {
                    client.sendSnapshot(player, "admin", "权限不足");
                    return;
                }
                String rawId = value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT);
                String reason = arena.deleteMap(rawId);
                client.sendSnapshot(player, "admin", reason == null ? "地图已删除: " + rawId : reason);
            }
            case "buy_item" -> {
                var buy = arena.getArenaBuyService();
                var session = arena.getRoomRegistry().findByPlayer(player.getUniqueId()).orElse(null);
                var round = cn.yaoguang.csgoarena.shop.ArenaBuyService.buyRound(session).orElse(null);
                if (buy == null || round == null) {
                    client.sendSnapshot(player, "buy", "当前不能购买");
                    return;
                }
                buy.whenEquipped(player, () -> {
                    var result = buy.buy(player, round.id(), value, 1, requestId);
                    client.sendSnapshot(player, "buy", result.success() ? "购买成功" : "购买失败: " + result.failure());
                });
            }
            case "sell_item" -> {
                var buy = arena.getArenaBuyService();
                var result = buy == null ? null : buy.sell(player, value);
                client.sendSnapshot(player, "buy", result != null && result.success()
                        ? "已退货 +$" + result.refunded() : "只能退本回合买的、没用过的装备");
            }
            case "ask_item" -> {
                if (plugin.getMates() != null) plugin.getMates().ask(player, value);
            }
            case "buy_for" -> {
                String refused = plugin.getMates() == null ? "当前不能购买" : plugin.getMates().buyFor(player, value, requestId);
                if (refused != null) client.sendSnapshot(player, "buy", refused);
            }
            default -> client.sendSnapshot(player, action, "未知操作: " + rawAction);
        }
    }

    /** The room screen covers the chat, so it has to say what is wrong itself. */
    private static String refused(cn.yaoguang.csgoarena.CsgoArenaPlugin arena, Player player) {
        return "rgb:E56B6B:FB7299:" + (arena.playStatus(player) == cn.yaoguang.csgoarena.service.TaczClientPresence.Status.OUTDATED
                ? "TACZ 版本太旧，请更新后再参加比赛" : "无法加入房间");
    }

    private static UUID resolveRoomId(cn.yaoguang.csgoarena.CsgoArenaPlugin arena, String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
        }
        return arena.getRoomRegistry().allRooms().stream()
                .filter(room -> room.def().id().equalsIgnoreCase(value))
                .map(cn.yaoguang.csgoarena.service.RoomSession::id)
                .findFirst().orElse(null);
    }

    static cn.yaoguang.taczbridge.throwables.MatchLosPort matchLos() {
        return new cn.yaoguang.taczbridge.throwables.MatchLosPort() {
            @Override
            public boolean combatantInLiveMatch(Player player) {
                return combatantTeam(player) != null;
            }

            @Override
            public boolean applyEnemyLos(Player viewer, Player target) {
                var viewerTeam = combatantTeam(viewer);
                var targetTeam = combatantTeam(target);
                return cn.yaoguang.taczbridge.throwables.MatchLosPolicy.applyMatchLos(
                        viewerTeam != null, targetTeam != null, viewerTeam == targetTeam);
            }

            @Override
            public void onTargetRevealed(Player target) {
                var team = combatantTeam(target);
                if (team == null || target == null || !target.isOnline()) return;
                var plugin = target.getServer().getPluginManager().getPlugin("YG-CSGOArena");
                if (!(plugin instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena)) return;
                var ysm = arena.getYsmTeamModels();
                if (ysm != null) arena.getRoomRegistry().findByPlayer(target.getUniqueId()).ifPresent(session -> ysm.apply(session, target, team));
            }
        };
    }

    private static cn.yaoguang.csgoarena.domain.Team combatantTeam(Player player) {
        if (player == null || !player.isOnline()) return null;
        var plugin = player.getServer().getPluginManager().getPlugin("YG-CSGOArena");
        if (!(plugin instanceof cn.yaoguang.csgoarena.CsgoArenaPlugin arena)) return null;
        var session = arena.getRoomRegistry().findByPlayer(player.getUniqueId()).orElse(null);
        if (session == null || session.match().isEmpty()) return null;
        var state = session.state();
        if (state != cn.yaoguang.csgoarena.domain.RoomState.STARTING
                && state != cn.yaoguang.csgoarena.domain.RoomState.LIVE
                && state != cn.yaoguang.csgoarena.domain.RoomState.ROUND_END) {
            return null;
        }
        return session.participant(player.getUniqueId())
                .map(cn.yaoguang.csgoarena.service.RoomSession.Participant::team)
                .filter(team -> team == cn.yaoguang.csgoarena.domain.Team.T
                        || team == cn.yaoguang.csgoarena.domain.Team.CT)
                .orElse(null);
    }
}
