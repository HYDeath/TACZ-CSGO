package cn.yaoguang.csgoarena.command;

import cn.yaoguang.csgoarena.ArenaPermissions;
import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.ArenaBoundary;
import cn.yaoguang.csgoarena.domain.BombSite;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.port.InventoryLeasePort;
import cn.yaoguang.csgoarena.service.AdminInventoryBackupPolicy;
import cn.yaoguang.csgoarena.service.RoomRegistry;
import cn.yaoguang.csgoarena.service.RoomSession;
import cn.yaoguang.csgoarena.service.TaczClientPresence;
import cn.yaoguang.csgoarena.storage.InventorySnapshotStore;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.*;

/**
 * Root command handler for {@code /csgo}.
 *
 * <pre>
 *  /csgo                     — 状态 / 帮助提示
 *  /csgo join <roomId> [T|CT]— 加入房间
 *  /csgo leave               — 离开当前房间
 *  /csgo gui                 — 打开玩家图形界面
 *  /csgo buy                 — 冻结阶段打开购买菜单（仅战局内）
 *  /csgo warmup              — 房主提前结束热身
 *  /csgo timeout             — 让本队投票请求暂停
 *  /csgo surrender           — 有队友离开后，让本队投票认输
 *  /csgo votekick <玩家>     — 让本队投票把一个队友请出比赛
 *  /csgo vote <yes|no>       — 给本队的投票投票
 *  /csgo help [page]         — 查看玩家教程
 *  /csgo help reload         — 热重载教程 (csgo.admin)
 *  /csgo admin gui           — 管理图形界面 (csgo.admin)
 *  /csgo admin help [page]   — 管理教程 (csgo.admin)
 *  /csgo admin start <id>    — 开始比赛 (csgo.admin)
 *  /csgo admin pause <id>    — 暂停比赛 (csgo.admin)
 *  /csgo admin resume <id>   — 恢复比赛 (csgo.admin)
 *  /csgo admin close <id>    — 关闭房间 (csgo.admin)
 *  /csgo admin create <id> <world> <min> <max> [targetWins] — 创建房间
 *  /csgo admin delete <id> — 删除已发布地图或草稿
 *  /csgo admin reload — 重载 arenas.yml
 *  /csgo admin point <房间ID> <LOBBY|T_SPAWN|CT_SPAWN|SPECTATOR> — 保存当前位置
 *  /csgo admin setsite <房间ID> <A|B> — 在当前位置设置炸弹点
 *  /csgo admin restore <玩家> [1-10] — 待恢复日记或历史备份（仅管理员）
 *  /csgo admin restores — 列出全部待恢复日记（仅管理员）
 *  /csgo admin backup list|restore <玩家> [1-10] — 历史备份（仅管理员）
 * </pre>
 */
public final class CsgoCommand implements CommandExecutor, TabCompleter {

    private final CsgoArenaPlugin plugin;
    private final RoomRegistry rooms;

    public CsgoCommand(CsgoArenaPlugin plugin, RoomRegistry rooms) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.rooms  = Objects.requireNonNull(rooms,  "rooms");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§c[Arena] 只有玩家可以执行此命令。");
            return true;
        }
        if (args.length == 0) { sendStatus(player); return true; }

        return switch (args[0].toLowerCase()) {
            case "join"   -> handleJoin(player, args);
            case "leave"  -> { plugin.getArenaListener().leaveRoom(player); yield true; }
            case "gui"    -> {
                if (!TaczClientPresence.require(player)) yield true;
                var client = plugin.getArenaClientPort();
                if (client != null) client.openScreen(player, "lobby", "");
                else player.sendMessage("§c[Arena] TACZ 图形界面尚未就绪（Bridge 未加载）。");
                yield true;
            }
            case "rules"  -> {
                player.getScheduler().run(plugin, t -> plugin.getRoomRulesGui().open(player), null);
                yield true;
            }
            case "buy"    -> {
                var buy = plugin.getBuyMenuGui();
                if (buy == null) player.sendMessage("§c[Arena] 购买菜单尚未就绪（TACZ Bridge 未加载）。");
                else buy.open(player);
                yield true;
            }
            case "warmup" -> { plugin.getMatchCalls().endWarmup(player); yield true; }
            case "timeout" -> { plugin.getMatchCalls().timeout(player); yield true; }
            case "surrender" -> { plugin.getMatchCalls().surrender(player); yield true; }
            case "votekick" -> {
                Player target = args.length < 2 ? null : plugin.getServer().getPlayerExact(args[1]);
                if (args.length < 2) player.sendMessage("§c用法: /csgo votekick <玩家>");
                else if (target == null) player.sendMessage("§c[Arena] 找不到这个玩家。");
                else plugin.getMatchCalls().kick(player, target.getUniqueId());
                yield true;
            }
            case "vote"   -> {
                String answer = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
                if (answer.equals("yes") || answer.equals("no")) plugin.getMatchCalls().vote(player, answer.equals("yes"));
                else player.sendMessage("§c用法: /csgo vote <yes|no>");
                yield true;
            }
            case "help"   -> handleHelp(player, args);
            case "stake"  -> handleStake(player, args);
            case "admin"  -> handleAdmin(player, args);
            default       -> { sendUsage(player); yield true; }
        };
    }

    // ── Player sub-commands ───────────────────────────────────────────────────

    private boolean handleJoin(Player player, String[] args) {
        if (args.length < 2) { player.sendMessage("§c用法: /csgo join <房间ID> [T|CT]"); return true; }
        UUID roomId = resolveRoomId(player, args[1]);
        if (roomId == null) return true;
        Team team = args.length >= 3 && args[2].equalsIgnoreCase("T") ? Team.T : Team.CT;
        plugin.getArenaListener().joinRoom(player, roomId, team);
        return true;
    }

    private boolean handleHelp(Player player, String[] args) {
        String sub = args.length >= 2 ? args[1].toLowerCase() : "1";
        if (sub.equals("reload")) {
            if (!ArenaPermissions.isAdmin(player)) { noPermission(player); return true; }
            int n = plugin.getTutorial().reload();
            player.sendMessage("§a[Arena] 教程已热重载，共 " + n + " 页。");
            return true;
        }
        player.sendMessage("§e[Arena] 玩法、房间、队伍、购买和管理员操作已迁移到 TACZ 图形界面。");
        player.sendMessage("§7玩家：按 §fM §7打开竞技大厅；比赛冻结阶段按 §fB §7打开购买界面。");
        player.sendMessage("§7M 键被别的模组占用时，大厅用 §f/csgo gui §7打开，或在按键设置里换一个键；进了房间以后 M 键就是大厅。");
        if (ArenaPermissions.isAdmin(player)) {
            player.sendMessage("§7管理员：按 TACZ 管理员快捷键打开 Dashboard；命令入口仍可用 §f/csgo admin§7。");
        }
        return true;
    }

    // ── Stake sub-commands ────────────────────────────────────────────────────

    /** {@code /csgo stake [status|confirm|cancel]} — player stake confirmation flow. */
    private boolean handleStake(Player player, String[] args) {
        var stakes = plugin.getStakeEscrows();
        if (stakes == null) { player.sendMessage("§c[Arena] 押注服务不可用。"); return true; }
        var session = rooms.findByPlayer(player.getUniqueId()).orElse(null);
        if (session == null || session.def().stakeAmount() <= 0) {
            player.sendMessage("§7[Arena] 你不在押注房间中。");
            return true;
        }
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "status";
        switch (action) {
            case "confirm" -> plugin.getServer().getGlobalRegionScheduler().run(plugin, t -> {
                if (session.rulesUnread()) {
                    player.sendMessage("§e[Arena] 房间规则" + (session.rulesChanging() ? "正在修改" : "刚改过") + "，请看过 §f/csgo rules §e再确认押注。");
                    return;
                }
                stakes.ensurePending(session, player.getUniqueId());
                player.sendMessage(stakes.confirm(session, player.getUniqueId())
                        ? "§a[Arena] 已确认押注 §6" + session.def().stakeAmount() + "§a，开赛时冻结。"
                        : stakes.find(session, player.getUniqueId()).filter(cn.yaoguang.csgoarena.domain.StakeEscrow::mayBeHeld).isPresent()
                        ? "§c[Arena] 你在这个房间的上一笔押注还没结清，要等管理员核对。" : "§c[Arena] 当前状态无法确认押注。");
            });
            case "cancel" -> plugin.getServer().getGlobalRegionScheduler().run(plugin, t -> {
                if (session.state() != cn.yaoguang.csgoarena.domain.RoomState.LOBBY) {
                    player.sendMessage("§c[Arena] 比赛已开始，押注无法撤销。");
                    return;
                }
                stakes.cancel(session, player.getUniqueId(), "player-cancel").toCompletableFuture()
                        .thenAccept(done -> player.sendMessage(Boolean.TRUE.equals(done)
                                ? "§e[Arena] 押注已撤销。" : stakes.find(session, player.getUniqueId()).filter(cn.yaoguang.csgoarena.domain.StakeEscrow::mayBeHeld).isPresent()
                                ? "§c[Arena] 你的押注还没退成，已记下，请联系管理员。" : "§c[Arena] 没有可撤销的押注。"));
            });
            default -> {
                var escrow = stakes.find(session, player.getUniqueId()).orElse(null);
                player.sendMessage("§e[Arena] 房间押注 §6" + session.def().stakeAmount()
                        + " §e你的状态: §f" + (escrow == null ? "未发起" : stakeState(escrow.state())));
            }
        }
        return true;
    }

    /** {@code /csgo admin stake [<房间ID> list|approve|close]} — stakes that wait for an admin; without a room all of them. */
    private boolean handleAdminStake(Player player, String[] args) {
        var stakes = plugin.getStakeEscrows();
        if (stakes == null) { player.sendMessage("§c[Arena] 押注服务不可用。"); return true; }
        if (args.length < 4) {
            var waiting = stakes.waiting(this::playing);
            player.sendMessage(waiting.isEmpty() ? "§7[Arena] 没有等待审核的押注。" : "§e[Arena] 等待审核的押注（点一下填好指令，approve 补发，close 只关闭不付钱）：");
            waiting.forEach(e -> player.sendMessage(net.kyori.adventure.text.Component.text("- 房间 " + e.roomId().toString().substring(0, 8) + "：" + stakeLine(e), net.kyori.adventure.text.format.NamedTextColor.GRAY)
                    .clickEvent(net.kyori.adventure.text.event.ClickEvent.suggestCommand("/csgo admin stake " + e.roomId().toString().substring(0, 8) + " approve"))));
            player.sendMessage("§7用法: /csgo admin stake <房间ID> <list|approve|close>");
            return true;
        }
        // The rooms of earlier starts are gone, only their stakes know them; the list shows the first signs of the id.
        String start = args[2].toLowerCase(java.util.Locale.ROOT);
        UUID roomId = stakes.waiting(this::playing).stream().map(cn.yaoguang.csgoarena.domain.StakeEscrow::roomId)
                .filter(id -> start.length() >= 4 && id.toString().startsWith(start)).findFirst().orElseGet(() -> resolveRoomId(player, args[2]));
        if (roomId == null) return true;
        if (args[3].equalsIgnoreCase("approve")) {
            plugin.getServer().getGlobalRegionScheduler().run(plugin, t ->
                    stakes.adminApprove(roomId, player.getName(), playing(roomId)).thenAccept(done -> {
                        if (done.paid() > 0) player.sendMessage("§a[Arena] 已补发 " + done.paid() + " 笔押注。");
                        if (done.waiting() > 0) player.sendMessage("§c[Arena] 还有 " + done.waiting() + " 笔付不出去，请先检查经济插件。手动补过的，用 /csgo admin stake "
                                + args[2] + " close 关闭。");
                        done.byHand().forEach(e -> player.sendMessage("§e[Arena] 没有自动付，这笔已经关闭：§f" + stakeLine(e)));
                        if (done.paid() + done.waiting() + done.byHand().size() == 0) player.sendMessage("§7[Arena] 没有等待审核的押注。");
                    }));
        } else if (args[3].equalsIgnoreCase("close")) {
            plugin.getServer().getGlobalRegionScheduler().run(plugin, t -> {
                var closed = stakes.adminClose(roomId, player.getName(), playing(roomId));
                closed.forEach(e -> player.sendMessage("§e[Arena] 已关闭，没有付钱：§f" + stakeLine(e)));
                if (closed.isEmpty()) player.sendMessage(stakes.held(roomId) && !playing(roomId) ? "§c[Arena] 关不掉：写不进硬盘，请看服务器后台。" : "§7[Arena] 没有等待审核的押注。");
            });
        } else {
            var escrows = stakes.escrowsOf(roomId);
            if (escrows.isEmpty()) { player.sendMessage("§7[Arena] 该房间没有进行中的押注。"); return true; }
            player.sendMessage("§e[Arena] 押注状态：");
            escrows.forEach(e -> player.sendMessage("§7- §f" + stakeLine(e)));
        }
        return true;
    }

    /** A match is on in this room, or is about to begin: what is held belongs to it. */
    private boolean playing(UUID roomId) {
        return rooms.find(roomId).filter(s -> s.state() != cn.yaoguang.csgoarena.domain.RoomState.LOBBY).isPresent();
    }

    /** Who, how much, and what the admin has to do when nobody knows where the money is. */
    private String stakeLine(cn.yaoguang.csgoarena.domain.StakeEscrow e) {
        String who = displayName(e.playerId(), e.playerId().toString()) + " 押 " + e.amount();
        if (e.payout() > 0) return who + "，应得 " + e.payout() + "。没到账就手动补";
        if (e.state() != cn.yaoguang.csgoarena.domain.StakeEscrow.State.PENDING_ADMIN_REVIEW
                && e.state() != cn.yaoguang.csgoarena.domain.StakeEscrow.State.SETTLED) return who + "，" + stakeState(e.state());
        return who + switch (e.doubt()) {
            case "freeze" -> "：开赛时不知道扣了没有，扣了才补 " + e.amount();
            case "refund" -> "：应退 " + e.amount() + "，没退到就手动补";
            case "closed" -> "：还没退 " + e.amount();
            default -> "：旧版本留下的，没记该得多少。赢了才补，输了不用补";
        };
    }

    private static String stakeState(cn.yaoguang.csgoarena.domain.StakeEscrow.State state) {
        return switch (state) {
            case NONE, OFFERING, PENDING_CONFIRMATION -> "还没确认";
            case CONFIRMED -> "已确认，开赛时冻结";
            case LOCKED -> "已冻结";
            case SETTLING -> "正在结算";
            case PENDING_ADMIN_REVIEW -> "等管理员核对";
            case SETTLED -> "已结算";
            case REFUNDED -> "已退还";
        };
    }

    // ── Admin recovery tools ──────────────────────────────────────────────────

    /**
     * {@code /csgo admin restore <玩家名|UUID> [1-10]} — pending journal first;
     * with a slot (or no pending journal) applies archived history. Admin only.
     */
    private boolean handleAdminRestore(Player player, String[] args) {
        if (args.length < 3) {
            player.sendMessage("§c用法: /csgo admin restore <玩家名|UUID> [1-10]");
            return true;
        }
        UUID targetId = resolveTargetId(args[2]);
        String name = displayName(targetId, args[2]);
        Integer slot = null;
        if (args.length >= 4) {
            var parsed = AdminInventoryBackupPolicy.parseSlot(args[3]);
            if (parsed.isEmpty()) {
                player.sendMessage("§c[Arena] 备份编号必须是 1–" + AdminInventoryBackupPolicy.MAX_SLOTS + "。");
                return true;
            }
            slot = parsed.getAsInt();
        }
        if (refuseAdminApply(player, targetId)) return true;
        var lifecycle = plugin.getPlayerLifecycle();
        if (slot == null && lifecycle.hasPending(targetId)) {
            UUID finalId = targetId;
            plugin.getServer().getGlobalRegionScheduler().run(plugin, t -> {
                lifecycle.markOfflineRecovery(finalId);
                Player online = plugin.getServer().getPlayer(finalId);
                if (online != null && online.isOnline()) {
                    lifecycle.reconcileJoin(online).whenComplete((restored, error) ->
                            player.sendMessage(error == null && Boolean.TRUE.equals(restored)
                                    ? "§a[Arena] 已强制恢复 " + online.getName() + " 的背包。"
                                    : "§c[Arena] 恢复失败，记录已保留（详见 /csgo admin restores）。"));
                } else {
                    player.sendMessage("§e[Arena] 玩家离线；已标记为下次登录时恢复。");
                }
            });
            return true;
        }
        return applyHistoryBackup(player, targetId, name, slot == null ? 1 : slot);
    }

    /**
     * {@code /csgo admin backup list|restore <玩家> [1-10]} — archived history,
     * same permission gate as {@code restore}.
     */
    private boolean handleAdminBackup(Player player, String[] args) {
        if (args.length < 4) {
            sendBackupUsage(player);
            return true;
        }
        String action = args[2].toLowerCase(Locale.ROOT);
        UUID targetId = resolveTargetId(args[3]);
        String name = displayName(targetId, args[3]);
        if (action.equals("list")) {
            listBackups(player, targetId, name);
            return true;
        }
        if (action.equals("scan")) {
            scanBackups(player, targetId, name);
            return true;
        }
        if (action.equals("restore")) {
            var parsed = AdminInventoryBackupPolicy.parseSlot(args.length >= 5 ? args[4] : "");
            if (parsed.isEmpty()) {
                player.sendMessage("§c[Arena] 备份编号必须是 1–" + AdminInventoryBackupPolicy.MAX_SLOTS + "。");
                return true;
            }
            if (refuseAdminApply(player, targetId)) return true;
            return applyHistoryBackup(player, targetId, name, parsed.getAsInt());
        }
        sendBackupUsage(player);
        return true;
    }

    private boolean applyHistoryBackup(Player admin, UUID targetId, String name, int slot) {
        var history = plugin.getInventorySnapshots().listHistory(targetId);
        if (!AdminInventoryBackupPolicy.slotAvailable(slot, history.size())) {
            admin.sendMessage(history.isEmpty()
                    ? "§7[Arena] " + name + " 没有历史备份。待恢复见 /csgo admin restores。"
                    : "§7[Arena] " + name + " 没有第 " + slot + " 份历史备份。用 /csgo admin backup list 查看。");
            return true;
        }
        Player online = plugin.getServer().getPlayer(targetId);
        if (online == null || !online.isOnline()) {
            admin.sendMessage("§e[Arena] 历史备份只能恢复给在线玩家。离线待恢复请用 /csgo admin restore <玩家>。");
            return true;
        }
        plugin.getServer().getGlobalRegionScheduler().run(plugin, t ->
                plugin.getPlayerLifecycle().adminApplyHistory(online, slot).whenComplete((ok, error) ->
                        admin.sendMessage(error == null && Boolean.TRUE.equals(ok)
                                ? "§a[Arena] 已将 " + name + " 的历史备份 #" + slot + " 覆盖到当前背包。"
                                : "§c[Arena] 历史备份恢复失败。")));
        return true;
    }

    private boolean refuseAdminApply(Player admin, UUID targetId) {
        var lease = plugin.getInventoryLease();
        var refuse = AdminInventoryBackupPolicy.refuseRestore(
                rooms.findByPlayer(targetId).isPresent(),
                lease != null && lease.hasOtherZone(targetId, InventoryLeasePort.CSGO_OWNER));
        return switch (refuse) {
            case IN_CSGO -> {
                admin.sendMessage("§c[Arena] 玩家仍在 CSGO 房间中，拒绝覆盖背包。先让其离开或关闭房间。");
                yield true;
            }
            case OTHER_ZONE -> {
                admin.sendMessage("§c[Arena] 玩家仍在决斗或练习区，拒绝覆盖背包。");
                yield true;
            }
            case NONE -> false;
        };
    }

    /** {@code /csgo admin restores} — lists every pending recovery journal with age and state. */
    private void listPendingRestores(Player player) {
        var records = plugin.getInventorySnapshots().pendingRecords();
        if (records.isEmpty()) { player.sendMessage("§7[Arena] 没有待恢复的背包记录。"); return; }
        player.sendMessage("§e[Arena] 待恢复记录（" + records.size() + "）：");
        long now = System.currentTimeMillis();
        records.forEach(r -> {
            long ageMinutes = Math.max(0, (now - r.updatedAt()) / 60000L);
            var offline = plugin.getServer().getOfflinePlayer(r.snapshot().playerId());
            String name = offline.getName() == null ? r.snapshot().playerId().toString() : offline.getName();
            player.sendMessage("§7- §f" + name + " §e" + r.state() + " §7match=" + r.matchId()
                    + " §7更新于 " + ageMinutes + " 分钟前");
        });
        player.sendMessage("§7历史备份: §f/csgo admin backup list <玩家>");
    }

    private void listBackups(Player admin, UUID targetId, String name) {
        var pending = plugin.getInventorySnapshots().record(targetId);
        var history = plugin.getInventorySnapshots().listHistory(targetId);
        if (pending.isEmpty() && history.isEmpty()) {
            admin.sendMessage("§7[Arena] " + name + " 没有背包备份。");
            return;
        }
        admin.sendMessage("§e[Arena] " + name + " 的背包备份：");
        pending.ifPresent(r -> {
            long ageMinutes = Math.max(0, (System.currentTimeMillis() - r.updatedAt()) / 60000L);
            admin.sendMessage("§7- §f待恢复 §e" + r.state() + " §7match=" + r.matchId()
                    + (r.foreignOwned() ? " §cforeign=" + r.foreignOwner() : "")
                    + " §7更新于 " + ageMinutes + " 分钟前");
            admin.sendMessage("§7  /csgo admin restore " + name);
        });
        if (!history.isEmpty()) {
            admin.sendMessage("§7历史（最多 " + InventorySnapshotStore.MAX_HISTORY + " 份 / 30 天）：");
            history.forEach(h -> admin.sendMessage("§7- §e#" + h.index() + " §7" + ageLabel(h.completedAt())
                    + " §8· §f" + h.matchId() + " §8· §7" + h.operationId()));
            admin.sendMessage("§7  /csgo admin backup restore " + name + " [1-" + history.size() + "]");
        }
    }

    private UUID resolveTargetId(String input) {
        Player online = plugin.getServer().getPlayerExact(input);
        if (online != null) return online.getUniqueId();
        UUID parsed = parseUuid(input);
        if (parsed != null) return parsed;
        return plugin.getServer().getOfflinePlayer(input).getUniqueId();
    }

    private String displayName(UUID targetId, String fallback) {
        var offline = plugin.getServer().getOfflinePlayer(targetId);
        return offline.getName() == null ? fallback : offline.getName();
    }

    private static String ageLabel(long completedAt) {
        long minutes = Math.max(0, (System.currentTimeMillis() - completedAt) / 60000L);
        if (minutes < 60) return minutes + " 分钟前";
        long hours = minutes / 60;
        if (hours < 48) return hours + " 小时前";
        return (hours / 24) + " 天前";
    }

    private void scanBackups(Player admin, UUID targetId, String name) {
        var snapshots = plugin.getInventorySnapshots();
        var pending = snapshots.record(targetId);
        var history = snapshots.listHistory(targetId);
        var lease = plugin.getInventoryLease();
        Player online = plugin.getServer().getPlayer(targetId);
        admin.sendMessage("§e[Arena] " + name + " 备份扫描：");
        admin.sendMessage("§7- 待恢复: " + pending.map(r -> r.state() + (r.foreignOwned()
                ? " foreign=" + r.foreignOwner() : "")).orElse("无"));
        admin.sendMessage("§7- 历史份数: " + history.size());
        String pdc = online == null || lease == null ? "离线/未知" : String.valueOf(lease.readOwnerPdc(online));
        admin.sendMessage("§7- PDC owner: " + pdc);
        admin.sendMessage("§7- 内存 owner: " + (lease == null ? "无" : String.valueOf(lease.ownerPlugin(targetId))));
        var probe = plugin.getForeignProbe();
        if (probe != null && online != null) {
            admin.sendMessage("§7- 寄存: " + probe.describeParked(online));
        } else {
            admin.sendMessage("§7- 寄存: " + (online == null ? "玩家离线" : "探测未就绪"));
        }
    }

    private static void sendBackupUsage(Player player) {
        player.sendMessage("§c用法: /csgo admin backup list|scan <玩家>  或  /csgo admin backup restore <玩家> [1-10]");
    }

    private static UUID parseUuid(String value) {
        try { return UUID.fromString(value); } catch (IllegalArgumentException e) { return null; }
    }

    // ── Admin sub-commands ────────────────────────────────────────────────────

    private boolean handleAdmin(Player player, String[] args) {
        if (!ArenaPermissions.isAdmin(player)) { noPermission(player); return true; }
        if (args.length < 2) { sendAdminUsage(player); return true; }
        return switch (args[1].toLowerCase()) {
            case "gui"    -> {
                var client = plugin.getArenaClientPort();
                if (client != null) client.openScreen(player, "admin", "");
                else player.sendMessage("§c[Arena] TACZ 管理界面尚未就绪（Bridge 未加载）。");
                yield true;
            }
            case "help"   -> {
                int pg = args.length >= 3 ? parsePage(args[2], 1) : 1;
                plugin.getServer().getGlobalRegionScheduler().run(plugin, t ->
                        plugin.getAdminGui().sendTutorialPage(player, pg));
                yield true;
            }
            case "rules"  -> {
                var map = args.length < 3 ? null : plugin.publishedMap(args[2]).orElse(null);
                if (map == null) player.sendMessage("§c[Arena] 用法: /csgo admin rules <已发布的地图ID>");
                else player.getScheduler().run(plugin, t -> plugin.getRoomRulesGui().openMap(player, map), null);
                yield true;
            }
            case "start"  -> adminRoomAction(player, args, 2, id -> {
                    String reason = plugin.getCoordinator().startMatchReason(id);
                    return reason == null ? "§a[Arena] 比赛已开始。" : "§c[Arena] " + reason;
                });
            case "pause"  -> adminRoomAction(player, args, 2,
                    id -> plugin.getCoordinator().pauseRoom(id)
                            ? "§e[Arena] 已暂停。" : "§c[Arena] 无法暂停。");
            case "resume" -> adminRoomAction(player, args, 2,
                    id -> plugin.getCoordinator().resumeRoom(id)
                            ? "§a[Arena] 已恢复。" : "§c[Arena] 当前未暂停。");
            case "close"  -> adminRoomAction(player, args, 2, id -> {
                    plugin.getCoordinator().closeRoom(id);
                    return "§c[Arena] 房间已强制关闭。";
                });
            case "setsite" -> handleSetSite(player, args);
            case "point"   -> handlePoint(player, args);
            case "draft"   -> handleDraft(player, args);
            case "stake"   -> handleAdminStake(player, args);
            case "restore" -> handleAdminRestore(player, args);
            case "restores" -> { listPendingRestores(player); yield true; }
            case "backup" -> handleAdminBackup(player, args);
            case "create"  -> handleCreate(player, args);
            case "delete"  -> handleDelete(player, args);
            case "edit"    -> handleEdit(player, args);
            case "reload"  -> { plugin.reloadConfig(); player.sendMessage("§a[Arena] 已重载 " + plugin.reloadConfiguredRooms() + " 个房间。"); yield true; }
            case "rooms"  -> { listRooms(player); yield true; }
            default       -> { sendAdminUsage(player); yield true; }
        };
    }

    private boolean adminRoomAction(Player player, String[] args, int roomArgIndex,
                                    java.util.function.Function<UUID, String> action) {
        // roomArgIndex is the index of the room id itself: /csgo admin start <id> -> args[2].
        if (args.length <= roomArgIndex) {
            player.sendMessage("§c用法: /csgo admin " + args[1] + " <房间ID>"); return true;
        }
        UUID roomId = resolveRoomId(player, args[roomArgIndex]);
        if (roomId == null) return true;
        UUID finalRoomId = roomId;
        plugin.getServer().getGlobalRegionScheduler().run(plugin, t ->
                player.sendMessage(action.apply(finalRoomId)));
        return true;
    }

    private boolean handleCreate(Player player, String[] args) {
        if (args.length < 6) {
            player.sendMessage("§c用法: /csgo admin create <id> <world> <min> <max> [targetWins]");
            return true;
        }
        try {
            int min = Integer.parseInt(args[4]);
            int max = Integer.parseInt(args[5]);
            int target = args.length >= 7 ? Integer.parseInt(args[6]) : 5;
            String reason = plugin.createRoomReason(args[2], args[2], args[3], min, max, target,
                    cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.DEFUSAL, true, true, 0L, null);
            player.sendMessage(reason == null
                    ? "§a[Arena] 房间已创建。"
                    : "§c[Arena] " + reason);
        } catch (NumberFormatException e) {
            player.sendMessage("§c[Arena] min/max/targetWins 必须是数字。");
        }
        return true;
    }

    private boolean handleEdit(Player player, String[] args) {
        var edits = plugin.getMapEdit();
        if (edits == null) {
            player.sendMessage("§c[Arena] 地图编辑服务未就绪。");
            return true;
        }
        if (args.length < 3) {
            player.sendMessage("§c用法: /csgo admin edit <地图ID>  或  /csgo admin edit confirm");
            return true;
        }
        if (args[2].equalsIgnoreCase("confirm")) {
            String error = edits.confirm(player.getUniqueId(), mapId -> saveEditedWorld(player, mapId));
            player.sendMessage(error == null ? "§a[Arena] 地图编辑已确认保存，房间可重新开启。" : "§c[Arena] " + error);
            return true;
        }
        String error = edits.begin(player.getUniqueId(), args[2].toLowerCase(Locale.ROOT));
        player.sendMessage(error == null
                ? "§a[Arena] 已锁定地图 §f" + args[2] + " §a进行编辑。完成后执行 §f/csgo admin edit confirm§a。"
                : "§c[Arena] " + error);
        return true;
    }

    private void saveEditedWorld(Player player, String mapId) {
        if (player.getWorld() != null) player.getWorld().save();
        var templates = plugin.getRoomTemplates();
        if (templates == null || mapId == null) return;
        templates.find(mapId).ifPresent(def -> ArenaBoundary.parse(def.boundsSpec()).ifPresent(bounds -> {
            var world = player.getServer().getWorld(bounds.world());
            if (world != null && !world.equals(player.getWorld())) world.save();
        }));
    }

    private boolean handleDelete(Player player, String[] args) {
        if (args.length < 3) { player.sendMessage("§c用法: /csgo admin delete <地图ID>"); return true; }
        String reason = plugin.deleteMap(args[2]);
        player.sendMessage(reason == null ? "§a[Arena] 地图已删除。" : "§c[Arena] " + reason);
        return true;
    }

    private boolean handlePoint(Player player, String[] args) {
        if (args.length < 4) {
            player.sendMessage("§c用法: /csgo admin point <房间ID> <LOBBY|T_SPAWN|CT_SPAWN|SPECTATOR>");
            return true;
        }
        String point = args[3].toUpperCase(Locale.ROOT);
        if (!Set.of("LOBBY", "T_SPAWN", "CT_SPAWN", "SPECTATOR").contains(point)) {
            player.sendMessage("§c[Arena] 不支持的点位。");
            return true;
        }
        if (rooms.findByPlayer(player.getUniqueId()).isPresent()) {
            player.sendMessage("§c[Arena] 你正在比赛房间中，不能编辑地图点位。");
            return true;
        }
        String map = mapOf(args[2]);
        String refusal = plugin.pointRefusal(map, point, player.getLocation());
        if (refusal != null) {
            player.sendMessage("§c[Arena] " + refusal);
            return true;
        }
        plugin.saveMapPoint(map, point, player.getWorld().getName(),
                player.getLocation().getX(), player.getLocation().getY(), player.getLocation().getZ(),
                player.getLocation().getYaw(), player.getLocation().getPitch());
        player.sendMessage("§a[Arena] 已保存 " + point + " 点位。");
        return true;
    }

    // ── Draft publish pipeline ────────────────────────────────────────────────

    /**
     * {@code /csgo admin draft begin|point|spawn|bounds|buyzone|timings|limits|status|publish|discard}
     * — the validated map publish flow. Points capture the admin's current position.
     */
    private boolean handleDraft(Player player, String[] args) {
        if (args.length < 3) { sendDraftUsage(player); return true; }
        var drafts = plugin.getDraftService();
        String action = args[2].toLowerCase(Locale.ROOT);
        if (action.equals("begin")) {
            if (args.length < 4) { player.sendMessage("§c用法: /csgo admin draft begin <id>"); return true; }
            var draft = drafts.begin(player, args[3].toLowerCase(Locale.ROOT), player.getWorld().getName());
            player.sendMessage(draft == null
                    ? "§c[Arena] 该草稿正被 " + drafts.lockedBy(args[3].toLowerCase(Locale.ROOT)) + " 编辑。"
                    : "§a[Arena] 草稿 §f" + draft.id() + " §a已创建，绑定世界 §f" + draft.world() + "§a。");
            return true;
        }
        var draft = drafts.draftOf(player.getUniqueId());
        if (draft == null) { player.sendMessage("§c[Arena] 你没有进行中的草稿，先执行 /csgo admin draft begin <id>。"); return true; }
        var here = draftPoint(player);
        switch (action) {
            case "point" -> {
                if (args.length < 4) { player.sendMessage("§c用法: /csgo admin draft point <SPECTATOR|A|B|BOMB_RESET>"); return true; }
                switch (args[3].toUpperCase(Locale.ROOT)) {
                    case "LOBBY" -> draft.setLobby(here);
                    case "SPECTATOR" -> draft.setSpectator(here);
                    case "A" -> draft.setSiteA(here);
                    case "B" -> draft.setSiteB(here);
                    case "BOMB_RESET" -> draft.setBombReset(here);
                    default -> { player.sendMessage("§c[Arena] 不支持的点位。"); return true; }
                }
                player.sendMessage("§a[Arena] 已记录 §f" + args[3].toUpperCase(Locale.ROOT) + " §a点位。");
            }
            case "spawn" -> {
                if (args.length < 4) { player.sendMessage("§c用法: /csgo admin draft spawn <T|CT> [clear]"); return true; }
                boolean clear = args.length >= 5 && args[4].equalsIgnoreCase("clear");
                if (args[3].equalsIgnoreCase("T")) {
                    if (clear) draft.clearTSpawns(); else draft.addTSpawn(here);
                    draft.syncBuyzonesFromSpawns();
                    player.sendMessage(clear ? "§e[Arena] 已清空 T 出生点。" : "§a[Arena] T 出生点 +1（共 " + draft.tSpawns().size() + "，同时作为购买区）。");
                } else {
                    if (clear) draft.clearCtSpawns(); else draft.addCtSpawn(here);
                    draft.syncBuyzonesFromSpawns();
                    player.sendMessage(clear ? "§e[Arena] 已清空 CT 出生点。" : "§a[Arena] CT 出生点 +1（共 " + draft.ctSpawns().size() + "，同时作为购买区）。");
                }
            }
            case "bounds" -> {
                if (args.length < 4 || (!args[3].equalsIgnoreCase("min") && !args[3].equalsIgnoreCase("max"))) {
                    player.sendMessage("§c用法: /csgo admin draft bounds <min|max>"); return true;
                }
                if (args[3].equalsIgnoreCase("min")) draft.bounds(here, draft.boundsMax());
                else draft.bounds(draft.boundsMin(), here);
                player.sendMessage("§a[Arena] 已记录边界 §f" + args[3].toLowerCase(Locale.ROOT) + "§a。");
            }
            case "buyzone" -> {
                player.sendMessage("§e[Arena] 购买区已改为 T/CT 出生点，请用 spawn 设置。");
            }
            case "timings" -> {
                if (args.length < 6) { player.sendMessage("§c用法: /csgo admin draft timings <冻结秒> <回合秒> <C4秒>"); return true; }
                try {
                    draft.timings(Integer.parseInt(args[3]), Integer.parseInt(args[4]), Integer.parseInt(args[5]));
                    player.sendMessage("§a[Arena] 时间参数已记录（发布时严格校验）。");
                } catch (NumberFormatException e) { player.sendMessage("§c时间参数必须是数字。"); }
            }
            case "limits" -> {
                if (args.length < 5) { player.sendMessage("§c用法: /csgo admin draft limits <min> <max> [targetWins]"); return true; }
                try {
                    draft.limits(Integer.parseInt(args[3]), Integer.parseInt(args[4]));
                    if (args.length >= 6) draft.targetWins(Integer.parseInt(args[5]));
                    player.sendMessage("§a[Arena] 人数/目标已记录。");
                } catch (NumberFormatException e) { player.sendMessage("§c参数必须是数字。"); }
            }
            case "status" -> {
                var errors = draft.validate();
                player.sendMessage("§e[Arena] 草稿 §f" + draft.id() + " §e校验：" + (errors.isEmpty() ? "§a可发布" : "§c" + errors.size() + " 个问题"));
                errors.forEach(e -> player.sendMessage("§c - " + e));
            }
            case "publish" -> {
                var errors = drafts.commit(player, draft);
                if (errors.isEmpty()) {
                    player.sendMessage("§a[Arena] 地图 §f" + draft.id() + " §a已完整发布并载入房间。");
                } else {
                    player.sendMessage("§c[Arena] 发布被拒绝（未写入任何数据）：");
                    errors.forEach(e -> player.sendMessage("§c - " + e));
                }
            }
            case "discard" -> {
                drafts.discard(player.getUniqueId());
                player.sendMessage("§e[Arena] 草稿已丢弃。");
            }
            default -> sendDraftUsage(player);
        }
        if (Set.of("point", "spawn", "bounds", "timings", "limits").contains(action)) drafts.persist(draft);
        return true;
    }

    private cn.yaoguang.csgoarena.domain.RoomDraft.Point draftPoint(Player player) {
        var loc = player.getLocation();
        return new cn.yaoguang.csgoarena.domain.RoomDraft.Point(player.getWorld().getName(),
                loc.getX(), loc.getY(), loc.getZ(), loc.getYaw(), loc.getPitch());
    }

    private static void sendDraftUsage(Player p) {
        p.sendMessage("§e/csgo admin draft§7 begin <id> | point <SPECTATOR|A|B|BOMB_RESET> | spawn <T|CT> [clear]");
        p.sendMessage("§7            bounds <min|max> | timings <冻结> <回合> <C4>");
        p.sendMessage("§7            limits <min> <max> [targetWins] | status | publish | discard");
    }

    private boolean handleSetSite(Player player, String[] args) {
        if (args.length < 4 || (!args[3].equalsIgnoreCase("A") && !args[3].equalsIgnoreCase("B"))) {
            player.sendMessage("§c用法: /csgo admin setsite <房间ID> <A|B> [半径]");
            return true;
        }
        UUID roomId = resolveRoomId(player, args[2]);
        if (roomId == null) return true;
        // The C4 can be planted that far from the point at least, whatever is saved.
        double radius = cn.yaoguang.csgoarena.domain.RoomDraft.SITE_RADIUS;
        if (args.length >= 5) {
            try { radius = Math.max(radius, Math.min(32.0, Double.parseDouble(args[4]))); }
            catch (NumberFormatException e) { player.sendMessage("§c半径必须是数字。"); return true; }
        }
        String arenaId = rooms.find(roomId).map(s -> s.def().mapTemplateId()).orElse(args[2]);
        String refusal = plugin.pointRefusal(arenaId, args[3].toUpperCase(Locale.ROOT), player.getLocation());
        if (refusal != null) {
            player.sendMessage("§c[Arena] " + refusal);
            return true;
        }
        plugin.saveBombSite(arenaId, player.getWorld().getName(), args[3].toUpperCase(Locale.ROOT),
                player.getLocation().getX(), player.getLocation().getY(), player.getLocation().getZ(), radius);
        player.sendMessage("§a[Arena] 已保存 " + args[3].toUpperCase(Locale.ROOT) + " 包点，半径 " + radius + " 格。");
        return true;
    }

    private void listRooms(Player player) {
        Collection<RoomSession> all = rooms.allRooms();
        if (all.isEmpty()) { player.sendMessage("§7[Arena] 当前没有任何房间。"); return; }
        player.sendMessage("§8§m───────§r §e房间列表 §8§m───────§r");
        all.forEach(s -> player.sendMessage("§7- §f" + s.def().id()
                + " §8[" + s.id().toString().substring(0, 8) + "§8] §7玩家: §f"
                + s.activeCount() + "/" + s.def().maxPlayers() + " §7状态: " + stateLabel(s)));
    }

    // ── Info messages ─────────────────────────────────────────────────────────

    private void sendStatus(Player player) {
        rooms.findByPlayer(player.getUniqueId()).ifPresentOrElse(
                s -> player.sendMessage("§7[Arena] 你在房间 §f" + s.def().id()
                        + " §7| 状态: " + stateLabel(s)),
                () -> player.sendMessage("§7[Arena] 你未加入任何房间。输入 §e/csgo gui §7查看可用房间。")
        );
    }

    private static void sendUsage(Player p) {
        p.sendMessage("§e[Arena] §7按 §fM §7或输入 §f/csgo gui §7打开竞技大厅，冻结阶段按 §fB §7打开购买界面。");
        p.sendMessage("§7使用 §f/csgo rules §7查看房间规则（房主可以修改），§f/csgo help §7查看完整玩法提示。");
    }

    private static void sendAdminUsage(Player p) {
        p.sendMessage("§e/csgo admin§7 gui|help|rules|create|delete|reload|start|pause|resume|close|rooms");
        p.sendMessage("§7            point|setsite|draft|edit|stake|restore|restores|backup");
    }

    private static void noPermission(Player p) {
        p.sendMessage("§c[Arena] 权限不足。需要本服 OP，或 csgo.admin / csgo.* / *。");
    }

    // ── Tab completion ────────────────────────────────────────────────────────

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        if (!(sender instanceof Player player)) return List.of();
        if (args.length == 1) {
            var opts = new ArrayList<>(List.of("join", "leave", "gui", "rules", "buy", "timeout", "surrender", "votekick", "vote", "warmup", "help"));
            if (ArenaPermissions.isAdmin(player)) opts.add("admin");
            return filter(opts, args[0]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("admin") && ArenaPermissions.isAdmin(player))
            return filter(List.of("gui", "help", "rules", "start", "pause", "resume", "close", "rooms",
                    "setsite", "point", "create", "delete", "reload", "draft", "stake",
                    "restore", "restores", "backup", "edit"), args[1]);
        if (args.length == 2 && args[0].equalsIgnoreCase("votekick")) return filter(teamMates(player), args[1]);
        if (args.length == 2 && args[0].equalsIgnoreCase("join"))
            return filter(roomIds(), args[1]);
        if (args.length == 3 && args[0].equalsIgnoreCase("admin")
                && args[1].equalsIgnoreCase("setsite") && ArenaPermissions.isAdmin(player))
            return filter(List.of("A", "B"), args[2]);
        if (args.length == 3 && args[0].equalsIgnoreCase("admin") && ArenaPermissions.isAdmin(player)
                && args[1].equalsIgnoreCase("backup"))
            return filter(List.of("list", "restore", "scan"), args[2]);
        if (args.length == 3 && args[0].equalsIgnoreCase("admin") && ArenaPermissions.isAdmin(player)
                && args[1].equalsIgnoreCase("restore"))
            return filter(onlineNames(), args[2]);

        if (args.length == 3 && args[0].equalsIgnoreCase("join"))
            return filter(List.of("T", "CT"), args[2]);
        if (args.length == 3 && args[0].equalsIgnoreCase("admin")
                && List.of("start","pause","resume","close","setsite","point","delete","rules").contains(args[1].toLowerCase())
                && ArenaPermissions.isAdmin(player))
            return filter(roomIds(), args[2]);
        if (args.length == 4 && args[0].equalsIgnoreCase("admin") && ArenaPermissions.isAdmin(player)
                && args[1].equalsIgnoreCase("restore"))
            return filter(backupSlots(), args[3]);
        if (args.length == 4 && args[0].equalsIgnoreCase("admin") && ArenaPermissions.isAdmin(player)
                && args[1].equalsIgnoreCase("backup")
                && List.of("list", "restore", "scan").contains(args[2].toLowerCase()))
            return filter(onlineNames(), args[3]);
        if (args.length == 5 && args[0].equalsIgnoreCase("admin") && ArenaPermissions.isAdmin(player)
                && args[1].equalsIgnoreCase("backup") && args[2].equalsIgnoreCase("restore"))
            return filter(backupSlots(), args[4]);
        return List.of();
    }

    private List<String> teamMates(Player player) {
        return rooms.findByPlayer(player.getUniqueId()).map(session -> {
            var side = session.participant(player.getUniqueId()).map(p -> p.team()).orElse(null);
            return session.participants().values().stream().filter(p -> p.team() == side && !p.playerId().equals(player.getUniqueId()))
                    .map(p -> plugin.getServer().getPlayer(p.playerId())).filter(Objects::nonNull).map(Player::getName).toList();
        }).orElse(List.of());
    }

    // ── Utilities ─────────────────────────────────────────────────────────────

    private UUID resolveRoomId(Player player, String input) {
        // Try UUID parse first; otherwise treat as room def-id short name
        try { return UUID.fromString(input); }
        catch (IllegalArgumentException ignored) {}
        return rooms.allRooms().stream()
                .filter(s -> s.def().id().equalsIgnoreCase(input))
                .map(RoomSession::id)
                .findFirst()
                .orElseGet(() -> { player.sendMessage("§c[Arena] 找不到房间: " + input); return null; });
    }

    /** The map behind the name of a room or of a map: the points belong to the map. */
    private String mapOf(String name) {
        return rooms.allRooms().stream().map(RoomSession::def).filter(def -> def.id().equalsIgnoreCase(name)).findFirst()
                .or(() -> plugin.getRoomTemplates() == null ? Optional.empty() : plugin.getRoomTemplates().find(name))
                .map(def -> def.mapTemplateId()).orElse(name);
    }

    private List<String> roomIds() {
        return rooms.allRooms().stream().map(s -> s.def().id()).toList();
    }

    private List<String> onlineNames() {
        return plugin.getServer().getOnlinePlayers().stream().map(Player::getName).toList();
    }

    private static int parsePage(String s, int fallback) {
        try { int n = Integer.parseInt(s); return n < 1 ? fallback : n; }
        catch (NumberFormatException e) { return fallback; }
    }

    private static List<String> backupSlots() {
        List<String> slots = new ArrayList<>(AdminInventoryBackupPolicy.MAX_SLOTS);
        for (int i = 1; i <= AdminInventoryBackupPolicy.MAX_SLOTS; i++) slots.add(String.valueOf(i));
        return slots;
    }

    private static List<String> filter(List<String> opts, String prefix) {
        return opts.stream().filter(o -> o.toLowerCase().startsWith(prefix.toLowerCase())).toList();
    }

    private static String stateLabel(RoomSession s) {
        return switch (s.state()) {
            case LOBBY    -> "§a大厅";
            case STARTING -> "§e准备中";
            case LIVE     -> "§c进行中";
            case ROUND_END-> "§6回合结束";
            case FINISHED -> "§7已结束";
            default       -> "§8关闭";
        };
    }
}
