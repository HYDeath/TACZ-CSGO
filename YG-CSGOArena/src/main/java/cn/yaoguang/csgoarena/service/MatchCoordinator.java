package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.CsgoArenaPlugin;
import cn.yaoguang.csgoarena.domain.*;
import cn.yaoguang.csgoarena.economy.EconomyConfig;
import cn.yaoguang.csgoarena.economy.MatchEconomy;
import cn.yaoguang.csgoarena.listener.ArenaFreezeListener;
import cn.yaoguang.csgoarena.listener.ArenaRuntimeProtectionListener;
import cn.yaoguang.csgoarena.shop.ArenaItemLifecycleListener;
import cn.yaoguang.csgoarena.shop.HotbarSlots;
import cn.yaoguang.csgoarena.shop.LoadoutManager;
import cn.yaoguang.csgoarena.shop.RoundLoadoutPolicy;
import cn.yaoguang.csgoarena.storage.SqlRoomTemplateRepository;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

/**
 * Drives the arena FSM and round lifecycle on the Folia GlobalScheduler thread.
 *
 * <p><b>Thread rule:</b> every public method must be called on the GlobalScheduler
 * thread. Phase timers fire on that same thread. Player-facing operations (teleport,
 * inventory swap) are dispatched to EntityScheduler inside helper methods.
 */
public final class MatchCoordinator {

    private static final long WARMUP_TICKS     = 30 * 20L;   // 30 s pre-match warmup
    private static final long MATCH_END_TICKS  = RoundEndTiming.MATCH_END_TICKS;
    /** sv_spawn_afk_bomb_drop_time 15, from the end of the freeze time on: nobody can move before. */
    private static final long IDLE_C4_TICKS = 15 * 20L;
    /** sv_warmup_to_freezetime_delay 4. */
    private static final long WARMUP_END_TICKS = 4 * 20L;
    /** mp_respawn_immunitytime 4. */
    private static final long WARMUP_IMMUNITY_TICKS = 4 * 20L;
    private static final long TDM_RESPAWN_TICKS = 40L;       // 2 s on the death screen
    private static final long RESUME_DELAY     = 3  * 20L;   // 3 s before next freeze after resume

    private final CsgoArenaPlugin plugin;
    private final RoomRegistry rooms;
    private final CombatActionSnapshot combatActions;
    private final Logger log;
    private final AtomicLong seq = new AtomicLong(System.currentTimeMillis());
    private LoadoutManager loadout;   // injected after construction via setLoadout()
    private cn.yaoguang.csgoarena.listener.MatchHealthListener matchHealth;
    private cn.yaoguang.csgoarena.shop.ArenaBuyService buyService;
    private BombRuntimeService bombRuntime;
    private CombatContextPublisher combatContexts;
    private StakeEscrowService stakeEscrows;
    private ArenaPlayerLifecycleService playerLifecycle;
    private ArenaSpectatorService spectators;
    private ArenaTrespassService trespass;
    private volatile cn.yaoguang.csgoarena.port.MarketTaxPort marketTax;
    private final MapLeaseRegistry mapLeases = new MapLeaseRegistry();
    private final Map<UUID, Team> pendingHudWinner = new java.util.concurrent.ConcurrentHashMap<>();
    /** Match ids whose official reward reservation is already paid out or released. */
    private final Set<String> settledRewards = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.ConcurrentHashMap<UUID, TdmRuntime> tdmRuntimes = new java.util.concurrent.ConcurrentHashMap<>();
    /** Decided, but still on the screen with the last score. */
    private final java.util.concurrent.ConcurrentHashMap<UUID, TdmRuntime> tdmFinished = new java.util.concurrent.ConcurrentHashMap<>();
    private final TdmRespawnService tdmRespawns = new TdmRespawnService();
    public MatchCoordinator(CsgoArenaPlugin plugin, RoomRegistry rooms,
                            CombatActionSnapshot combatActions) {
        this.plugin        = Objects.requireNonNull(plugin, "plugin");
        this.rooms         = Objects.requireNonNull(rooms,  "rooms");
        this.combatActions = Objects.requireNonNull(combatActions, "combatActions");
        this.log           = plugin.getLogger();
    }

    public void setMatchHealth(cn.yaoguang.csgoarena.listener.MatchHealthListener matchHealth) {
        this.matchHealth = matchHealth;
    }

    /** Injected by CsgoArenaPlugin after Bridge registers WeaponGiverPort. */
    public void setLoadout(LoadoutManager loadout) { this.loadout = loadout; }

    public void setBuyService(cn.yaoguang.csgoarena.shop.ArenaBuyService buyService) {
        this.buyService = buyService;
    }

    public void setBombRuntime(BombRuntimeService bombRuntime) { this.bombRuntime = bombRuntime; }
    public void setCombatContexts(CombatContextPublisher combatContexts) { this.combatContexts = combatContexts; }
    public void setStakeEscrows(StakeEscrowService stakeEscrows) { this.stakeEscrows = stakeEscrows; }
    public void setPlayerLifecycle(ArenaPlayerLifecycleService playerLifecycle) { this.playerLifecycle = playerLifecycle; }
    public void setSpectators(ArenaSpectatorService spectators) { this.spectators = spectators; }
    public void setTrespass(ArenaTrespassService trespass) { this.trespass = trespass; }
    public void setMarketTax(cn.yaoguang.csgoarena.port.MarketTaxPort marketTax) { this.marketTax = marketTax; }

    public MapLeaseRegistry mapLeases() { return mapLeases; }

    public org.bukkit.Location spawnLocation(RoomSession s, Player player) {
        return resolveTeamSpawn(s, player).orElse(null);
    }

    // ── Room lifecycle ────────────────────────────────────────────────────────

    public RoomSession openRoom(UUID roomId, RoomDefinition def) {
        return openRoom(roomId, def, null);
    }

    public RoomSession openRoom(UUID roomId, RoomDefinition def, UUID ownerId) {
        RoomSession s = rooms.create(roomId, def, ownerId);
        log.info("[Arena] Room opened: " + roomId);
        return s;
    }

    public void closeRoom(UUID roomId) {
        rooms.find(roomId).ifPresent(s -> {
            s.markClosing();
            plugin.getTabValues().clear(roomId);
            setFreezeLock(s, false);
            hideMatchHud(s);
            cancelPhase(s);
            tdmRespawns.cancelRoom(roomId);
            if (bombRuntime != null) bombRuntime.clearRound(s, "room-closed");
            if (stakeEscrows != null && s.def().stakeAmount() > 0) {
                stakeEscrows.refundAll(roomId, "room-closed");
            }
            // A forced close skips settleRewards(); the reserved pool must not stay locked.
            s.match().ifPresent(m -> releaseUnsettledReward(m.id(), "room closed"));
            combatActions.removeRoom(roomId);
            if (combatContexts != null) combatContexts.removeRoom(roomId);
            if (buyService != null) buyService.endRound(roomId);
            roundDeadlines.remove(roomId);
            freezeDeadlines.remove(roomId);
            plugin.cleanupArenaDrops(roomId);
            if (playerLifecycle == null) {
                mapLeases.release(roomId);
                s.setState(RoomState.CLOSED);
                rooms.close(roomId);
                return;
            }
            playerLifecycle.exitAll(s, ArenaPlayerLifecycleService.ExitReason.ROOM_CLOSED)
                    .whenComplete((ignored, error) -> plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
                        mapLeases.release(s.id());
                        s.setState(RoomState.CLOSED);
                        rooms.close(roomId);
                        if (error != null) log.warning("[Arena] Room closed with pending recoveries: " + roomId);
                        log.info("[Arena] Room closed: " + roomId);
                    }));
        });
    }

    // ── Match start ───────────────────────────────────────────────────────────

    public boolean startMatch(UUID roomId) {
        return startMatchReason(roomId) == null;
    }

    /** {@code null} means the match is starting; otherwise a player-facing reason. */
    public String startMatchReason(UUID roomId) {
        // No Optional.map here: it takes the null of a match that starts for a room that is not there.
        RoomSession s = rooms.find(roomId).orElse(null);
        if (s == null) return "找不到房间";
        plugin.refreshLobbyRoomsFromPublished(s.def().mapTemplateId());
        String deny = startPreconditions(s);
        if (deny != null) return deny;
        if (mapLeases.acquire(s.def().mapTemplateId(), roomId).isEmpty()) {
            String busy = "该地图正在被其他房间使用";
            broadcastRoom(s, "§c[Arena] " + busy + "。");
            return busy;
        }

        String matchId = "match-" + seq.incrementAndGet();
        Match match = new Match(matchId, roomId, s.def().rules());
        s.setState(RoomState.STARTING);
        if (s.def().stakeAmount() > 0) {
            if (marketTax == null || !marketTax.supportsStakes() || stakeEscrows == null) {
                mapLeases.release(roomId);
                s.setState(RoomState.LOBBY);
                return "押注比赛需要经济插件（YG-MarketTax 或 Vault），当前不可用";
            }
            stakeEscrows.lockAll(s, matchId).whenComplete((locked, lockError) ->
                    plugin.getServer().getGlobalRegionScheduler().run(plugin, lockTask -> {
                        if (s.isClosing()) {
                            // closeRoom already refunded; catch stakes that locked after it.
                            stakeEscrows.refundAll(roomId, "room-closed");
                            return;
                        }
                        if (lockError != null || !Boolean.TRUE.equals(locked)) {
                            mapLeases.release(roomId);
                            s.setState(RoomState.LOBBY);
                            broadcastRoom(s, "§c[Arena] 押注冻结失败，比赛未开始。" + stakesBack(stakeEscrows.held(roomId)));
                            passOwnerOn(s);
                            return;
                        }
                        // The treasury pays matches without a stake only; there is no reservation to give back.
                        s.setOfficialReward(false);
                        settledRewards.add(match.id());
                        beginFieldEntry(s, match);
                    }));
            broadcastRoom(s, "§e[Arena] §f正在冻结押注……");
            return null;
        }
        reserveOfficialRewardThenEnter(s, match);
        return null;
    }

    private String startPreconditions(RoomSession s) {
        if (s.state() == RoomState.STARTING) {
            broadcastRoom(s, "§c[Arena] 正在开赛，请稍候");
            return "正在开赛，请稍候";
        }
        if (s.state() != RoomState.LOBBY) {
            broadcastRoom(s, "§c[Arena] 当前房间状态无法开赛");
            return "当前房间状态无法开赛";
        }
        if (s.activeCount() < 1) {
            broadcastRoom(s, "§c[Arena] 请先加入潜伏者或保卫者再开赛");
            return "请先加入潜伏者或保卫者再开赛";
        }
        if (s.rulesChanging()) {
            broadcastRoom(s, "§c[Arena] 房主还在改规则，关掉规则菜单才能开赛");
            return "规则菜单还开着，关掉它才能开赛";
        }
        if (!s.allReady()) return notifyUnreadyPlayers(s);
        if (!requireTaczClients(s)) {
            broadcastRoom(s, "§c[Arena] 房间内有玩家未安装 TACZ 枪械模组，无法开赛");
            return "房间内有玩家未安装 TACZ 枪械模组，无法开赛";
        }
        if (s.def().stakeAmount() > 0) {
            if (stakeEscrows == null) {
                broadcastRoom(s, "§c[Arena] 押注服务不可用，押注比赛禁止开赛");
                return "押注服务不可用，押注比赛禁止开赛";
            }
            if (!stakeEscrows.allConfirmed(s)) {
                broadcastRoom(s, "§c[Arena] 所有参赛玩家必须先确认押注");
                return "所有参赛玩家必须先确认押注";
            }
        } else if (marketTax == null) {
            broadcastRoom(s, "§c[Arena] 官方奖励服务不可用，禁止开赛");
            return "官方奖励服务不可用，禁止开赛";
        }
        if (marketTax != null) {
            var denied = s.participants().values().stream()
                    .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                    .filter(p -> CompetitiveEligibility.blocks(marketTax.competitiveEligibility(p.playerId())))
                    .toList();
            if (!denied.isEmpty()) {
                broadcastRoom(s, "§c[Arena] 有玩家不符合竞技资格，禁止开赛");
                return "有玩家不符合竞技资格，禁止开赛";
            }
        }
        if (teamSpawns(s, Team.T).isEmpty() || teamSpawns(s, Team.CT).isEmpty()) {
            String missing = "地图没有 T/CT 出生点，请先在管理界面发布地图点位";
            broadcastRoom(s, "§c[Arena] " + missing);
            return missing;
        }
        return null;
    }

    private String notifyUnreadyPlayers(RoomSession s) {
        java.util.List<String> names = new java.util.ArrayList<>();
        java.util.List<Player> holdouts = new java.util.ArrayList<>();
        for (UUID id : s.unreadyCombatants()) {
            Player online = plugin.getServer().getPlayer(id);
            String name = online != null ? online.getName()
                    : plugin.getServer().getOfflinePlayer(id).getName();
            names.add(name);
            if (online != null && online.isOnline()) holdouts.add(online);
        }
        String reason = StartReadyPolicy.hostMessage(names);
        broadcastRoom(s, StartReadyPolicy.hostChat(reason));
        var client = plugin.getArenaClientPort();
        for (Player holdout : holdouts) {
            holdout.sendTitle(StartReadyPolicy.reminderTitle(), StartReadyPolicy.reminderSubtitle(), 5, 50, 10);
            holdout.sendMessage(StartReadyPolicy.reminderChat());
            if (client != null) client.sendSnapshot(holdout, "lobby", StartReadyPolicy.reminderToast());
        }
        return reason;
    }

    private void reserveOfficialRewardThenEnter(RoomSession s, Match match) {
        boolean money = marketTax == null || marketTax.supportsStakes();
        s.setOfficialReward(money && (plugin.getRoomRules() == null || plugin.getRoomRules().paysOfficialReward(s)));
        if (!s.officialReward()) {
            settledRewards.add(match.id()); // there is no reservation to give back
            broadcastRoom(s, money ? "§e[Arena] §f本房间改过规则，这场比赛没有官方奖励。" : "§e[Arena] §f服务器没有经济插件，这场比赛没有官方奖励。");
            beginFieldEntry(s, match);
            return;
        }
        long rewardPool;
        try {
            rewardPool = s.def().gameMode() == RoomDefinition.GameMode.TEAM_DEATHMATCH
                    ? RewardAllocator.tdmPool(match.rules().regulationTargetWins())
                    : Math.multiplyExact((long) match.rules().maxRounds(),
                    RewardAllocator.DEFAULT_ROUND_REWARD);
        } catch (ArithmeticException overflow) {
            abortStartBeforeField(s, match, "§c[Arena] 官方奖励金额溢出，比赛未开始。",
                    "reward pool overflow");
            return;
        }
        UUID organizer = s.ownerId().orElseGet(() -> s.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .map(RoomSession.Participant::playerId).findFirst().orElse(null));
        if (organizer == null || marketTax == null) {
            abortStartBeforeField(s, match, "§c[Arena] 官方奖励服务不可用，比赛未开始。",
                    "official reward unavailable");
            return;
        }
        broadcastRoom(s, "§e[Arena] §f正在预留官方奖励金……");
        MoneyCalls.ask(() -> marketTax.reserveRoundReward(rewardRequestId(match.id()), organizer, rewardPool,
                "CSGO official match reward pool: " + match.id()))
                .whenComplete((reservation, reserveError) ->
                        plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
                            boolean ok = reserveError == null && reservation != null
                                    && (reservation.outcome() == cn.yaoguang.csgoarena.port.MarketTaxPort.ReserveOutcome.RESERVED
                                    || reservation.outcome() == cn.yaoguang.csgoarena.port.MarketTaxPort.ReserveOutcome.ALREADY_EXISTS);
                            if (s.state() != RoomState.STARTING || s.isClosing()) {
                                // The start was cancelled while the treasury answered: give the pool back.
                                if (ok) releaseRewardReservation(match.id(), "match start cancelled during reservation");
                                return;
                            }
                            if (!ok) {
                                abortStartBeforeField(s, match, "§c[Arena] 官方奖励预留失败，比赛未开始。",
                                        "reward reservation failed");
                                return;
                            }
                            beginFieldEntry(s, match);
                        }));
    }

    private void abortStartBeforeField(RoomSession s, Match match, String playerMessage, String logReason) {
        if (s.state() != RoomState.STARTING || s.initialFieldReady()) return;
        tdmRuntimes.remove(s.id());
        broadcastRoom(s, playerMessage);
        log.warning("[Arena] " + logReason + " for " + (match == null ? s.id() : match.id()));
        if (match != null) releaseRewardReservation(match.id(), logReason);
        if (stakeEscrows != null && s.def().stakeAmount() > 0) {
            stakeEscrows.refundAll(s.id(), "start-aborted");
        }
        mapLeases.release(s.id());
        s.setState(RoomState.LOBBY);
        passOwnerOn(s);
    }

    /** The owner has gone from a waiting room: without a new one the others could neither start nor change it. On the global thread. */
    public void passOwnerOn(RoomSession s) {
        if (s.state() != RoomState.LOBBY || s.isClosing()) return;
        UUID before = s.ownerId().orElse(null);
        UUID next = s.passOwnerOn(id -> plugin.getServer().getPlayer(id) != null).orElse(null);
        if (next == null) return;
        broadcastRoom(s, "§e[Arena] 房主已离开，" + playerName(next) + " 现在是房主。");
        var rules = plugin.getRoomRulesGui();
        if (rules == null) return;
        // He may have gone in the middle of a change of the rules, which nobody else could end.
        if (s.rulesChanging()) rules.tell(s, playerName(before));
        rules.membersChanged(s);
    }

    private void beginFieldEntry(RoomSession s, Match match) {
        if (s.def().gameMode() == RoomDefinition.GameMode.TEAM_DEATHMATCH) beginCapturedTdm(s, match);
        else beginCapturedMatch(s, match);
    }

    private void beginCapturedMatch(RoomSession s, Match match) {
        if (s.state() != RoomState.STARTING || s.isClosing()) {
            releaseRewardReservation(match.id(), "match start cancelled before inventory capture");
            return;
        }
        s.setMatch(match);
        EconomyConfig ecoCfg = loadEconomyConfig();
        s.setMatchEconomy(new MatchEconomy(ecoCfg.withMoney(
                match.rules().value(RoomRule.START_MONEY), match.rules().value(RoomRule.MAX_MONEY))));
        publishSnapshot(s, RoundPhase.FREEZE);
        s.activateSpectators();
        claimMatchZones(s);
        broadcastRoom(s, "§e[Arena] §f正在进入比赛现场并安全保存背包……");
        runFreeze(s);
        log.info("[Arena] Match " + match.id() + " entering the field in room " + s.id());
    }

    private static String rewardRequestId(String matchId) {
        return "csgo-reward-" + matchId;
    }

    /** @return what everybody won or lost */
    private Map<UUID, Long> settleStakes(RoomSession s, String matchId, Team winner) {
        if (stakeEscrows == null || s.def().stakeAmount() <= 0) return Map.of();
        Map<UUID, Team> teams = new java.util.HashMap<>();
        // winner is the original team; the side a player stands on changes at half-time.
        s.participants().forEach((id, p) -> teams.put(id, p.rewardState().team()));
        Map<UUID, Long> outcome = stakeEscrows.outcome(s, matchId, winner, teams);
        var settlement = stakeEscrows.settleAll(s, matchId, winner, teams);
        settlement.done().whenComplete((settled, error) -> {
            if (error != null) log.severe("[Arena] Stake settlement failed for " + matchId + ": " + error.getMessage());
            boolean waits = error != null || settled == StakeEscrowService.Settled.WAITS;
            broadcastRoom(s, settlement.refund() ? stakesBack(waits || settled == StakeEscrowService.Settled.IN_DOUBT)
                    : waits ? "§c[Arena] 有押注没能到账，已记下。经济插件恢复后，服务器下次启动时自动补发，管理员也可以马上补发。"
                    : settled == StakeEscrowService.Settled.IN_DOUBT ? "§c[Arena] 有押注不知道到账没有，已记下，请管理员核对。"
                    : "§6[Arena] 押注已自动结算到账。");
        });
        return settlement.refund() ? Map.of() : outcome;
    }

    private static String stakesBack(boolean held) {
        return held ? "§c[Arena] 押注要退还，但有的还没退成，已记下。管理员可以用 /csgo admin stake 查看和处理。" : "§6[Arena] 押注已退还。";
    }

    /** Nobody has won: everybody gets his stake back, and is told so when he has it. */
    private void tie(RoomSession s, String matchId, String reason) {
        if (stakeEscrows == null || s.def().stakeAmount() <= 0) {
            broadcastRoom(s, "§e[Arena] 平局，没有官方奖励。");
            return;
        }
        stakeEscrows.refundAll(s.id(), reason).toCompletableFuture().whenComplete((ignored, error) -> {
            if (error != null) log.severe("[Arena] Stake refund failed for " + matchId + ": " + error.getMessage());
            broadcastRoom(s, "§e[Arena] 平局" + (stakeEscrows.held(s.id()) ? "。" + stakesBack(true) : "，押注已退还。"));
        });
    }

    private static String rewardPaymentId(String matchId, UUID playerId) {
        return "csgo-reward-" + matchId + "-" + playerId;
    }

    private void releaseUnsettledReward(String matchId, String reason) {
        if (matchId != null && !settledRewards.contains(matchId)) releaseRewardReservation(matchId, reason);
    }

    private void releaseRewardReservation(String matchId, String reason) {
        if (marketTax == null) return;
        MoneyCalls.ask(() -> marketTax.release(rewardRequestId(matchId), reason)).whenComplete((result, error) -> {
            if (error != null) log.warning("[Arena] Failed to release reward reservation for " + matchId + ": " + error.getMessage());
        });
    }

    private void beginCapturedTdm(RoomSession s, Match compatibilityMatch) {
        if (s.state() != RoomState.STARTING || s.isClosing()) {
            releaseRewardReservation(compatibilityMatch.id(), "TDM start cancelled before inventory capture");
            mapLeases.release(s.id());
            return;
        }
        s.setMatch(compatibilityMatch);
        TdmMatch tdm = new TdmMatch(s.def().rules().regulationTargetWins());
        s.participants().values().stream().filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .forEach(p -> tdm.addPlayer(p.playerId(), p.team()));
        s.rememberMatchTeams();
        tdmRuntimes.put(s.id(), new TdmRuntime(tdm, winner -> finishTdm(s, winner), seq.incrementAndGet()));
        publishSnapshot(s, RoundPhase.FREEZE);
        claimMatchZones(s);
        captureParticipants(s, compatibilityMatch.id()).whenComplete((entered, error) ->
                plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
                    if (FieldCapturePolicy.abortStart(s.state(), Boolean.TRUE.equals(entered), error, s.initialFieldReady())) {
                        abortStartForInventory(s, compatibilityMatch, "TDM participant inventory capture failed");
                        return;
                    }
                    if (s.state() != RoomState.STARTING) return;
                    // Somebody may have joined while the inventories were saved.
                    TdmRuntime runtime = tdmRuntimes.get(s.id());
                    if (runtime != null) s.participants().keySet().forEach(id -> joinTdm(s, runtime, id));
                    s.rememberMatchTeams();
                    markCombatantsEntered(s);
                    newCombatants(s).forEach(player -> enterField(s, player, () -> spawnOnOwnSide(s, player)));
                    // Before anybody spawns: the threads of the players ask for it, see applyTdmRespawnState.
                    freezeDeadlines.put(s.id(), System.nanoTime() + s.def().rules().freezeTicks() * 50_000_000L);
                    s.setState(RoomState.LIVE);
                    teleportToSpawns(s, 1);
                    resetTdmPlayers(s);
                    startMatchHudTask(s);
                    broadcastTitle(s, "§e团队死斗", "§7购买装备阶段 — " + (s.def().rules().freezeTicks() / 20) + "s", 10, 40, 20);
                    schedule(s, s.def().rules().freezeTicks(), () -> runTdmLive(s));
                }));
    }

    private void runTdmLive(RoomSession s) {
        if (s.state() != RoomState.LIVE || !tdmRuntimes.containsKey(s.id())) return;
        freezeDeadlines.remove(s.id());
        setFreezeLock(s, false);
        publishSnapshot(s, RoundPhase.LIVE);
        long ticks = s.def().rules().roundTicks();
        roundDeadlines.put(s.id(), System.nanoTime() + ticks * 50_000_000L);
        startBoundaryTask(s);
        startTdmHudTask(s);
        broadcastActionBar(s, "§a▶ 团队死斗开始！");
        scheduleWithoutCancellingRepeats(s, ticks, () -> finishTdmByTime(s));
    }

    private void scheduleWithoutCancellingRepeats(RoomSession s, long ticks, Runnable action) {
        s.phaseTask = plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> action.run(), ticks);
    }

    /**
     * Ticket-driven TDM death: records the kill exactly once and, when the
     * match is still live afterwards, issues a one-shot respawn ticket. No
     * player state is mutated here — {@code PlayerRespawnEvent} claims the
     * ticket and applies spawn position and state.
     */
    public boolean handleTdmDeath(RoomSession s, String eventId, UUID killer, UUID victim) {
        TdmRuntime runtime = tdmRuntimes.get(s.id());
        if (runtime == null || s.state() != RoomState.LIVE) {
            if (s.state() == RoomState.ROUND_END && s.contains(victim)) scheduleTdmRespawn(s, victim);
            return false;
        }
        joinTdm(s, runtime, victim);
        // Only an opponent scores: no points for a team mate or somebody outside the match.
        Team victimTeam = runtime.match().teamOf(victim);
        if (victimTeam == null) return false;
        Team killerTeam = runtime.match().teamOf(killer);
        UUID scorer = killerTeam == null || killerTeam == victimTeam ? null : killer;
        boolean recorded = runtime.onDeath(eventId, scorer, victim);
        // A terminal death removes the runtime synchronously via finishTdm, so
        // isTdmLive is false here and no ticket is issued for match-ending kills.
        // Its victim stands up again all the same: nobody watches the result from the death screen.
        if (recorded && s.contains(victim)) {
            if (isTdmLive(s)) tdmRespawns.issue(victim, s.id(), runtime.generation());
            scheduleTdmRespawn(s, victim);
        }
        return recorded;
    }

    /** Players who come into a running deathmatch count from then on. */
    private void joinTdm(RoomSession s, TdmRuntime runtime, UUID playerId) {
        if (runtime.match().teamOf(playerId) != null) return;
        s.participant(playerId).filter(p -> p.team() != Team.SPECTATOR)
                .ifPresent(p -> runtime.match().addPlayer(playerId, p.team()));
    }

    /**
     * Respawns the victim without a click. Folia does not fire the respawn event
     * for a forced respawn on every build, so whoever claims the ticket first —
     * the event or this task — places the player.
     */
    private void scheduleTdmRespawn(RoomSession s, UUID victim) {
        Player player = plugin.getServer().getPlayer(victim);
        if (player == null) return;
        player.getScheduler().runDelayed(plugin, task -> {
            if (!player.isOnline()) return;
            if (player.isDead()) plugin.getRespawnPlace().respawn(player, spawnLocation(s, player));
            player.getScheduler().runDelayed(plugin, later -> {
                plugin.getRespawnPlace().back(player);
                if (!player.isOnline()) return;
                if (!isTdmLive(s)) {
                    // Decided meanwhile: back to the map for the result, there is nothing left to fight with.
                    if (s.state() == RoomState.ROUND_END && s.playingSide(victim) != Team.SPECTATOR) teleportPlayerToTeamSpawn(s, player);
                    return;
                }
                TdmRuntime runtime = tdmRuntimes.get(s.id());
                if (runtime == null
                        || tdmRespawns.claim(victim, s.id(), runtime.generation()).isEmpty()) return;
                teleportPlayerToTeamSpawn(s, player);
                applyTdmRespawnState(s, player);
            }, null, 2L);
        }, null, TDM_RESPAWN_TICKS);
    }

    /** The preparation time of a deathmatch. It has no round that could be asked for its phase. */
    public boolean inTdmFreeze(RoomSession s) {
        return isTdmLive(s) && freezeDeadlines.containsKey(s.id());
    }

    public boolean isTdmLive(RoomSession s) {
        return s.def().gameMode() == RoomDefinition.GameMode.TEAM_DEATHMATCH
                && s.state() == RoomState.LIVE && tdmRuntimes.containsKey(s.id());
    }

    /**
     * Claims the player's respawn ticket and resolves the team spawn location.
     * Thread-safe (called from the respawn event's region thread): only touches
     * concurrent maps and immutable runtime state. Empty when the ticket is
     * stale — match ended, new match generation, or the player left the room.
     */
    public Optional<org.bukkit.Location> claimTdmRespawn(RoomSession s, Player player) {
        TdmRuntime runtime = tdmRuntimes.get(s.id());
        if (runtime == null || !s.contains(player.getUniqueId())) return Optional.empty();
        if (tdmRespawns.claim(player.getUniqueId(), s.id(), runtime.generation()).isEmpty()) {
            return Optional.empty();
        }
        return resolveTeamSpawn(s, player);
    }

    /**
     * Restores Adventure mode, full health, a 2 s invulnerability window, the
     * Arena kit loadout and match visibility on the player's entity thread.
     */
    public void applyTdmRespawnState(RoomSession s, Player player) {
        player.getScheduler().runDelayed(plugin, task -> {
            if (!player.isOnline() || !isTdmLive(s)) return;
            Team team = s.participant(player.getUniqueId()).map(RoomSession.Participant::team).orElse(null);
            if (team == null || team == Team.SPECTATOR) return;
            player.setGameMode(org.bukkit.GameMode.ADVENTURE);
            ArenaHealthScale.resetRound(player, s.def().rules());
            ArenaBodyScale.resetRound(player);
            if (plugin.getYsmTeamModels() != null) plugin.getYsmTeamModels().apply(s, player, team);
            player.setCollidable(s.def().rules().collision());
            player.setInvulnerable(true);
            if (loadout != null) loadout.resetLoadout(player, team, s.def().rules());
            if (inTdmFreeze(s)) {
                ArenaFreezeListener.apply(player, true); // runTdmLive lets everybody go
                return;
            }
            player.getScheduler().runDelayed(plugin, later -> {
                if (player.isOnline()) player.setInvulnerable(false);
            }, null, 40L);
        }, null, 1L);
    }

    /** Initial placement at match start; not used for death respawns. */
    public void respawnTdmPlayer(RoomSession s, Player player) {
        if (!isTdmLive(s) || !s.contains(player.getUniqueId())) return;
        teleportPlayerToTeamSpawn(s, player);
        applyTdmRespawnState(s, player);
    }

    private void resetTdmPlayers(RoomSession s) {
        s.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .filter(p -> !needsFirstEntry(s, p.playerId()))
                .forEach(p -> {
                    Player player = plugin.getServer().getPlayer(p.playerId());
                    if (player != null) respawnTdmPlayer(s, player);
                });
    }

    private void finishTdmByTime(RoomSession s) {
        TdmRuntime runtime = tdmRuntimes.get(s.id());
        if (runtime == null) return;
        var winner = MatchWinnerPolicy.regulationWinner(runtime.match().tScore(), runtime.match().ctScore());
        if (winner.isEmpty()) {
            finishTdmTie(s);
            return;
        }
        if (!runtime.match().finishByTime(winner.get())) return;
        finishTdm(s, winner.get());
    }

    private void finishTdmTie(RoomSession s) {
        TdmRuntime runtime = tdmRuntimes.remove(s.id());
        if (runtime == null) return;
        s.match().ifPresent(m -> {
            settledRewards.add(m.id());
            releaseRewardReservation(m.id(), "tdm-tie");
        });
        showFinishedTdm(s, runtime, null, Earned.NOTHING);
        tie(s, s.match().map(Match::id).orElse(""), "tdm-tie");
        schedule(s, MATCH_END_TICKS, () -> endMatch(s));
    }

    private void finishTdm(RoomSession s, Team winner) {
        TdmRuntime runtime = tdmRuntimes.remove(s.id());
        if (runtime == null) return;
        Map<UUID, Long> stakes = s.match().map(m -> settleStakes(s, m.id(), winner)).orElse(Map.of());
        showFinishedTdm(s, runtime, winner, new Earned(settleTdmRewards(s, runtime.match(), winner), stakes));
        schedule(s, MATCH_END_TICKS, () -> endMatch(s));
    }

    /** The last score stays at the top until everybody leaves the field. */
    private void showFinishedTdm(RoomSession s, TdmRuntime runtime, Team winner, Earned earned) {
        tdmRespawns.cancelRoom(s.id());
        cancelPhase(s);
        roundDeadlines.remove(s.id());
        freezeDeadlines.remove(s.id());
        tdmFinished.put(s.id(), runtime);
        s.setState(RoomState.ROUND_END);
        publishSnapshot(s, RoundPhase.ENDED);
        startMatchHudTask(s);
        announceMatchResult(s, winner, runtime.match().tScore(), runtime.match().ctScore(), 1L, MATCH_END_TICKS, earned);
    }

    // ── Round phases ──────────────────────────────────────────────────────────

    /** Starts a new round in FREEZE phase; schedules transition to LIVE. */
    private void runFreeze(RoomSession s) {
        Match match = s.match().orElse(null);
        if (match == null || match.state() == MatchState.FINISHED
                          || match.state() == MatchState.CANCELLED) {
            endMatch(s); return;
        }
        s.setDecided(false); // a pause may have taken the round back that would have ended the match
        boolean needsCapture = needsFieldCapture(s);
        log.info("[Arena] runFreeze room=" + s.id()
                + " state=" + s.state()
                + " fieldReady=" + s.initialFieldReady()
                + " needsCapture=" + needsCapture
                + " round=" + match.currentRound().map(r -> r.number() + "/" + r.phase()).orElse("none"));
        if (!s.initialFieldReady() && FieldCapturePolicy.blockForInitialCapture(s.state(), needsCapture)) {
            captureParticipants(s, match.id()).whenComplete((entered, error) ->
                    plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
                        if (FieldCapturePolicy.abortStart(s.state(), Boolean.TRUE.equals(entered), error, s.initialFieldReady())) {
                            abortStartForInventory(s, match, "participant inventory capture failed");
                            return;
                        }
                        if (s.state() != RoomState.STARTING) {
                            log.warning("[Arena] Capture finished after start left STARTING; ignoring for "
                                    + s.id() + " state=" + s.state());
                            return;
                        }
                        markCombatantsEntered(s);
                        continueFreeze(s);
                    }));
            return;
        }
        continueFreeze(s);
    }

    private boolean needsFieldCapture(RoomSession s) {
        if (playerLifecycle == null || s.initialFieldReady()) return false;
        String matchId = s.match().map(Match::id).orElse("");
        return s.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .anyMatch(p -> FieldCapturePolicy.needsEntry(
                        s.hasEnteredField(p.playerId()),
                        playerLifecycle.hasActiveSnapshot(p.playerId()),
                        playerLifecycle.journalBelongsTo(p.playerId(), matchId),
                        playerLifecycle.foreignOwner(p.playerId())));
    }

    private void abortStartForInventory(RoomSession s, Match match, String logReason) {
        if (s.initialFieldReady() || s.state() != RoomState.STARTING) {
            log.severe("[Arena] Refusing inventory abort after the field is live. room="
                    + s.id() + " state=" + s.state() + " fieldReady=" + s.initialFieldReady()
                    + " reason=" + logReason);
            return;
        }
        tdmRuntimes.remove(s.id());
        broadcastRoom(s, "§c[Arena] 背包安全保存失败，比赛已取消，装备已尝试归还。");
        log.warning("[Arena] " + logReason + " for " + (match == null ? s.id() : match.id())
                + "; returning room to lobby");
        if (playerLifecycle != null) playerLifecycle.exitAll(s, ArenaPlayerLifecycleService.ExitReason.START_ABORTED)
                .whenComplete((ignored, error) -> plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
                    // They are all out again, and nobody else would close the room of a player.
                    if (s.state() == RoomState.LOBBY && s.totalParticipants() == 0 && s.ownerId().isPresent()) closeRoom(s.id());
                    else passOwnerOn(s);
                }));
        if (match != null) releaseRewardReservation(match.id(), logReason);
        if (stakeEscrows != null && s.def().stakeAmount() > 0) {
            stakeEscrows.refundAll(s.id(), "start-aborted");
        }
        mapLeases.release(s.id());
        s.setState(RoomState.LOBBY);
    }

    private void markCombatantsEntered(RoomSession s) {
        if (playerLifecycle == null) return;
        s.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .filter(p -> s.hasEnteredField(p.playerId())
                        || playerLifecycle.hasActiveSnapshot(p.playerId())
                        || playerLifecycle.hasPending(p.playerId())
                        || playerLifecycle.foreignOwner(p.playerId()))
                .forEach(p -> enteredField(s, p.playerId()));
    }

    private void claimMatchZones(RoomSession s) {
        if (playerLifecycle == null) return;
        s.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .forEach(p -> playerLifecycle.enterMatchZone(p.playerId()));
    }

    private boolean playerHasC4(Player player) {
        if (player == null || !player.isOnline() || loadout == null) return false;
        for (var item : player.getInventory().getContents()) {
            if (item != null && ArenaItemLifecycleListener.C4_THROWABLE_ID.equals(loadout.giver().readThrowableId(item))) {
                return true;
            }
        }
        return false;
    }

    private void giveC4Now(Player player) {
        if (loadout == null || player == null || !player.isOnline()) return;
        // On his way out he has his own things in his hands, or will have them in a moment.
        if (playerLifecycle != null && playerLifecycle.isTransitioning(player.getUniqueId())) return;
        if (playerHasC4(player)) return;
        var result = loadout.giver().giveThrowable(player, ArenaItemLifecycleListener.C4_THROWABLE_ID, HotbarSlots.C4);
        log.info("[Arena] C4 give " + player.getName() + " result=" + result + " present=" + playerHasC4(player));
    }

    /** Ticks from the start of a round to the kit. */
    private static final long KIT_DELAY = 8L;

    private void scheduleCarrierC4(RoomSession s, UUID carrierId) {
        if (carrierId == null || loadout == null) return;
        Player player = plugin.getServer().getPlayer(carrierId);
        if (player == null || !player.isOnline()) return;
        // The kit of the round comes after KIT_DELAY, empties the inventory and brings the bomb along.
        for (long after : new long[] {1L, 6L, 12L, 32L}) {
            player.getScheduler().runDelayed(plugin, task -> {
                if (!player.isOnline() || !s.contains(carrierId)) return;
                if (s.participant(carrierId).map(p -> p.team() != Team.T || p.disconnected()).orElse(true)) return;
                if (bombRuntime != null && !bombRuntime.isCarrier(s, carrierId)) return; // dropped or passed on
                if (s.isClosing() || playerHasC4(player)) return;
                if (after == 32L) log.warning("[Arena] C4 still missing on " + player.getName());
                giveC4Now(player);
            }, null, KIT_DELAY + after);
        }
    }

    /** The carrier goes or dies and has no C4 on him, because it comes with the kit: another T gets it. From any thread. */
    public void passC4On(RoomSession s, UUID carrier) {
        // Without a place it lies nowhere, and nobody is told of it.
        if (bombRuntime == null || !bombRuntime.onCarrierDrop(s, carrier)) return;
        plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> giveMissingC4(s, carrier));
    }

    /**
     * When the round has a C4 that nobody carries and that lies nowhere, or none yet because no T was there, a T who plays
     * gets it. With nobody there it waits for whoever comes back. On the global thread.
     *
     * @param not somebody who is on his way out, or null
     */
    public void giveMissingC4(RoomSession s, UUID not) {
        Round round = s.match().flatMap(Match::currentRound).orElse(null);
        if (bombRuntime == null || round == null || s.state() != RoomState.LIVE
                || s.def().gameMode() != RoomDefinition.GameMode.DEFUSAL || inWarmup(s) || !bombRuntime.isMissing(s)) return;
        java.util.List<UUID> there = s.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() == Team.T && !p.playerId().equals(not) && s.isAlive(round.id(), p.playerId()))
                .map(RoomSession.Participant::playerId)
                .filter(id -> plugin.getServer().getPlayer(id) != null)
                .toList();
        java.util.List<UUID> onTheField = there.stream().filter(s::hasEnteredField).toList();
        UUID next = C4CarrierPolicy.pick(onTheField.isEmpty() ? there : onTheField, java.util.concurrent.ThreadLocalRandom.current());
        if (next == null || !bombRuntime.assign(s, next)) return;
        log.info("[Arena] C4 passed on, room=" + s.id() + " player=" + playerName(next));
        // Whoever is not on the field yet gets it together with his kit.
        if (s.hasEnteredField(next)) scheduleCarrierC4(s, next);
    }

    private void continueFreeze(RoomSession s) {
        Match match = s.match().orElse(null);
        if (match == null || match.state() == MatchState.FINISHED
                          || match.state() == MatchState.CANCELLED) {
            endMatch(s); return;
        }
        if (!match.canStartNextRound()) {
            log.warning("[Arena] Skip next freeze for room " + s.id()
                    + "; current round is still "
                    + match.currentRound().map(r -> r.phase().name()).orElse("missing"));
            return;
        }
        Team abandoned = s.abandonedTeam().orElse(null);
        if (abandoned != null) {
            Team side = match.sideForStableTeam(abandoned);
            match.forfeit(abandoned);
            broadcastRoom(s, "§e[Arena] " + teamColor(side) + teamName(side) + " §e已全部离开，比赛判负。");
            announceMatchResult(s, match.winner().map(match::sideForStableTeam).orElse(null),
                    match.sideScore(Team.T), match.sideScore(Team.CT), 1L, 0L, settleRewards(s));
            endMatch(s);
            return;
        }
        // Later on everybody enters by enterField: an inventory that is saved does not mean that he was on the field.
        if (!s.initialFieldReady()) markCombatantsEntered(s);
        s.markInitialFieldReady();
        if (beginWarmup(s, match)) return;

        if (bombRuntime != null) bombRuntime.clearRound(s, "next-freeze");

        // Determine last round winner BEFORE creating the new round
        var lastRound = match.currentRound().orElse(null);
        Team lastWinner = lastRound == null ? null : lastRound.winner().orElse(null);
        var lastReason = lastRound == null ? null : lastRound.endReason().orElse(null);
        boolean lastBombPlanted = lastRound != null && lastRound.bomb()
                .map(cn.yaoguang.csgoarena.domain.BombObjective::countsAsPlantedForEconomy).orElse(false);

        String roundId = "round-" + seq.incrementAndGet();
        Round round = match.startNextRound(roundId); // round starts in RoundPhase.FREEZE
        plugin.cleanupArenaDrops(s.id()); // last round's ground items must not leak in
        java.util.Set<UUID> survivors = s.snapshotAlive();
        s.applyPendingTeams();
        java.util.List<Player> newcomers = newCombatants(s);
        s.beginRoundRoster(roundId);
        // They play this round, but are not on the field before their own inventory is saved.
        newcomers.forEach(player -> s.unmarkFieldEntered(player.getUniqueId()));
        s.stats().beginRound();

        HalfStart halfStart = match.beginHalfIfDue();
        if (halfStart == HalfStart.SWAP_SIDES) {
            s.swapAllTeams();
            broadcastTitle(s, "§e换边！", "§7双方互换，金钱与装备重置", 10, 60, 20);
        } else if (halfStart == HalfStart.KEEP_SIDES) {
            broadcastTitle(s, "§e加时赛！", "§7先赢 4 回合获胜，金钱与装备已重置", 10, 60, 20);
        }
        UUID c4CarrierId = null;
        if (s.def().gameMode() == RoomDefinition.GameMode.DEFUSAL && bombRuntime != null) {
            java.util.List<UUID> onlineT = s.participants().values().stream()
                    .filter(p -> !p.disconnected() && p.team() == Team.T)
                    .map(RoomSession.Participant::playerId)
                    .filter(id -> {
                        Player pl = plugin.getServer().getPlayer(id);
                        return pl != null && pl.isOnline();
                    })
                    .toList();
            // Rather somebody whose inventory is already saved: he is sure to play.
            java.util.List<UUID> onTheField = onlineT.stream().filter(s::hasEnteredField).toList();
            c4CarrierId = C4CarrierPolicy.pick(onTheField.isEmpty() ? onlineT : onTheField,
                    java.util.concurrent.ThreadLocalRandom.current());
            if (c4CarrierId != null) {
                bombRuntime.assign(s, c4CarrierId);
                Player carrier = plugin.getServer().getPlayer(c4CarrierId);
                log.info("[Arena] C4 carrier room=" + s.id() + " player="
                        + (carrier == null ? c4CarrierId : carrier.getName())
                        + " onlineT=" + onlineT.size());
            } else {
                log.warning("[Arena] No online T to receive C4 in room " + s.id());
            }
        }
        if (buyService != null) buyService.beginRound(s.id(), roundId);
        // ── 出生点传送 ────────────────────────────────────────────────────────
        teleportToSpawns(s, round.number());
        applyTeamModels(s);

        // ── Economy: half reset wipes wallets; otherwise pay win/loss bonus ─
        MatchEconomy economy = s.matchEconomy();
        if (economy != null) {
            if (halfStart.resets()) {
                economy.resetForHalf(s, match.phase() == MatchPhase.OVERTIME
                        ? match.rules().value(RoomRule.OVERTIME_MONEY)
                        : economy.config().startMoneyFirstRound());
            } else {
                economy.distributeRoundStart(s, lastWinner, lastReason, lastBombPlanted, s.roundSurvivors());
                if (lastWinner != null) forEachOnline(s, (player, participant) -> {
                    int bonus = economy.shorthandedBonus(participant.team());
                    if (bonus > 0) player.sendMessage("§a[Arena] 你的队伍少人，每人多得 $" + bonus + "。");
                });
            }
        }

        // ── Loadout: swap wipes guns; else survivors keep, dead get pistol ──
        if (loadout != null) {
            UUID carrierId = c4CarrierId;
            s.participants().forEach((uuid, p) -> {
                if (p.disconnected() || p.team() == Team.SPECTATOR) return;
                Player pl = plugin.getServer().getPlayer(uuid);
                if (pl == null || newcomers.contains(pl)) return;
                boolean keep = !halfStart.resets() && round.number() > 1
                        && RoundLoadoutPolicy.keepEquipment(survivors.contains(uuid));
                pl.getScheduler().runDelayed(plugin, task -> {
                    // Whoever has left since then has his own things back: a kit would wipe them.
                    Team team = s.playingSide(uuid);
                    if (!pl.isOnline() || team == Team.SPECTATOR) return;
                    if (keep) loadout.keepLoadoutNow(pl, team, match.rules());
                    else loadout.resetLoadoutNow(pl, team, match.rules());
                    s.equipped(roundId, uuid);
                    if (uuid.equals(carrierId)) giveC4Now(pl);
                }, null, KIT_DELAY);
            });
            if (newcomers.stream().noneMatch(player -> player.getUniqueId().equals(carrierId))) {
                scheduleCarrierC4(s, carrierId);
            }
        }
        // Now that everybody is on the side of this round. They get their kit when their own inventory is safe.
        newcomers.forEach(player -> enterField(s, player, () -> spawnOnOwnSide(s, player)));
        if (matchHealth != null) matchHealth.resetRoundHealth(s);
        setFreezeLock(s, true);

        s.setState(RoomState.LIVE);
        hideOtherHuds(s);
        freezeDeadlines.put(s.id(), System.nanoTime() + match.rules().freezeTicks() * 50_000_000L);
        publishSnapshot(s, RoundPhase.FREEZE);
        pushClientSnapshots(s, "buy", "");
        plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> {
            if (s.state() == RoomState.LIVE) pushClientSnapshots(s, "buy", "");
        }, 15L);
        startMatchHudTask(s);
        int freezeSecs = match.rules().freezeTicks() / 20;
        broadcastTitle(s, "§f第 §e" + round.number() + " §f回合",
                (match.endsIfWonBy(Team.T) || match.endsIfWonBy(Team.CT) ? "§6赛点 §7· " : match.lastRoundBeforeSwap() ? "§6半场最后一回合 §7· " : "")
                        + "§7购买装备阶段 — " + freezeSecs + "s", 10, 40, 20);

        schedule(s, match.rules().freezeTicks(), () -> {
            if (inFreeze(s, roundId)) runLive(s, roundId);
        });
        s.calls().timeouts(match.rules()).overtime(match.phase() == MatchPhase.OVERTIME ? match.overtimeIndex() : 0);
        beginTimeout(s);
    }

    private static boolean inFreeze(RoomSession s, String roundId) {
        return s.state() == RoomState.LIVE && s.match().flatMap(Match::currentRound)
                .filter(r -> r.id().equals(roundId) && r.phase() == RoundPhase.FREEZE).isPresent();
    }

    // ── Timeouts and votes ────────────────────────────────────────────────────

    /** In the freeze time: what is left of a timeout that an admin has stopped, or the one that waits. */
    private void beginTimeout(RoomSession s) {
        Match match = s.match().orElse(null);
        Round round = match == null ? null : match.currentRound().orElse(null);
        Long until = freezeDeadlines.get(s.id());
        if (round == null || until == null || match.warmup() || s.calls().now() != MatchCalls.Break.NONE || !inFreeze(s, round.id())) return;
        TeamTimeouts timeouts = s.calls().timeouts(match.rules());
        long nanos = s.calls().restNanos();
        Team stable = s.calls().timeoutOf();
        if (nanos <= 0L) {
            stable = timeouts.begin();
            if (stable == null) return;
            nanos = match.rules().value(RoomRule.TIMEOUT_TIME) * 1_000_000_000L;
        }
        s.calls().beginTimeout(stable, nanos);
        // The clock goes on to show when the round begins.
        long deadline = Math.max(until, System.nanoTime()) + nanos;
        freezeDeadlines.put(s.id(), deadline);
        schedule(s, Math.max(1L, (deadline - System.nanoTime()) / 50_000_000L), () -> {
            if (inFreeze(s, round.id())) runLive(s, round.id());
        });
        Team side = match.sideForStableTeam(stable);
        broadcastRoom(s, "§e[Arena] " + teamColor(side) + teamName(side) + " §e暂停 " + s.calls().secondsLeft() + " 秒，还剩 " + timeouts.left(stable) + " 次。");
        broadcastMatchHud(s);
    }

    /** Twice a second while the match shows its HUD. */
    private void reviewCalls(RoomSession s) {
        if (s.calls().now() == MatchCalls.Break.TIMEOUT && s.calls().nanosLeft() <= 0L) {
            s.calls().end();
            beginTimeout(s);
        }
        for (Team stable : new Team[]{Team.T, Team.CT}) {
            TeamVote vote = s.calls().vote(stable);
            if (vote == null) continue;
            // Nobody votes about somebody who has gone already.
            if (vote.target() != null && s.participant(vote.target()).filter(p -> !p.disconnected() && p.rewardState().team() == stable).isEmpty()) {
                s.calls().close(stable, TeamVote.Result.OPEN, System.nanoTime());
                continue;
            }
            vote.keep(votersOf(s, stable));
            settleVote(s, stable, vote);
        }
    }

    /** Who of this team is there. Also a dead player votes, and nobody who only watches (sv_vote_allow_spectators false). */
    private static List<UUID> votersOf(RoomSession s, Team stable) {
        return s.participants().values().stream().filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR && p.rewardState().team() == stable)
                .map(RoomSession.Participant::playerId).toList();
    }

    /** @return why it is not possible, or null when the team is asked now */
    public String callVote(RoomSession s, UUID caller, TeamVote.Issue issue) { return callVote(s, caller, issue, null); }

    /** Asks the own team to put this team mate out. @return why it is not possible, or null when the team is asked now */
    public String callKick(RoomSession s, UUID caller, UUID target) { return callVote(s, caller, TeamVote.Issue.KICK, target); }

    private String callVote(RoomSession s, UUID caller, TeamVote.Issue issue, UUID target) {
        Match match = s.match().orElse(null);
        Team stable = s.participant(caller).filter(p -> p.team() != Team.SPECTATOR).map(p -> p.rewardState().team()).orElse(null);
        if (match == null || stable == null || s.def().gameMode() != RoomDefinition.GameMode.DEFUSAL) return "你不在比赛里";
        if (match.warmup()) return "热身时不能投票";
        if (match.state() != MatchState.RUNNING || s.decided() || s.isPaused()) return "现在不能投票";
        String no = switch (issue) {
            case TIMEOUT -> timeoutRefusal(s, match, stable);
            case SURRENDER -> surrenderRefusal(s, match, stable);
            case KICK -> {
                String never = kickRefusal(s, match, stable);
                yield never != null ? never : target == null || target.equals(caller) || !votersOf(s, stable).contains(target) ? "只能请自己的队友离开" : null;
            }
        };
        if (no != null) return no;
        if (s.calls().vote(stable) != null) return "你的队伍正在投票";
        long now = System.nanoTime();
        int wait = s.calls().waits(stable, caller, issue, now);
        if (wait > 0) return "请等 " + wait + " 秒再发起";
        TeamVote vote = s.calls().open(stable, new TeamVote(issue, caller, target, votersOf(s, stable), now), now);
        if (vote.result(now) == TeamVote.Result.OPEN) {
            var ask = net.kyori.adventure.text.Component.text("[Arena] " + playerName(caller) + " " + issueName(vote) + "：", net.kyori.adventure.text.format.NamedTextColor.YELLOW)
                    .append(net.kyori.adventure.text.Component.text("[同意]", net.kyori.adventure.text.format.NamedTextColor.GREEN)
                            .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/csgo vote yes")))
                    .append(net.kyori.adventure.text.Component.text(" [反对]", net.kyori.adventure.text.format.NamedTextColor.RED)
                            .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/csgo vote no")));
            tellTeam(s, stable, player -> {
                if (!player.getUniqueId().equals(caller) && !player.getUniqueId().equals(target)) player.sendMessage(ask);
            });
        }
        settleVote(s, stable, vote);
        broadcastMatchHud(s);
        return null;
    }

    /** @return why it does not count, or null */
    public String castVote(RoomSession s, UUID voter, boolean yes) {
        Team stable = s.participant(voter).map(p -> p.rewardState().team()).orElse(null);
        TeamVote vote = stable == null ? null : s.calls().vote(stable);
        if (vote == null) return "现在没有投票";
        if (!vote.cast(voter, yes)) return "你已经投过票了";
        settleVote(s, stable, vote);
        broadcastMatchHud(s);
        return null;
    }

    /** With fewer in the team there is no vote about one of them. */
    private static final int KICK_TEAM = 3;

    private void settleVote(RoomSession s, Team stable, TeamVote vote) {
        long now = System.nanoTime();
        TeamVote.Result result = vote.result(now);
        if (result == TeamVote.Result.OPEN) return;
        s.calls().close(stable, result, now);
        if (result == TeamVote.Result.FAILED) {
            tellTeam(s, stable, player -> {
                if (!player.getUniqueId().equals(vote.target())) player.sendMessage("§7[Arena] 投票没有通过：" + issueName(vote) + "。");
            });
            return;
        }
        Match match = s.match().orElse(null);
        if (match == null || match.state() != MatchState.RUNNING) return;
        switch (vote.issue()) {
            case TIMEOUT -> {
                if (!s.calls().timeouts(match.rules()).call(stable)) {
                    tellTeam(s, stable, player -> player.sendMessage("§7[Arena] 已经有一次暂停在等，这次没有算。"));
                    return;
                }
                Team side = match.sideForStableTeam(stable);
                boolean freezes = s.calls().now() == MatchCalls.Break.NONE && freezeDeadlines.containsKey(s.id());
                if (freezes) beginTimeout(s);
                else broadcastRoom(s, "§e[Arena] " + teamColor(side) + teamName(side) + " §e请求暂停，下一个准备时间生效。");
            }
            case SURRENDER -> {
                if (!s.decided()) forfeitNow(s, match, stable, "投降，比赛结束。");
            }
            case KICK -> {
                Player target = plugin.getServer().getPlayer(vote.target());
                if (target == null || s.decided()) return;
                log.info("[Arena] " + target.getName() + " leaves room " + s.id() + ": voted out, called by " + playerName(vote.caller()));
                putOut(s, target, "被队友投票请出比赛");
            }
        }
    }

    private String issueName(TeamVote vote) {
        return switch (vote.issue()) {
            case TIMEOUT -> "请求暂停";
            case SURRENDER -> "想投降";
            case KICK -> "想请 " + playerName(vote.target()) + " 离开比赛";
        };
    }

    private static String timeoutRefusal(RoomSession s, Match match, Team stable) {
        TeamTimeouts timeouts = s.calls().timeouts(match.rules());
        if (match.rules().value(RoomRule.TIMEOUTS) == 0) return "这个房间不能暂停";
        if (timeouts.left(stable) <= 0) return "你的队伍没有暂停次数了";
        return timeouts.called() == null ? null : "已经有一个暂停在等";
    }

    /** As in CS2: only a team that somebody has left may give up. */
    private static String surrenderRefusal(RoomSession s, Match match, Team stable) {
        if (!match.rules().on(RoomRule.SURRENDER)) return "这个房间不能投降";
        return s.missesSomebody(stable) ? null : "有队友离开比赛后才能投降";
    }

    /** Not where money is at stake: whoever is put out loses it. Two players cannot put each other out. */
    private static String kickRefusal(RoomSession s, Match match, Team stable) {
        if (s.def().stakeAmount() > 0) return "押注的房间不能投票踢人";
        if (!match.rules().on(RoomRule.VOTE_KICK)) return "这个房间不能投票踢人";
        return votersOf(s, stable).size() < KICK_TEAM ? "队伍里至少有 " + KICK_TEAM + " 个人才能投票踢人" : null;
    }

    /** Settled as a match that this team has lost: nobody gets out cheaper, and nobody pays more. */
    /** The match ends here, whatever round it is in, and the other team has won it. */
    private void forfeitNow(RoomSession s, Match match, Team stable, String what) {
        cancelPhase(s);
        roundDeadlines.remove(s.id());
        freezeDeadlines.remove(s.id());
        pendingHudWinner.remove(s.id());
        s.calls().end();
        match.currentRound().ifPresent(Round::abort);
        if (bombRuntime != null) bombRuntime.clearRound(s, "forfeit");
        if (buyService != null) buyService.clearBuyWindow(s.id());
        setFreezeLock(s, false);
        Team side = match.sideForStableTeam(stable);
        match.forfeit(stable);
        s.setState(RoomState.ROUND_END);
        publishSnapshot(s, RoundPhase.ENDED);
        broadcastMatchHud(s);
        broadcastRoom(s, "§e[Arena] " + teamColor(side) + teamName(side) + " §e" + what);
        log.info("[Arena] " + side + " forfeits in room " + s.id());
        announceMatchResult(s, match.winner().map(match::sideForStableTeam).orElse(null),
                match.sideScore(Team.T), match.sideScore(Team.CT), 1L, RoundEndTiming.MATCH_END_TICKS, settleRewards(s));
        schedule(s, 1L + RoundEndTiming.MATCH_END_TICKS, () -> endMatch(s));
    }

    private void tellTeam(RoomSession s, Team stable, java.util.function.Consumer<Player> what) {
        forEachOnline(s, (player, participant) -> {
            if (participant.team() != Team.SPECTATOR && participant.rewardState().team() == stable) what.accept(player);
        });
    }

    private void hideOtherHuds(RoomSession s) {
        if (plugin.getOverlayHud() == null && plugin.getNametags() == null) return;
        s.participants().forEach((id, participant) -> {
            if (participant.disconnected()) return;
            Player player = plugin.getServer().getPlayer(id);
            if (player == null || !player.isOnline()) return;
            player.getScheduler().run(plugin, task -> {
                if (plugin.getOverlayHud() != null) plugin.getOverlayHud().hide(player);
                if (plugin.getNametags() != null) plugin.getNametags().hide(player);
            }, null);
        });
    }

    // ── Warm-up ───────────────────────────────────────────────────────────────

    public static boolean inWarmup(RoomSession s) { return s.match().map(Match::warmup).orElse(false); }

    /** @return false when the match begins with its first round at once */
    private boolean beginWarmup(RoomSession s, Match match) {
        int seconds = match.rules().value(RoomRule.WARMUP);
        if (seconds <= 0 || s.calls().warmedUp() || match.currentRound().isPresent()) return false;
        s.calls().begin(MatchCalls.Break.WARMUP, seconds * 1_000_000_000L);
        String roundId = "warmup-" + seq.incrementAndGet();
        match.startWarmup(roundId);
        plugin.cleanupArenaDrops(s.id());
        s.applyPendingTeams();
        java.util.List<Player> newcomers = newCombatants(s);
        s.beginRoundRoster(roundId);
        newcomers.forEach(player -> s.unmarkFieldEntered(player.getUniqueId()));
        MatchEconomy economy = s.matchEconomy();
        if (economy != null) economy.resetForHalf(s, economy.maxBalance());
        if (buyService != null) {
            buyService.beginRound(s.id(), roundId);
            buyService.startLiveBuyWindow(s.id(), seconds);
        }
        teleportToSpawns(s, 1);
        applyTeamModels(s);
        if (loadout != null) s.participants().keySet().forEach(id -> {
            Player player = plugin.getServer().getPlayer(id);
            if (player == null || newcomers.contains(player)) return;
            player.getScheduler().runDelayed(plugin, task -> {
                Team team = s.playingSide(id);
                if (!player.isOnline() || team == Team.SPECTATOR || !inWarmup(s)) return;
                loadout.resetLoadoutNow(player, team, match.rules());
                s.equipped(roundId, id);
            }, null, 8L);
        });
        newcomers.forEach(player -> enterField(s, player, () -> spawnOnOwnSide(s, player)));
        if (matchHealth != null) matchHealth.resetRoundHealth(s);
        setFreezeLock(s, false);
        s.setState(RoomState.LIVE);
        hideOtherHuds(s);
        roundDeadlines.put(s.id(), System.nanoTime() + s.calls().nanosLeft());
        publishSnapshot(s, RoundPhase.LIVE);
        pushClientSnapshots(s, "buy", "");
        plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> {
            if (inWarmup(s)) pushClientSnapshots(s, "buy", "");
        }, 15L);
        startMatchHudTask(s);
        broadcastTitle(s, "§e热身", "§7阵亡后马上重生，不计分", 10, 60, 20);
        schedule(s, seconds * 20L, () -> endWarmup(s));
        startBoundaryTask(s);
        return true;
    }

    private void endWarmup(RoomSession s) {
        Match match = s.match().orElse(null);
        if (match == null || !match.warmup()) return;
        forgetWarmup(s, match);
        s.setState(RoomState.ROUND_END);
        runFreeze(s);
    }

    private void forgetWarmup(RoomSession s, Match match) {
        match.endWarmup();
        s.calls().end();
        s.forgetStats();
        roundDeadlines.remove(s.id());
        if (buyService != null) buyService.clearBuyWindow(s.id());
        if (s.matchEconomy() != null) s.setMatchEconomy(new MatchEconomy(s.matchEconomy().config()));
    }

    /** sv_warmup_to_freezetime_delay: the host has seen enough, the others get ready. @return false without a warm-up */
    public boolean cutWarmup(RoomSession s) {
        if (!inWarmup(s)) return false;
        long left = Math.min(WARMUP_END_TICKS * 50_000_000L, s.calls().nanosLeft());
        s.calls().begin(MatchCalls.Break.WARMUP, left);
        roundDeadlines.put(s.id(), System.nanoTime() + left);
        schedule(s, Math.max(1L, left / 50_000_000L), () -> endWarmup(s));
        startBoundaryTask(s);
        broadcastMatchHud(s);
        broadcastRoom(s, "§e[Arena] 热身提前结束，比赛马上开始。");
        return true;
    }

    /** For somebody who has died in the warm-up, or comes back to it. */
    public void respawnInWarmup(RoomSession s, Player player) {
        UUID id = player.getUniqueId();
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            if (player.isDead()) plugin.getRespawnPlace().respawn(player, spawnLocation(s, player));
            // Folia puts the player into the world again a little later.
            player.getScheduler().run(plugin, there -> {
                plugin.getRespawnPlace().back(player);
                Team team = s.playingSide(id);
                if (!player.isOnline() || team == Team.SPECTATOR) return;
                if (!inWarmup(s)) {
                    // The warm-up has ended between the death and now.
                    if (s.match().flatMap(Match::currentRound).filter(round -> round.phase() == RoundPhase.FREEZE).isPresent()) {
                        player.setGameMode(org.bukkit.GameMode.ADVENTURE);
                        joinFreeze(s, player);
                    }
                    return;
                }
                if (s.matchEconomy() != null) s.matchEconomy().add(id, s.matchEconomy().maxBalance());
                if (buyService != null) buyService.newLife(s.id(), id);
                player.setGameMode(org.bukkit.GameMode.ADVENTURE);
                ArenaBodyScale.resetRound(player);
                spawnWithDefaultKit(s, player, team);
                player.setInvulnerable(true);
                // Once the first round is being prepared, the lock of the freeze time decides.
                player.getScheduler().runDelayed(plugin, later -> {
                    if (player.isOnline() && inWarmup(s)) player.setInvulnerable(false);
                }, null, WARMUP_IMMUNITY_TICKS);
                var client = plugin.getArenaClientPort();
                if (client != null) client.sendSnapshot(player, "buy", "");
            }, null);
        }, null);
    }

    /** Transitions round to LIVE and schedules the time-limit expiry. */
    private void runLive(RoomSession s, String roundId) {
        s.match().flatMap(Match::currentRound).ifPresent(r -> {
            if (r.id().equals(roundId) && r.phase() == RoundPhase.FREEZE) {
                r.startLive();
                s.teamDamage().roundBegins(System.nanoTime());
                long roundTicks = s.match().map(m -> (long) m.rules().roundTicks()).orElse(115 * 20L);
                roundDeadlines.put(s.id(), System.nanoTime() + roundTicks * 50_000_000L);
            }
        });
        freezeDeadlines.remove(s.id());
        s.calls().end();
        setFreezeLock(s, false);
        publishSnapshot(s, RoundPhase.LIVE);
        if (buyService != null && s.def().gameMode() == RoomDefinition.GameMode.DEFUSAL) {
            int buySeconds = s.def().rules().value(RoomRule.BUY_TIME);
            buyService.startLiveBuyWindow(s.id(), buySeconds);
            plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> {
                boolean stillLive = s.state() == RoomState.LIVE
                        && s.match().flatMap(Match::currentRound)
                        .filter(r -> r.id().equals(roundId) && r.phase() == RoundPhase.LIVE)
                        .isPresent();
                // Not the window of a later round.
                if (!stillLive) return;
                if (buyService != null) buyService.clearBuyWindow(s.id());
                pushClientSnapshots(s, "buy", "");
            }, Math.max(1L, buySeconds * 20L));
        }
        pushClientSnapshots(s, "buy", "");
        broadcastActionBar(s, "§a▶ 战斗开始！");
        if (plugin.getBuyMenuGui() != null) plugin.getBuyMenuGui().closeForRoom(s);
        if (loadout != null) {
            s.participants().forEach((uuid, p) -> {
                if (p.disconnected()) return;
                Player pl = plugin.getServer().getPlayer(uuid);
                if (pl != null) loadout.removeShopOpener(pl);
            });
        }
        long roundTicks = s.match().map(m -> (long) m.rules().roundTicks()).orElse(115 * 20L);
        schedule(s, roundTicks, () -> {
            s.match().flatMap(Match::currentRound).ifPresent(r -> {
                if (r.id().equals(roundId) && r.phase() == RoundPhase.LIVE) {
                    if (s.isCombatLinger()) return; // the bomb already decided this round
                    boolean planted = r.bomb().map(BombObjective::isPlanted).orElse(false);
                    if (planted) return;
                    r.end(Team.CT, RoundEndReason.TIME_EXPIRED);
                    finishRound(s);
                }
            });
        });
        // After schedule(): it cancels every repeating task of the phase before.
        startBoundaryTask(s);
        startRoundEvalTask(s, roundId);
        plugin.getIdleWatch().roundLive(s.snapshotAlive());
        plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> dropC4OfIdle(s, roundId), IDLE_C4_TICKS);
    }

    /** sv_spawn_afk_bomb_drop_time: somebody else has to be able to take the C4 when its carrier is not at the keyboard. */
    private void dropC4OfIdle(RoomSession s, String roundId) {
        Round round = s.match().flatMap(Match::currentRound).orElse(null);
        if (bombRuntime == null || plugin.getItemLifecycle() == null || s.state() != RoomState.LIVE
                || round == null || !round.id().equals(roundId) || round.phase() != RoundPhase.LIVE) return;
        s.participants().keySet().stream().filter(id -> bombRuntime.isCarrier(s, id) && plugin.getIdleWatch().idle(id)).findFirst().ifPresent(id -> {
            Player carrier = plugin.getServer().getPlayer(id);
            if (carrier == null) return;
            carrier.getScheduler().run(plugin, task -> {
                if (!plugin.getIdleWatch().idle(id) || !plugin.getItemLifecycle().dropOfIdle(carrier, s)) return;
                log.info("[Arena] " + carrier.getName() + " has not moved in this round and drops the C4, room=" + s.id());
                // Only their own side may know that the C4 lies there.
                forEachOnline(s, (player, participant) -> {
                    if (participant.team() == Team.T) player.sendMessage("§e[Arena] " + carrier.getName() + " 一直没动，C4 掉在他脚边了。");
                });
            }, null);
        });
    }

    /** On the thread of the victim. Whoever hurts their own team too much is warned and then taken out of the match. */
    public void hurtTeamMate(RoomSession s, Player attacker, double health) {
        if (s.def().gameMode() != RoomDefinition.GameMode.DEFUSAL || !s.def().rules().on(RoomRule.TEAM_DAMAGE_KICK) || inWarmup(s) || s.decided()) return;
        switch (s.teamDamage().add(attacker.getUniqueId(), health, System.nanoTime())) {
            case FINE -> { }
            case WARN -> attacker.sendMessage("§c[Arena] 你打伤队友太多了，再这样会被请出比赛。");
            case OUT -> plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
                log.info("[Arena] " + attacker.getName() + " leaves room " + s.id() + ": hurt their own team");
                putOut(s, attacker, "因为伤害队友被请出比赛");
            });
        }
    }

    /** As if they had left themselves, with the same result for a stake, and they cannot come back at once. */
    private void putOut(RoomSession s, Player player, String why) {
        if (!s.contains(player.getUniqueId())) return;
        s.keepOut(player.getUniqueId());
        broadcastRoom(s, "§e[Arena] " + player.getName() + " " + why + "。");
        plugin.getArenaListener().leaveRoom(player);
    }

    /** Takes out of the match who did nothing for as many rounds as the room allows, in the same way as if they left. */
    private void reviewIdle(RoomSession s) {
        Map<UUID, Integer> rounds = new java.util.HashMap<>();
        s.participants().values().stream().filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .forEach(p -> rounds.put(p.playerId(), plugin.getIdleWatch().roundOver(p.playerId())));
        int limit = s.def().rules().value(RoomRule.IDLE_KICK);
        for (UUID id : IdleWatch.tooLong(rounds, limit)) {
            Player player = plugin.getServer().getPlayer(id);
            if (player == null) continue;
            plugin.getIdleWatch().forget(id);
            log.info("[Arena] " + player.getName() + " leaves room " + s.id() + ": idle for " + limit + " rounds");
            broadcastRoom(s, "§e[Arena] " + player.getName() + " 连续 " + limit + " 回合没有操作，已离开比赛。");
            plugin.getArenaListener().leaveRoom(player);
        }
        if (limit > 1) IdleWatch.tooLong(rounds, limit - 1).stream().filter(id -> rounds.get(id) == limit - 1).forEach(id -> {
            Player player = plugin.getServer().getPlayer(id);
            if (player != null) player.sendMessage("§c[Arena] 你一直没有操作，再这样一回合就会离开比赛。");
        });
    }

    /**
     * C4 exploded: keep LIVE for the combat linger, announce T win now,
     * then {@link #finishRound} after the linger.
     */
    public void onBombExploded(RoomSession s) {
        if (s == null || s.state() != RoomState.LIVE) return;
        Round round = s.match().flatMap(Match::currentRound).orElse(null);
        if (round == null || round.phase() != RoundPhase.LIVE) return;
        s.beginExplodeLinger(); // already set by a real explosion
        ScheduledTask previous = explodeLingerTasks.remove(s.id());
        if (previous != null) previous.cancel();
        pendingHudWinner.put(s.id(), Team.T);
        announceRoundResult(s, Team.T, RoundEndReason.BOMB_EXPLODED);
        announceRoundEnd(s, RoundEndReason.BOMB_EXPLODED);
        if (endsTheMatch(s, Team.T)) wearOwnModels(s);
        broadcastMatchHud(s);
        ScheduledTask task = plugin.getServer().getGlobalRegionScheduler()
                .runDelayed(plugin, ignored -> completeExplodeLinger(s), roundEndTicks(s, RoundEndReason.BOMB_EXPLODED));
        explodeLingerTasks.put(s.id(), task);
    }

    private static boolean endsTheMatch(RoomSession s, Team winner) {
        return s.match().map(match -> match.endsIfWonBy(winner)).orElse(false);
    }

    /** Not before the match is decided: the team model is how players tell friend from enemy. */
    private void wearOwnModels(RoomSession s) {
        if (s.decided()) return;
        s.setDecided(true);
        if (plugin.getYsmTeamModels() != null) plugin.getYsmTeamModels().restoreSession(s);
    }

    private static long roundEndTicks(RoomSession s, RoundEndReason reason) {
        return RoundEndTiming.lingerTicks(reason, false, s.def().rules().value(RoomRule.ROUND_END_TIME));
    }

    private void completeExplodeLinger(RoomSession s) {
        explodeLingerTasks.remove(s.id());
        if (!s.isExplodeLinger() || s.state() != RoomState.LIVE) {
            s.clearExplodeLinger();
            return;
        }
        Round round = s.match().flatMap(Match::currentRound).orElse(null);
        if (round == null || round.phase() != RoundPhase.LIVE) {
            s.clearExplodeLinger();
            return;
        }
        s.clearExplodeLinger();
        round.end(Team.T, RoundEndReason.BOMB_EXPLODED);
        finishRound(s);
    }

    /**
     * C4 defused: keep LIVE for the combat linger, announce CT win now,
     * then {@link #finishRound} after the linger.
     */
    public void onBombDefused(RoomSession s) {
        if (s == null || s.state() != RoomState.LIVE) return;
        Round round = s.match().flatMap(Match::currentRound).orElse(null);
        if (round == null || round.phase() != RoundPhase.LIVE) return;
        s.beginDefuseLinger();
        ScheduledTask previous = explodeLingerTasks.remove(s.id());
        if (previous != null) previous.cancel();
        pendingHudWinner.put(s.id(), Team.CT);
        announceRoundResult(s, Team.CT, RoundEndReason.BOMB_DEFUSED);
        announceRoundEnd(s, RoundEndReason.BOMB_DEFUSED);
        if (endsTheMatch(s, Team.CT)) wearOwnModels(s);
        broadcastMatchHud(s);
        ScheduledTask task = plugin.getServer().getGlobalRegionScheduler()
                .runDelayed(plugin, ignored -> completeDefuseLinger(s), roundEndTicks(s, RoundEndReason.BOMB_DEFUSED));
        explodeLingerTasks.put(s.id(), task);
    }

    private void completeDefuseLinger(RoomSession s) {
        explodeLingerTasks.remove(s.id());
        if (!s.isDefuseLinger() || s.state() != RoomState.LIVE) {
            s.clearDefuseLinger();
            return;
        }
        Round round = s.match().flatMap(Match::currentRound).orElse(null);
        if (round == null || round.phase() != RoundPhase.LIVE) {
            s.clearDefuseLinger();
            return;
        }
        s.clearDefuseLinger();
        round.end(Team.CT, RoundEndReason.BOMB_DEFUSED);
        finishRound(s);
    }

    /**
     * Called when a round's winner has been decided (kill logic, bomb, or timeout).
     * Must be called on the GlobalScheduler thread.
     *
     * <p>Does <em>not</em> restore the pre-match backpack or game mode. Players stay
     * in the CSGO kit until {@link #endMatch} runs {@code exitAll(MATCH_FINISHED)},
     * which applies the captured snapshot (inventory + {@code GameMode}).
     */
    public void finishRound(RoomSession s) {
        Match match = s.match().orElse(null);
        Round round = match == null ? null : match.currentRound().orElse(null);
        if (round == null || round.phase() != RoundPhase.ENDED) return;

        roundDeadlines.remove(s.id());
        s.setState(RoomState.ROUND_END);
        s.captureRoundSurvivors();
        RoundEndReason finishReason = round.endReason().orElse(null);
        boolean planted = round.bomb().map(cn.yaoguang.csgoarena.domain.BombObjective::isPlanted).orElse(false);
        boolean activePlanted = bombRuntime != null && bombRuntime.findActive(s.id()) != null;
        // CT wipe with a live plant keeps the fuse (and beep) through the win title;
        // continueFreeze() still tears it down on next-freeze.
        if (bombRuntime != null && RoundEndBombClearPolicy.clearOnFinish(finishReason, planted, activePlanted)) {
            bombRuntime.clearRound(s, "round-end");
        }
        s.commitRound();

        boolean recorded = match.recordCurrentRound(); // idempotent guard
        pendingHudWinner.remove(s.id());
        if (!recorded) return;
        if (s.matchEconomy() != null) s.matchEconomy().roundPlayed(s.teamCount(Team.T), s.teamCount(Team.CT));
        // Record the round before publishing the result. Otherwise the HUD
        // observes the old 12:12 score and the old regulation denominator
        // during the match point transition.
        publishSnapshot(s, RoundPhase.ENDED);
        broadcastMatchHud(s);

        boolean matchOver = match.state() == MatchState.FINISHED;
        if (!matchOver) reviewIdle(s);
        RoundEndReason reason = finishReason;
        boolean byBomb = reason == RoundEndReason.BOMB_EXPLODED || reason == RoundEndReason.BOMB_DEFUSED;
        // The bomb told its result when it went off or was defused, and the pause after it has run.
        if (!byBomb) {
            announceRoundResult(s, round.winner().orElse(null), reason);
            announceRoundEnd(s, reason);
        }
        // The last round can be read first.
        long lastRound = byBomb ? 1L : RoundEndTiming.ROUND_RESULT_TICKS;
        if (matchOver) {
            announceMatchResult(s, match.winner().map(match::sideForStableTeam).orElse(null),
                    match.sideScore(Team.T), match.sideScore(Team.CT), lastRound, RoundEndTiming.MATCH_END_TICKS, settleRewards(s));
        }

        long linger = matchOver ? lastRound + RoundEndTiming.MATCH_END_TICKS
                : (reason == RoundEndReason.BOMB_EXPLODED
                ? RoundEndTiming.AFTER_EXPLODE_LINGER_FINISH_TICKS
                : reason == RoundEndReason.BOMB_DEFUSED
                ? RoundEndTiming.AFTER_DEFUSE_LINGER_FINISH_TICKS
                : roundEndTicks(s, reason));
        schedule(s, linger, () -> {
            if (matchOver) { endMatch(s); return; }
            if (s.state() == RoomState.ROUND_END) {
                s.activateSpectators();
                if (!beginHalfTime(s, match)) runFreeze(s);
            }
        });
    }

    /** @return false when the next round follows at once */
    private boolean beginHalfTime(RoomSession s, Match match) {
        int seconds = match.rules().value(RoomRule.HALF_BREAK);
        HalfStart next = match.nextHalfStart();
        if (seconds <= 0 || next == HalfStart.NONE || s.abandonedTeam().isPresent()) return false;
        s.calls().begin(next == HalfStart.KEEP_SIDES ? MatchCalls.Break.OVERTIME : MatchCalls.Break.HALF_TIME, seconds * 1_000_000_000L);
        // The equipment is taken away after it, and nobody dies for nothing. The freeze time after it sets this anew.
        forEachOnline(s, (player, participant) -> {
            if (participant.team() != Team.SPECTATOR) player.getScheduler().run(plugin, task -> player.setInvulnerable(true), null);
        });
        broadcastMatchHud(s);
        schedule(s, seconds * 20L, () -> {
            if (s.state() != RoomState.ROUND_END) return;
            s.calls().end();
            runFreeze(s);
        });
        startBoundaryTask(s);
        return true;
    }

    /** Who won the round, why, and who was the best: a panel, and a title for clients without it. */
    private void announceRoundResult(RoomSession s, Team winner, RoundEndReason reason) {
        MatchStats.Mvp mvp = winner == null ? null : s.stats().endRound(
                s.participants().values().stream().filter(p -> p.team() == winner).map(RoomSession.Participant::playerId).toList(),
                reason == RoundEndReason.BOMB_EXPLODED ? RoundResult.Why.PLANTED
                        : reason == RoundEndReason.BOMB_DEFUSED ? RoundResult.Why.DEFUSED : null);
        RoundResult result = new RoundResult(winner, reason, mvp == null ? null
                : new RoundResult.Best(mvp.player(), playerName(mvp.player()), winner, mvp.why(), mvp.count(), mvp.weapon()));
        forEachOnline(s, (player, participant) -> {
            var client = plugin.getArenaClientPort();
            if (client != null && client.sendRoundResult(player, result)) return;
            player.sendTitle(teamColor(winner) + "§l" + teamName(winner) + (winner == null ? "" : " 获胜"), "§7" + reasonName(reason), 10, 40, 20);
            if (mvp != null) player.sendMessage("§6[Arena] §e★ 本回合最佳：" + teamColor(winner) + result.best().name());
        });
    }

    private static String reasonName(RoundEndReason reason) {
        return switch (reason) {
            case BOMB_EXPLODED -> "C4 已爆炸";
            case BOMB_DEFUSED -> "C4 已拆除";
            case TIME_EXPIRED -> "时间到";
            case TEAM_ELIMINATED, CT_ELIMINATED, T_ELIMINATED -> "全歼敌人";
            case FORFEIT, ADMIN -> "";
        };
    }

    /**
     * How the match ended: a panel, and a title for clients without it.
     *
     * @param winner the side that won, null for a draw
     * @param delay  ticks until it shows, so that the last round can be read first
     * @param stay   ticks from then on until everybody leaves the field
     */
    private void announceMatchResult(RoomSession s, Team winner, int tScore, int ctScore, long delay, long stay, Earned earned) {
        wearOwnModels(s);
        Map<UUID, Team> sides = new java.util.HashMap<>();
        s.participants().values().forEach(p -> sides.put(p.playerId(), p.team()));
        int rounds = s.stats().rounds();
        Map<Team, List<MatchHonors.Honor>> rows = new java.util.EnumMap<>(Team.class);
        for (Team viewer : Team.values()) rows.put(viewer, MatchHonors.of(s.stats(), MatchHonors.shownTo(viewer, winner, sides), rounds));
        Runnable tell = () -> sides.forEach((id, side) -> {
            Player player = plugin.getServer().getPlayer(id);
            // Somebody who has left since is in the lobby or in another room.
            if (player == null || !player.isOnline() || s.participant(id).isEmpty()) return;
            List<MatchResult.Honor> honors = rows.get(side).stream().map(h -> {
                Player shown = plugin.getServer().getPlayer(h.player());
                return new MatchResult.Honor(h.player(), playerName(h.player()), sides.get(h.player()), h.title(), h.value(),
                        shown == null || !shown.isOnline() ? MatchResult.OFFLINE : shown.getEntityId());
            }).toList();
            var client = plugin.getArenaClientPort();
            if (client != null && client.sendMatchResult(player, new MatchResult(side, winner, tScore, ctScore, (int) (stay / 20L), honors, rounds > 0,
                    side == Team.SPECTATOR ? null : own(s, id, rounds, earned)))) return;
            player.sendTitle(teamColor(winner) + "§l" + teamName(winner) + (winner == null ? "" : " 获胜"),
                    "§f比赛结束 §9" + ctScore + " §7: §c" + tScore, 10, 80, 20);
        });
        if (stay <= 0L) tell.run(); // they leave the room at once
        else plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> tell.run(), Math.max(1L, delay));
    }

    private static MatchResult.Own own(RoomSession s, UUID playerId, int rounds, Earned earned) {
        MatchStats.Line line = s.stats().line(playerId);
        return new MatchResult.Own(line.kills(), line.deaths(), line.assists(), line.headshots(), MatchHonors.damage(line, rounds),
                earned.reward().getOrDefault(playerId, 0L), earned.stake().getOrDefault(playerId, 0L));
    }

    /** What the match pays: the server's reward, and what was won or lost with the stakes. */
    private record Earned(Map<UUID, Long> reward, Map<UUID, Long> stake) {
        private static final Earned NOTHING = new Earned(Map.of(), Map.of());
    }

    private void forEachOnline(RoomSession s, java.util.function.BiConsumer<Player, RoomSession.Participant> action) {
        s.participants().values().forEach(participant -> {
            Player player = plugin.getServer().getPlayer(participant.playerId());
            if (player != null && player.isOnline()) action.accept(player, participant);
        });
    }

    /** Asked several times a second: for somebody who is offline the server reads his file each time, so the name is kept. */
    private String nameIn(RoomSession s, UUID id) {
        Player online = plugin.getServer().getPlayer(id);
        String name = online != null ? online.getName() : s.names().get(id);
        if (name == null) name = plugin.getServer().getOfflinePlayer(id).getName();
        if (name != null) s.names().put(id, name);
        return name;
    }

    private String playerName(UUID playerId) {
        Player player = plugin.getServer().getPlayer(playerId);
        String name = player != null ? player.getName() : plugin.getServer().getOfflinePlayer(playerId).getName();
        return name == null ? "?" : name;
    }

    // ── Match end ─────────────────────────────────────────────────────────────

    private void endMatch(RoomSession s) {
        setFreezeLock(s, false);
        hideMatchHud(s);
        cancelPhase(s);
        tdmRespawns.cancelRoom(s.id());
        if (bombRuntime != null) bombRuntime.clearRound(s, "match-end");
        combatActions.removeRoom(s.id());
        if (combatContexts != null) combatContexts.removeRoom(s.id());
        plugin.cleanupArenaDrops(s.id());
        if (buyService != null) buyService.endRound(s.id());
        plugin.getIdleWatch().forget(s.participants().keySet());
        plugin.getTabValues().clear(s.id());
        s.setState(RoomState.FINISHED);
        TdmRuntime deathmatch = tdmFinished.remove(s.id());
        s.match().ifPresent(m -> {
            int ctScore = deathmatch == null ? m.sideScore(Team.CT) : deathmatch.match().ctScore();
            int tScore = deathmatch == null ? m.sideScore(Team.T) : deathmatch.match().tScore();
            broadcastRoom(s, "§6[Arena] §f比赛结束！ §9保卫者 " + ctScore + " §7: §c" + tScore + " 潜伏者");
        });

        if (playerLifecycle != null) {
            playerLifecycle.exitAll(s, ArenaPlayerLifecycleService.ExitReason.MATCH_FINISHED)
                    .whenComplete((ignored, error) -> plugin.getServer().getGlobalRegionScheduler().run(plugin, task ->
                            schedule(s, MATCH_END_TICKS, () -> {
                                mapLeases.release(s.id());
                                combatActions.removeRoom(s.id());
                                if (combatContexts != null) combatContexts.removeRoom(s.id());
                                rooms.close(s.id());
                                log.info("[Arena] Room cleaned up after match: " + s.id());
                            })));
        } else {
            schedule(s, MATCH_END_TICKS, () -> {
                mapLeases.release(s.id());
                combatActions.removeRoom(s.id());
                if (combatContexts != null) combatContexts.removeRoom(s.id());
                s.setState(RoomState.CLOSED);
                rooms.close(s.id());
            });
        }
    }

    // ── Economy helpers ───────────────────────────────────────────────────────

    /** Mid-join during a live TDM: capture backpack once and spawn as a combatant. */
    public void admitMidJoin(RoomSession s, Player player) {
        if (s == null || player == null || playerLifecycle == null) return;
        String matchId = s.match().map(Match::id).orElse("");
        playerLifecycle.enter(player, s, matchId).whenComplete((ok, error) ->
                plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
                    if (!Boolean.TRUE.equals(ok)) {
                        refuseEntry(s, player, error);
                        return;
                    }
                    enteredField(s, player.getUniqueId());
                    s.rememberMatchTeams();
                    refreshCombatSnapshot(s);
                    if (s.def().gameMode() == RoomDefinition.GameMode.TEAM_DEATHMATCH) {
                        TdmRuntime runtime = tdmRuntimes.get(s.id());
                        if (runtime != null) joinTdm(s, runtime, player.getUniqueId());
                        respawnTdmPlayer(s, player);
                    }
                }));
    }

    /** Notes in the log who plays with a client that has the old recoil: it is weaker than the CS2 patterns. */
    private void enteredField(RoomSession s, UUID playerId) {
        s.markFieldEntered(playerId);
        Player player = plugin.getServer().getPlayer(playerId);
        var client = plugin.getArenaClientPort();
        if (player == null || client == null || !s.noteClient(playerId, client.hasMatchClient(player))) return;
        log.info("[Arena] " + player.getName() + " plays in room " + s.def().displayName()
                + " with an older TACZ client: no CS2 recoil pattern, bursts or kill feed.");
    }

    private boolean needsFirstEntry(RoomSession s, UUID playerId) {
        return needsFieldSpawn(s, playerId);
    }

    private boolean needsFieldSpawn(RoomSession s, UUID playerId) {
        return playerId != null && FieldCapturePolicy.needsFieldSpawn(s.hasEnteredField(playerId));
    }

    private java.util.List<Player> newCombatants(RoomSession s) {
        if (playerLifecycle == null) return java.util.List.of();
        return s.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() != Team.SPECTATOR)
                .filter(p -> needsFirstEntry(s, p.playerId()))
                .map(p -> plugin.getServer().getPlayer(p.playerId()))
                .filter(player -> player != null && player.isOnline())
                .toList();
    }

    /** Handing in the inventory takes a while: the side counts that the player is on when it is done. */
    private void spawnOnOwnSide(RoomSession s, Player player) {
        Team team = s.playingSide(player.getUniqueId());
        if (team != Team.SPECTATOR) spawnWithDefaultKit(s, player, team);
    }

    /**
     * Runs the action on the player's thread. Somebody who has not been on the field yet
     * hands in the survival inventory first: they must never fight with it.
     */
    private void onceOnTheField(RoomSession s, Player player, Runnable action) {
        if (playerLifecycle == null || !needsFirstEntry(s, player.getUniqueId())) {
            player.getScheduler().run(plugin, task -> action.run(), null);
            return;
        }
        enterField(s, player, action);
    }

    private void enterField(RoomSession s, Player player, Runnable action) {
        playerLifecycle.enter(player, s, s.match().map(Match::id).orElse("")).whenComplete((ok, error) -> {
            if (!Boolean.TRUE.equals(ok)) {
                plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> refuseEntry(s, player, error));
                return;
            }
            // Who is gone by now has not entered: he does it when he comes back.
            player.getScheduler().run(plugin, task -> {
                if (!player.isOnline()) return;
                enteredField(s, player.getUniqueId());
                action.run();
            }, null);
        });
    }

    /** His own inventory could not be saved. He must not fight with it, so he leaves the room with it. */
    private void refuseEntry(RoomSession s, Player player, Throwable error) {
        UUID id = player.getUniqueId();
        if (!player.isOnline() || s.playingSide(id) == Team.SPECTATOR) return;
        log.warning("[Arena] " + player.getName() + " could not enter the field of room " + s.def().displayName()
                + (error == null ? "" : ": " + error));
        s.bench(id);
        passC4On(s, id);
        player.getScheduler().run(plugin, task -> ArenaFreezeListener.apply(player, false), null); // the round he does not play has frozen him already
        player.sendMessage("§c[Arena] 背包保存失败，不能进场，请把异常物品存箱后再加入。你的背包没有动过。");
        broadcastRoom(s, "§7[Arena] " + player.getName() + " 无法进场，已离开房间。");
        playerLifecycle.exit(player, s, ArenaPlayerLifecycleService.ExitReason.ENTRY_FAILED).whenComplete((done, failed) ->
                plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
                    refreshCombatSnapshot(s);
                    evaluateLiveRound(s);
                    if (s.totalParticipants() == 0 && s.ownerId().isPresent()) closeRoom(s.id());
                }));
    }

    /** A player who is back in a team deathmatch fights on at once. */
    public void rejoinTdm(RoomSession s, Player player) {
        onceOnTheField(s, player, () -> {
            ArenaRuntimeProtectionListener.lockPlayer(player);
            respawnTdmPlayer(s, player);
        });
    }

    /** Must run on the player's entity scheduler. */
    private void spawnWithDefaultKit(RoomSession s, Player player, Team team) {
        teleportPlayerToTeamSpawn(s, player);
        ArenaHealthScale.resetRound(player, s.def().rules());
        if (plugin.getYsmTeamModels() != null) plugin.getYsmTeamModels().apply(s, player, team);
        if (loadout != null) loadout.resetLoadoutNow(player, team, s.def().rules());
        s.match().flatMap(Match::currentRound).ifPresent(round -> s.equipped(round.id(), player.getUniqueId()));
        if (bombRuntime != null && bombRuntime.isCarrier(s, player.getUniqueId())) giveC4Now(player);
    }

    /** A player who is back while a round is in freeze time plays that round. */
    public void joinFreeze(RoomSession s, Player player) {
        onceOnTheField(s, player, () -> {
            Team team = s.participant(player.getUniqueId()).map(RoomSession.Participant::team).orElse(Team.SPECTATOR);
            if (!player.isOnline() || team == Team.SPECTATOR) return;
            ArenaRuntimeProtectionListener.lockPlayer(player);
            ArenaBodyScale.resetRound(player);
            player.setCollidable(s.def().rules().collision());
            spawnWithDefaultKit(s, player, team);
            Round round = s.match().flatMap(Match::currentRound).orElse(null);
            ArenaFreezeListener.apply(player, round != null && round.phase() == RoundPhase.FREEZE);
        });
    }

    private java.util.concurrent.CompletableFuture<Boolean> captureParticipants(RoomSession s, String matchId) {
        if (playerLifecycle == null) return java.util.concurrent.CompletableFuture.completedFuture(false);
        java.util.List<java.util.concurrent.CompletableFuture<Boolean>> captures = new java.util.ArrayList<>();
        s.participants().forEach((uuid, participant) -> {
            if (participant.disconnected() || participant.team() == Team.SPECTATOR) return;
            Player player = plugin.getServer().getPlayer(uuid);
            if (player == null || !player.isOnline()) {
                log.warning("[Arena] Inventory capture skipped; player offline: " + uuid);
                captures.add(java.util.concurrent.CompletableFuture.completedFuture(false));
            } else {
                captures.add(playerLifecycle.enter(player, s, matchId).whenComplete((ok, enterError) -> {
                    if (enterError != null || !Boolean.TRUE.equals(ok)) {
                        log.warning("[Arena] Inventory capture failed for " + player.getName()
                                + " (" + uuid + ")"
                                + (enterError == null ? "" : ": " + enterError.getMessage()));
                    }
                }));
            }
        });
        if (captures.isEmpty()) return java.util.concurrent.CompletableFuture.completedFuture(false);
        return java.util.concurrent.CompletableFuture.allOf(captures.toArray(java.util.concurrent.CompletableFuture[]::new))
                .thenApply(ignored -> {
                    long saved = captures.stream().filter(future -> Boolean.TRUE.equals(future.getNow(false))).count();
                    // Everybody has paid: such a match starts with all of them or not at all.
                    return s.def().stakeAmount() > 0 ? saved == captures.size() : saved > 0;
                });
    }

    /** @return what is paid to whom */
    private Map<UUID, Long> settleTdmRewards(RoomSession s, TdmMatch match, Team winner) {
        if (marketTax == null || !s.officialReward()) return Map.of();
        settledRewards.add(s.match().orElseThrow().id());
        s.commitRound();
        var teams = new java.util.HashMap<UUID, Team>();
        s.participants().forEach((id, p) -> teams.put(id, p.team()));
        long pool = RewardAllocator.tdmPool(s.match().orElseThrow().rules().regulationTargetWins());
        var allocation = new RewardAllocator().allocateTdm(pool, winner, match.allStats(), teams,
                s.participants().values().stream().map(RoomSession.Participant::rewardState).toList());
        payRewards(s.match().orElseThrow().id(), allocation.payments(), "CSGO official TDM reward: ");
        return allocation.payments();
    }

    /** @return what everybody gets for the match */
    private Earned settleRewards(RoomSession s) {
        Match match = s.match().orElse(null);
        if (match == null) return Earned.NOTHING;
        var winner = match.winner();
        if (marketTax != null) settledRewards.add(match.id());
        if (winner.isEmpty()) {
            releaseRewardReservation(match.id(), "defusal-tie");
            tie(s, match.id(), "defusal-tie");
            return Earned.NOTHING;
        }
        Team stableWinner = winner.get();
        Map<UUID, Long> stakes = settleStakes(s, match.id(), stableWinner);
        if (!s.officialReward()) return new Earned(Map.of(), stakes);
        var allocation = new RewardAllocator().allocate(
                // The pool was reserved for regulation; overtime rounds add nothing to it.
                Math.min(match.completedRounds(), match.rules().maxRounds()),
                stableWinner, match.rules().rewardDistribution(),
                s.participants().values().stream().map(RoomSession.Participant::rewardState).toList());
        if (marketTax == null) {
            log.severe("[Arena] Cannot settle reward for " + match.id() + ": treasury service unavailable");
            broadcastRoom(s, "§c[Arena] 官方奖励结算服务不可用，请联系管理员处理。");
            return new Earned(Map.of(), stakes);
        }
        payRewards(match.id(), allocation.payments(), "CSGO official match reward: ");
        return new Earned(allocation.payments(), stakes);
    }

    /** Pays everybody his part and gives the rest of the reservation back; whoever does not get his money is told, and so is the log. */
    private void payRewards(String matchId, Map<UUID, Long> payments, String description) {
        String requestId = rewardRequestId(matchId);
        java.util.concurrent.CompletableFuture<?>[] futures = payments.entrySet().stream().filter(entry -> entry.getValue() > 0).map(entry ->
                MoneyCalls.ask(() -> marketTax.pay(requestId, rewardPaymentId(matchId, entry.getKey()), entry.getKey(), entry.getValue(), description + matchId))
                        .handle((result, error) -> {
                            boolean paid = result != null && (result.outcome() == cn.yaoguang.csgoarena.port.MarketTaxPort.PaymentOutcome.PAID
                                    || result.outcome() == cn.yaoguang.csgoarena.port.MarketTaxPort.PaymentOutcome.ALREADY_PAID);
                            if (!paid) log.severe("[Arena] Reward payment failed: match=" + matchId + ", player=" + entry.getKey() + ", amount=" + entry.getValue()
                                    + ", " + (result == null ? "error=" + error : "outcome=" + result.outcome() + ", message=" + result.message()));
                            Player player = plugin.getServer().getPlayer(entry.getKey());
                            if (player != null) player.sendMessage(paid ? "§6[Arena] 官方奖励 §e" + entry.getValue() + " §6已到账。"
                                    : "§c[Arena] 奖励入账未完成，请联系管理员核对支付号。 ");
                            return null;
                        })).toArray(java.util.concurrent.CompletableFuture[]::new);
        java.util.concurrent.CompletableFuture.allOf(futures).whenComplete((ignored, error) -> releaseRewardReservation(matchId, "release unused official reward balance"));
    }

    // ── Economy helpers ───────────────────────────────────────────────────────

    /**
     * Loads {@code economy.yml} from the plugin data folder and parses it into
     * an {@link EconomyConfig}. Falls back to {@link EconomyConfig#defaults()} on
     * any error so a missing or broken file never prevents a match from starting.
     */
    /** Reads economy.yml; the money it sets is what rooms play with that set nothing themselves. */
    public EconomyConfig loadEconomyConfig() {
        EconomyConfig config = readEconomyConfig();
        ServerRules.set(RoomRule.START_MONEY, config.startMoneyFirstRound());
        ServerRules.set(RoomRule.MAX_MONEY, config.maxMoney());
        return config;
    }

    private EconomyConfig readEconomyConfig() {
        File file = new File(plugin.getDataFolder(), "economy.yml");
        if (!file.exists()) {
            plugin.saveResource("economy.yml", false);
        } else if (YamlConfiguration.loadConfiguration(file).getInt("economy-version", 1) >= 2) {
            YamlConfiguration old = YamlConfiguration.loadConfiguration(file);
            if (EconomyConfig.upgradeFromVersion2(old)) {
                try {
                    old.save(file);
                    log.info("[Arena] economy.yml updated to version " + EconomyConfig.FILE_VERSION
                            + "; values you had changed were kept.");
                } catch (java.io.IOException e) {
                    log.warning("[Arena] Could not update economy.yml: " + e.getMessage());
                }
            }
        } else if (YamlConfiguration.loadConfiguration(file).getInt("economy-version", 1) < EconomyConfig.FILE_VERSION) {
            try {
                List<String> kept = cn.yaoguang.csgoarena.storage.ConfigUpgrade.replace(plugin, "economy.yml",
                        "upgrade/economy-1.yml", "economy-version");
                log.info("[Arena] economy.yml updated to version " + EconomyConfig.FILE_VERSION
                        + "; the previous file is economy.yml.bak" + (kept.isEmpty() ? "" : "; kept what you had changed: "
                        + String.join(", ", kept)));
            } catch (java.io.IOException e) {
                log.warning("[Arena] Could not back up economy.yml (" + e.getMessage()
                        + ") - keeping the old file.");
            }
        }
        if (!file.exists()) {
            log.warning("[Arena] economy.yml not found — using built-in defaults.");
            return EconomyConfig.defaults();
        }
        try {
            return EconomyConfig.fromYaml(YamlConfiguration.loadConfiguration(file));
        } catch (Exception e) {
            log.warning("[Arena] Failed to parse economy.yml (" + e.getMessage()
                    + ") — using built-in defaults.");
            return EconomyConfig.defaults();
        }
    }

    // ── Admin controls ────────────────────────────────────────────────────────

    public boolean pauseRoom(UUID roomId) {
        return rooms.find(roomId).map(s -> {
            if (s.state() != RoomState.LIVE && s.state() != RoomState.ROUND_END) return false;
            Match match = s.match().orElse(null);
            Round round = match == null ? null : match.currentRound().orElse(null);
            if (round == null) return false;
            // The final round is recorded and settlement is scheduled: pausing now would
            // cancel that task and the resumed freeze would end the match unsettled.
            if (match.state() == MatchState.FINISHED || match.state() == MatchState.CANCELLED) return false;
            hideMatchHud(s);
            cancelPhase(s);
            roundDeadlines.remove(roomId);
            pendingHudWinner.remove(roomId);
            // A warm-up is not taken up again; the match goes on with its first round.
            if (match.warmup()) forgetWarmup(s, match);
            else if (round.phase() != RoundPhase.ENDED) round.abort();
            s.calls().pause();
            if (bombRuntime != null) bombRuntime.clearRound(s, "paused");
            s.setPaused(true);
            s.setState(RoomState.ROUND_END);
            publishSnapshot(s, RoundPhase.ENDED);
            combatActions.removeRoom(roomId);
            if (combatContexts != null) combatContexts.removeRoom(roomId);
            broadcastRoom(s, "§e[Arena] ⏸ 比赛已暂停；当前回合作废，恢复后开启新回合。");
            return true;
        }).orElse(false);
    }

    public boolean resumeRoom(UUID roomId) {
        return rooms.find(roomId).map(s -> {
            if (!s.isPaused()) return false;
            s.setPaused(false);
            broadcastRoom(s, "§a[Arena] ▶ 比赛即将恢复！");
            schedule(s, RESUME_DELAY, () -> {
                if (!s.isPaused()) {
                    s.activateSpectators();
                    runFreeze(s);
                }
            });
            return true;
        }).orElse(false);
    }

    // ── Snapshot helpers ─────────────────────────────────────────────────────

    public void refreshCombatSnapshot(RoomSession s) {
        // Somebody may still be on the way out when the match is over; it has no more fighters then.
        if (s == null || s.state() == RoomState.FINISHED || s.state() == RoomState.CLOSED) return;
        RoundPhase current = s.match().flatMap(Match::currentRound).map(Round::phase).orElse(null);
        publishSnapshot(s, CombatSnapshotPolicy.refreshPhase(
                s.def().gameMode(), s.state(), freezeDeadlines.containsKey(s.id()), current));
    }

    private void publishSnapshot(RoomSession s, RoundPhase phase) {
        Match match = s.match().orElse(null);
        String matchId = match == null ? null : match.id();
        String roundId = CombatSnapshotPolicy.roundId(
                s.def().gameMode(),
                matchId,
                match == null ? null : match.currentRound().map(Round::id).orElse(null));
        Map<UUID, Team> teams = new java.util.HashMap<>();
        Map<UUID, Boolean> alive = new java.util.HashMap<>();
        String aliveRoundId = match == null ? null : match.currentRound().map(Round::id).orElse(roundId);
        s.participants().forEach((id, p) -> {
            teams.put(id, p.team());
            alive.put(id, aliveRoundId != null && s.isAlive(aliveRoundId, id));
        });
        combatActions.publishRoom(s.id(), s.state(), matchId, roundId, phase,
                s.def().rules(), teams, Map.of(), alive);
        if (combatContexts != null) {
            combatContexts.publishRoom(s.id(), s.state(), matchId, roundId, phase, s.def().rules(), teams, alive);
        }
    }

    private void pushClientSnapshots(RoomSession s, String view, String message) {
        var client = plugin.getArenaClientPort();
        if (client == null) return;
        s.participants().forEach((id, participant) -> {
            if (participant.disconnected()) return;
            Player player = plugin.getServer().getPlayer(id);
            if (player != null && player.isOnline()) client.sendSnapshot(player, view, message);
        });
    }

    // ── Scheduling ────────────────────────────────────────────────────────────

    private void schedule(RoomSession s, long delayTicks, Runnable action) {
        cancelTimers(s);
        s.phaseTask = plugin.getServer().getGlobalRegionScheduler()
                .runDelayed(plugin, task -> action.run(), delayTicks);
    }

    /** For the end of a match and of the room: from now on nobody watches the border of the map either. */
    private void cancelPhase(RoomSession s) {
        cancelTimers(s);
        stopBoundaryTask(s);
    }

    /** Between two phases nobody may leave the map, so its border stays watched. */
    private void cancelTimers(RoomSession s) {
        ScheduledTask t = s.phaseTask;
        if (t != null) { t.cancel(); s.phaseTask = null; }
        stopRoundEvalTask(s);
        cancelExplodeLinger(s);
    }

    private void cancelExplodeLinger(RoomSession s) {
        ScheduledTask linger = explodeLingerTasks.remove(s.id());
        if (linger != null) linger.cancel();
        s.clearExplodeLinger();
        s.clearDefuseLinger();
    }

    // ── Round evaluation (kill-based round end + TDM) ─────────────────────

    private final java.util.concurrent.ConcurrentHashMap<UUID, ScheduledTask> evalTasks =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<UUID, ScheduledTask> hudTasks =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<UUID, Long> roundDeadlines = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<UUID, Long> freezeDeadlines = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<UUID, java.util.concurrent.ConcurrentHashMap<UUID, Boolean>> lastBuyzone =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<UUID, ScheduledTask> explodeLingerTasks =
            new java.util.concurrent.ConcurrentHashMap<>();

    private void startTdmHudTask(RoomSession s) {
        stopRoundEvalTask(s);
        ScheduledTask task = plugin.getServer().getGlobalRegionScheduler().runAtFixedRate(plugin, ignored -> {
            TdmRuntime runtime = tdmRuntimes.get(s.id());
            if (runtime == null || s.state() != RoomState.LIVE) return;
            long deadline = roundDeadlines.getOrDefault(s.id(), System.nanoTime());
            int seconds = (int) Math.max(0, Math.ceil((deadline - System.nanoTime()) / 1_000_000_000.0));
            TdmMatch match = runtime.match();
            String score = "§cT §f" + match.tScore() + "§7/" + match.target()
                    + "  §8|  §9CT §f" + match.ctScore() + "§7/" + match.target() + "  §8|  §e" + seconds + "s";
            for (UUID id : s.participants().keySet()) {
                Player player = plugin.getServer().getPlayer(id);
                if (player != null && !showsMatchHud(player)) player.sendActionBar(score);
            }
        }, 10L, 10L);
        evalTasks.put(s.id(), task);
    }

    private void startRoundEvalTask(RoomSession s, String roundId) {
        stopRoundEvalTask(s);
        ScheduledTask task = plugin.getServer().getGlobalRegionScheduler()
                .runAtFixedRate(plugin, t -> tickRoundEval(s, roundId), 10L, 10L);
        evalTasks.put(s.id(), task);
    }

    private void stopRoundEvalTask(RoomSession s) {
        ScheduledTask t = evalTasks.remove(s.id());
        if (t != null) t.cancel();
    }

    public void evaluateLiveRound(RoomSession s) {
        if (s == null) return;
        var round = s.match().flatMap(Match::currentRound).orElse(null);
        if (round == null) return;
        if (inWarmup(s)) {
            // Nobody is left to warm up against: the match ends as after any other round.
            if (s.abandonedTeam().isPresent()) endWarmup(s);
            return;
        }
        Match match = s.match().orElseThrow();
        Team gone = s.abandonedTeam().orElse(null);
        // At once, also between two rounds: the winners may leave an empty match as well, and then nobody would be left to have won it.
        if (gone != null && match.state() == MatchState.RUNNING && !s.isPaused() && !s.decided()
                && (s.state() == RoomState.LIVE || s.state() == RoomState.ROUND_END)) {
            forfeitNow(s, match, gone, "已全部离开，比赛判负。");
            return;
        }
        tickRoundEval(s, round.id());
    }

    /**
     * Mirrors WarZ RoundRules.evaluate(): checks alive counts each tick during LIVE
     * and ends the round when a side is eliminated.
     * TDM: same logic (kills counted via eliminate events outside this loop).
     */
    private void tickRoundEval(RoomSession s, String roundId) {
        if (s.state() != RoomState.LIVE) return;
        var round = s.match().flatMap(Match::currentRound).orElse(null);
        if (round == null || !round.id().equals(roundId) || round.phase() != RoundPhase.LIVE) return;

        long tAlive  = s.aliveCount(roundId, Team.T);
        long ctAlive = s.aliveCount(roundId, Team.CT);

        var bomb = s.match().flatMap(Match::currentRound).flatMap(r -> r.bomb()).orElse(null);
        boolean bombPlanted = bomb != null && bomb.isPlanted();
        var decision = RoundEvalPolicy.elimination(bombPlanted, s.isCombatLinger(), tAlive, ctAlive);
        if (decision != null) {
            pendingHudWinner.put(s.id(), decision.winner());
            broadcastMatchHud(s);
            round.end(decision.winner(), decision.reason());
            finishRound(s);
        }
    }

    private void setFreezeLock(RoomSession s, boolean frozen) {
        s.participants().forEach((uuid, participant) -> {
            if (participant.disconnected() || participant.team() == Team.SPECTATOR) return;
            Player player = plugin.getServer().getPlayer(uuid);
            if (player == null || !player.isOnline()) return;
            player.getScheduler().run(plugin, task ->
                    ArenaFreezeListener.apply(player, frozen && s.playingSide(uuid) != Team.SPECTATOR), null);
        });
    }

    // ── Spawn teleport ────────────────────────────────────────────────────────

    private java.util.List<SqlRoomTemplateRepository.PointRecord> teamSpawns(RoomSession s, Team team) {
        var repo = plugin.getRoomTemplates();
        if (!(repo instanceof SqlRoomTemplateRepository sql)) return java.util.List.of();
        String prefix = team == Team.T ? "T_SPAWN" : "CT_SPAWN";
        java.util.List<SqlRoomTemplateRepository.PointRecord> points = sql.findPoints(s.def().mapTemplateId(), prefix);
        if (points.isEmpty() && !s.def().id().equalsIgnoreCase(s.def().mapTemplateId())) {
            points = sql.findPoints(s.def().id(), prefix);
        }
        return points;
    }

    private Optional<org.bukkit.Location> resolveTeamSpawn(RoomSession s, Player player) {
        Team team = s.viewTeam(player.getUniqueId()); // also the side somebody waits for
        if (team == null || team == Team.SPECTATOR) return Optional.empty();
        var points = teamSpawns(s, team);
        if (points.isEmpty()) return Optional.empty();
        var point = points.get(Math.floorMod(player.getUniqueId().hashCode(), points.size()));
        var world = Bukkit.getWorld(point.world());
        if (world == null) return Optional.empty();
        var offset = SpawnScatter.place(1).get(0);
        return Optional.of(new org.bukkit.Location(world, point.x() + offset.x(), point.y(),
                point.z() + offset.z(), point.yaw(), point.pitch()));
    }

    private void teleportPlayerToTeamSpawn(RoomSession s, Player player) {
        resolveTeamSpawn(s, player).ifPresent(player::teleportAsync);
    }

    private void applyTeamModels(RoomSession s) {
        if (plugin.getYsmTeamModels() != null) plugin.getYsmTeamModels().applySession(s);
    }

    private void teleportToSpawns(RoomSession s, int roundNumber) {
        var tSpawns = teamSpawns(s, Team.T);
        var ctSpawns = teamSpawns(s, Team.CT);
        if (tSpawns.isEmpty() && ctSpawns.isEmpty()) return;

        java.util.List<RoomSession.Participant> terrorists = s.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() == Team.T).toList();
        java.util.List<RoomSession.Participant> cts = s.participants().values().stream()
                .filter(p -> !p.disconnected() && p.team() == Team.CT).toList();
        teleportTeam(terrorists, tSpawns, roundNumber);
        teleportTeam(cts, ctSpawns, roundNumber);
    }

    private void teleportTeam(java.util.List<RoomSession.Participant> members,
                              java.util.List<SqlRoomTemplateRepository.PointRecord> spawns,
                              int roundNumber) {
        if (members.isEmpty() || spawns.isEmpty()) return;
        Map<SqlRoomTemplateRepository.PointRecord, List<Player>> places = new LinkedHashMap<>();
        for (int i = 0; i < members.size(); i++) {
            Player player = plugin.getServer().getPlayer(members.get(i).playerId());
            if (player == null || !player.isOnline()) continue;
            RoomSession room = rooms.findByPlayer(player.getUniqueId()).orElse(null);
            if (room != null && needsFirstEntry(room, player.getUniqueId())) continue;
            places.computeIfAbsent(spawns.get(Math.floorMod(roundNumber - 1 + i, spawns.size())), spawn -> new ArrayList<>()).add(player);
        }
        places.forEach((spawn, players) -> {
            org.bukkit.World world = Bukkit.getWorld(spawn.world());
            if (world == null) return;
            org.bukkit.Location middle = new org.bukkit.Location(world, spawn.x(), spawn.y(), spawn.z(), spawn.yaw(), spawn.pitch());
            // The blocks around a spawn may only be read in its region: nobody is put into a wall or over an edge
            Bukkit.getRegionScheduler().run(plugin, middle, look -> {
                var offsets = SpawnScatter.place(players.size(), at -> SpawnScatter.fits(world, spawn.x() + at.x(), spawn.y(), spawn.z() + at.z()));
                for (int i = 0; i < players.size(); i++) {
                    Player player = players.get(i);
                    org.bukkit.Location loc = middle.clone().add(offsets.get(i).x(), 0.0, offsets.get(i).z());
                    player.getScheduler().run(plugin, task -> {
                        if (player.isOnline()) player.teleportAsync(loc);
                    }, null);
                }
            });
        });
    }

    // ── Arena boundary enforcement (soft AABB — NEVER touches WorldBorder) ────

    /** Per-room boundary task handle; cancelled when the match ends. */
    private final java.util.concurrent.ConcurrentHashMap<UUID, ScheduledTask> boundaryTasks =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Starts a repeating task that teleports any arena participant who
     * leaves the configured AABB back to the clamped edge.
     * Only active in a round and after it; does NOT set Minecraft WorldBorder.
     */
    private void startBoundaryTask(RoomSession s) {
        stopBoundaryTask(s);
        var boundary = cn.yaoguang.csgoarena.domain.ArenaBoundary.parse(s.def().boundsSpec());
        if (boundary.isEmpty()) return; // no bounds configured for this map
        var b = boundary.get();
        ScheduledTask task = plugin.getServer().getGlobalRegionScheduler()
                .runAtFixedRate(plugin, t -> enforceBoundary(s, b), 20L, 20L);
        boundaryTasks.put(s.id(), task);
    }

    private void stopBoundaryTask(RoomSession s) {
        ScheduledTask t = boundaryTasks.remove(s.id());
        if (t != null) t.cancel();
        if (trespass != null) trespass.restoreAll();
    }

    private void enforceBoundary(RoomSession s, cn.yaoguang.csgoarena.domain.ArenaBoundary b) {
        if (s.state() != RoomState.LIVE && s.state() != RoomState.ROUND_END) return;
        s.participants().forEach((uuid, participant) -> {
            if (playerLifecycle != null && playerLifecycle.isTransitioning(uuid)) return;
            Player pl = plugin.getServer().getPlayer(uuid);
            if (pl == null || !pl.isOnline()) return;
            if (b.contains(pl.getLocation())) return;
            // Soft clamp — teleport back inside. Uses entity scheduler so it is
            // region-thread safe on Folia.
            pl.getScheduler().run(plugin, task -> {
                if (!pl.isOnline() || pl.isDead() || b.contains(pl.getLocation())) return;
                pl.teleportAsync(b.clamp(pl.getLocation()));
                // Who watches after a death came back at the spawn of the world and did nothing wrong.
                if (pl.getGameMode() != org.bukkit.GameMode.SPECTATOR) pl.sendActionBar("§c⚠ 越界！已传送回地图内。");
            }, null);
        });
        if (trespass != null) trespass.reviewAll();
    }

    public java.util.concurrent.CompletableFuture<Void> shutdown() {
        for (RoomSession session : rooms.allRooms()) {
            try {
                shutdownRoom(session);
            } catch (RuntimeException error) {
                log.warning("[Arena] Room " + session.id() + " did not shut down cleanly: " + error);
            }
        }
        evalTasks.values().forEach(ScheduledTask::cancel);
        hudTasks.values().forEach(ScheduledTask::cancel);
        boundaryTasks.values().forEach(ScheduledTask::cancel);
        explodeLingerTasks.values().forEach(ScheduledTask::cancel);
        evalTasks.clear();
        hudTasks.clear();
        boundaryTasks.clear();
        explodeLingerTasks.clear();
        roundDeadlines.clear();
        freezeDeadlines.clear();
        lastBuyzone.clear();
        return java.util.concurrent.CompletableFuture.completedFuture(null);
    }

    private void shutdownRoom(RoomSession session) {
        cancelPhase(session);
        roundDeadlines.remove(session.id());
        tdmRuntimes.remove(session.id());
        tdmFinished.remove(session.id());
        tdmRespawns.cancelRoom(session.id());
        if (bombRuntime != null) bombRuntime.clearRound(session, "plugin-disable");
        combatActions.removeRoom(session.id());
        if (combatContexts != null) combatContexts.removeRoom(session.id());
        plugin.cleanupArenaDrops(session.id());
        Match match = session.match().orElse(null);
        if (match != null) releaseUnsettledReward(match.id(), "arena plugin disabled");
        mapLeases.release(session.id());
        // A stopping plugin may not schedule anything any more; the players leave with the server.
        if (plugin.isEnabled() && plugin.getYsmTeamModels() != null) plugin.getYsmTeamModels().restoreSession(session);
    }

    // ── Broadcast helpers ─────────────────────────────────────────────────────

    private boolean requireTaczClients(RoomSession s) {
        List<String> missing = new ArrayList<>();
        for (RoomSession.Participant participant : s.participants().values()) {
            if (participant.disconnected()) continue;
            Player player = Bukkit.getPlayer(participant.playerId());
            if (player == null || !player.isOnline()) continue;
            if (!TaczClientPresence.isAllowed(participant.team() == Team.SPECTATOR
                    ? TaczClientPresence.statusOf(player) : plugin.playStatus(player))) {
                missing.add(player.getName());
            }
        }
        if (missing.isEmpty()) return true;
        broadcastRoom(s, TaczClientPresence.denyStartMessage() + " §7(" + String.join("§7, ", missing) + ")");
        return false;
    }

    private void broadcastRoom(RoomSession s, String msg) {
        s.participants().keySet().forEach(uuid -> {
            Player p = plugin.getServer().getPlayer(uuid);
            if (p != null && p.isOnline()) p.sendMessage(msg);
        });
    }

    private void announceRoundEnd(RoomSession s, RoundEndReason reason) {
        String key = RoundEndTiming.winSoundKey(reason);
        if (key == null) return;
        if (reason == RoundEndReason.BOMB_DEFUSED) playNamedSound(s, RoundEndTiming.C4_DEFUSED);
        long delay = Math.max(1L, RoundEndTiming.winSoundDelayTicks(reason));
        // A room can choose a pause that is too short for both lines; the win must not sound in the next round.
        if (delay >= roundEndTicks(s, reason) && reason == RoundEndReason.BOMB_DEFUSED) return;
        plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, task -> playNamedSound(s, key), delay);
    }

    private void playNamedSound(RoomSession s, String key) {
        s.participants().forEach((id, participant) -> {
            if (participant.disconnected()) return;
            Player player = plugin.getServer().getPlayer(id);
            if (player == null || !player.isOnline()) return;
            player.getScheduler().run(plugin, task -> {
                if (player.isOnline()) {
                    player.playSound(player.getLocation(), key, org.bukkit.SoundCategory.MASTER, 1.0f, 1.0f);
                }
            }, null);
        });
    }

    private void broadcastTitle(RoomSession s, String title, String sub,
                                int fi, int stay, int fo) {
        s.participants().keySet().forEach(uuid -> {
            Player p = plugin.getServer().getPlayer(uuid);
            if (p != null && p.isOnline()) p.sendTitle(title, sub, fi, stay, fo);
        });
    }

    private void broadcastActionBar(RoomSession s, String msg) {
        s.participants().keySet().forEach(uuid -> {
            Player p = plugin.getServer().getPlayer(uuid);
            if (p != null && p.isOnline()) p.sendActionBar(msg);
        });
    }

    private void startMatchHudTask(RoomSession s) {
        stopMatchHudTask(s);
        ScheduledTask task = plugin.getServer().getGlobalRegionScheduler()
                .runAtFixedRate(plugin, ignored -> {
                    reviewCalls(s);
                    broadcastMatchHud(s);
                }, 1L, 10L);
        hudTasks.put(s.id(), task);
        broadcastMatchHud(s);
    }

    private void stopMatchHudTask(RoomSession s) {
        ScheduledTask task = hudTasks.remove(s.id());
        if (task != null) task.cancel();
    }

    private void hideMatchHud(RoomSession s) {
        stopMatchHudTask(s);
        freezeDeadlines.remove(s.id());
        lastBuyzone.remove(s.id());
        var client = plugin.getArenaClientPort();
        if (client == null) return;
        MatchHudSnapshot hidden = MatchHudSnapshot.hidden();
        s.participants().keySet().forEach(uuid -> {
            Player player = plugin.getServer().getPlayer(uuid);
            if (player == null || !player.isOnline()) return;
            client.sendMatchHud(player, hidden);
            plugin.getRoomRulesGui().forgotten(player);
        });
    }

    /** Clients with the match HUD show score and clock at the top; a second copy above the hotbar only covers things. */
    private boolean showsMatchHud(Player player) {
        var client = plugin.getArenaClientPort();
        return client != null && client.hasMatchClient(player);
    }

    /** The match HUD has a marker at the C4 itself. */
    private boolean wantsC4Words(RoomSession.Participant participant, Player player) {
        return participant.team() == Team.T && bombRuntime != null && !showsMatchHud(player);
    }

    private void broadcastMatchHud(RoomSession s) {
        var client = plugin.getArenaClientPort();
        if (client == null) return;
        MatchHudSnapshot tSnapshot = buildMatchHud(s, true);
        MatchHudSnapshot ctSnapshot = buildMatchHud(s, false);
        Map<Team, MatchDetailsSnapshot> details = new java.util.EnumMap<>(Team.class);
        Match match = s.match().orElse(null);
        boolean paid = s.def().gameMode() != RoomDefinition.GameMode.TEAM_DEATHMATCH && s.matchEconomy() != null;
        s.participants().values().forEach(participant -> {
            Player player = plugin.getServer().getPlayer(participant.playerId());
            if (player != null && player.isOnline()) {
                // Only the T side may know who carries the C4.
                MatchHudSnapshot snapshot = participant.team() == Team.T ? tSnapshot : ctSnapshot;
                client.sendMatchHud(player, snapshot);
                if (match != null && !client.sendCalls(player, callsOf(s, match, participant)) && s.calls().now() != MatchCalls.Break.NONE) {
                    player.sendActionBar(callsLine(s, s.calls().secondsLeft()));
                }
                if (paid && participant.team() != Team.SPECTATOR) client.sendMoney(player, s.matchEconomy().balance(participant.playerId()));
                if (match != null) {
                    client.sendDamageReport(player, RoundPhase.ENDED.name().equals(snapshot.phase()) && participant.team() != Team.SPECTATOR && paid
                            ? s.stats().report(participant.playerId()) : cn.yaoguang.csgoarena.domain.DamageReport.NONE);
                    client.sendMatchDetails(player, details.computeIfAbsent(participant.team(),
                            side -> MatchDetails.of(match, s.matchEconomy(), side)));
                }
                if ("FREEZE".equals(snapshot.phase()) && snapshot.secondsLeft() > 0) {
                    if (!showsMatchHud(player)) player.sendActionBar("§e购买时间 §f" + snapshot.secondsLeft() + "s");
                } else if ("LIVE".equals(snapshot.phase()) && buyService != null) {
                    int buyLeft = buyService.buyWindowSecondsLeft(s.id());
                    if (buyLeft > 0) {
                        // The match HUD tells the time to buy itself, to those who can buy.
                        if (!showsMatchHud(player)) player.sendActionBar("§e购买时间 §f" + buyLeft + "s");
                    } else if (wantsC4Words(participant, player)) {
                        bombRuntime.hintDroppedC4(s, player);
                    }
                } else if (wantsC4Words(participant, player)) {
                    bombRuntime.hintDroppedC4(s, player);
                }
            }
        });
        plugin.getTabValues().publish(s.id(), tabRows(s, ctSnapshot));
        if (bombRuntime != null) bombRuntime.refreshLocator(s);
        if ("FREEZE".equals(tSnapshot.phase()) && plugin.getBuyMenuGui() != null) {
            plugin.getBuyMenuGui().refreshOpenTitles(s, tSnapshot.secondsLeft());
        }
        if (spectators != null) spectators.enforceRoom(s);
        pushBuyzoneChanges(s);
    }

    private MatchCallsSnapshot callsOf(RoomSession s, Match match, RoomSession.Participant viewer) {
        MatchCalls calls = s.calls();
        TeamTimeouts timeouts = calls.timeouts(match.rules());
        Team stable = viewer.team() == Team.SPECTATOR ? null : viewer.rewardState().team();
        boolean runs = match.state() == MatchState.RUNNING && !match.warmup() && !s.decided();
        TeamVote vote = stable == null ? null : calls.vote(stable);
        // Whom it is about is not asked and not told before it is decided.
        boolean told = vote != null && !viewer.playerId().equals(vote.target());
        long now = System.nanoTime();
        return new MatchCallsSnapshot(calls.now(), calls.now() == MatchCalls.Break.TIMEOUT ? match.sideForStableTeam(calls.timeoutOf()) : Team.SPECTATOR,
                calls.secondsLeft(), timeouts.left(match.stableTeamOnSide(Team.T)), timeouts.left(match.stableTeamOnSide(Team.CT)),
                timeouts.called() == null ? Team.SPECTATOR : match.sideForStableTeam(timeouts.called()),
                runs && stable != null && vote == null && timeoutRefusal(s, match, stable) == null,
                runs && stable != null && vote == null && surrenderRefusal(s, match, stable) == null,
                match.warmup() && s.isOwner(viewer.playerId()),
                runs && stable != null && vote == null && kickRefusal(s, match, stable) == null,
                !told ? null : new MatchCallsSnapshot.Vote(vote.issue(), java.util.Objects.requireNonNullElse(nameIn(s, vote.caller()), "?"),
                        vote.target() == null ? "" : java.util.Objects.requireNonNullElse(nameIn(s, vote.target()), "?"), vote.yes(), vote.needed(),
                        vote.secondsLeft(now), vote.own(viewer.playerId())));
    }

    /** For clients without the panel. */
    private static String callsLine(RoomSession s, int seconds) {
        return switch (s.calls().now()) {
            case NONE -> "";
            case WARMUP -> "§e热身 §f" + seconds + "s §7阵亡后马上重生，不计分";
            case HALF_TIME -> "§e中场休息 §f" + seconds + "s §7之后双方互换阵营";
            case OVERTIME -> "§e休息 §f" + seconds + "s §7之后打加时";
            case TIMEOUT -> {
                Team side = s.match().map(match -> match.sideForStableTeam(s.calls().timeoutOf())).orElse(Team.SPECTATOR);
                yield teamColor(side) + teamName(side) + " §e暂停 §f" + seconds + "s";
            }
        };
    }

    /** No more than what the top of the screen shows everybody: who is alive, and the score. */
    private static Map<UUID, cn.yaoguang.csgoarena.visual.TabValues.Row> tabRows(RoomSession s, MatchHudSnapshot shown) {
        String roundId = s.match().flatMap(Match::currentRound).map(Round::id).orElse("");
        Map<UUID, cn.yaoguang.csgoarena.visual.TabValues.Row> rows = new java.util.HashMap<>();
        s.participants().values().forEach(p -> {
            MatchStats.Line line = s.stats().line(p.playerId());
            rows.put(p.playerId(), new cn.yaoguang.csgoarena.visual.TabValues.Row(line.kills(), line.deaths(), line.assists(), line.mvps(),
                    p.team(), s.isAlive(roundId, p.playerId()), shown.ctScore(), shown.tScore(), shown.roundNumber()));
        });
        return rows;
    }

    private void pushBuyzoneChanges(RoomSession s) {
        if (s == null || buyService == null || clientPortMissing()) return;
        if (s.def().gameMode() != RoomDefinition.GameMode.DEFUSAL) return;
        if (!buyService.isLiveBuyWindowOpen(s.id())) {
            lastBuyzone.remove(s.id());
            return;
        }
        var last = lastBuyzone.computeIfAbsent(s.id(), ignored -> new java.util.concurrent.ConcurrentHashMap<>());
        var client = plugin.getArenaClientPort();
        s.participants().values().forEach(participant -> {
            Player player = plugin.getServer().getPlayer(participant.playerId());
            if (player == null || !player.isOnline() || participant.disconnected()
                    || participant.team() == Team.SPECTATOR) return;
            String spec = participant.team() == Team.T ? s.def().tBuyzoneSpec() : s.def().ctBuyzoneSpec();
            boolean inZone = cn.yaoguang.csgoarena.shop.ArenaBuyzoneHelper.isInBuyzone(spec, player.getLocation());
            Boolean previous = last.put(participant.playerId(), inZone);
            if (previous != null && previous != inZone && client != null) {
                client.sendSnapshot(player, "buy", "");
            }
        });
    }

    private boolean clientPortMissing() {
        return plugin.getArenaClientPort() == null;
    }

    MatchHudSnapshot buildMatchHud(RoomSession s) {
        return buildMatchHud(s, false);
    }

    MatchHudSnapshot buildMatchHud(RoomSession s, boolean revealBombCarrier) {
        boolean tdm = s.def().gameMode() == RoomDefinition.GameMode.TEAM_DEATHMATCH;
        var tdmRuntime = tdmRuntimes.getOrDefault(s.id(), tdmFinished.get(s.id()));
        Match match = s.match().orElse(null);
        Round round = match == null ? null : match.currentRound().orElse(null);
        String phase = tdm
                ? (freezeDeadlines.containsKey(s.id()) ? RoundPhase.FREEZE.name() : (s.state() == RoomState.LIVE ? RoundPhase.LIVE.name() : RoundPhase.ENDED.name()))
                : (round == null ? "" : round.phase().name());
        int roundNumber = round == null ? 0 : round.number();
        int tScore = tdm && tdmRuntime != null ? tdmRuntime.match().tScore()
                : (match == null ? 0 : hudSideScore(match, Team.T));
        int ctScore = tdm && tdmRuntime != null ? tdmRuntime.match().ctScore()
                : (match == null ? 0 : hudSideScore(match, Team.CT));
        // The bomb has decided the round, which stays open while the pause runs.
        Team pending = pendingHudWinner.get(s.id());
        if (pending == Team.T) tScore++;
        if (pending == Team.CT) ctScore++;
        if (pending != null) phase = RoundPhase.ENDED.name();
        if (!tdm && match != null && match.warmup()) {
            phase = MatchHudSnapshot.WARMUP;
            roundNumber = 0;
        }
        int winTarget = tdm && tdmRuntime != null ? tdmRuntime.match().target()
                : (match == null ? s.def().roundsToWin() : match.effectiveWinTarget());
        var bomb = round == null ? null : round.bomb().orElse(null);
        boolean planted = bomb != null && bomb.isPlanted();
        // A decided round has no time left, however the bomb ended it.
        boolean half = match != null && (s.calls().now() == MatchCalls.Break.HALF_TIME || s.calls().now() == MatchCalls.Break.OVERTIME);
        int seconds = half ? s.calls().secondsLeft() : pending != null ? 0 : planted
                ? MatchHudSnapshot.bombSecondsLeft(bomb.plantedAt().orElse(null), bomb.fuseTicks(), java.time.Instant.now())
                : secondsUntil(freezeDeadlines.containsKey(s.id()) ? freezeDeadlines.get(s.id()) : roundDeadlines.get(s.id()));
        String roundId = round == null ? "" : round.id();
        Map<UUID, String> tNames = new java.util.LinkedHashMap<>();
        Map<UUID, String> ctNames = new java.util.LinkedHashMap<>();
        Map<UUID, Boolean> tAlive = new java.util.LinkedHashMap<>();
        Map<UUID, Boolean> ctAlive = new java.util.LinkedHashMap<>();
        s.participants().values().forEach(p -> {
            if (p.team() != Team.T && p.team() != Team.CT) return;
            String name = nameIn(s, p.playerId());
            boolean alive = tdm ? !p.disconnected() : s.isAlive(roundId, p.playerId());
            if (p.team() == Team.T) {
                tNames.put(p.playerId(), name);
                tAlive.put(p.playerId(), alive);
            } else {
                ctNames.put(p.playerId(), name);
                ctAlive.put(p.playerId(), alive);
            }
        });
        UUID carrier = revealBombCarrier && bomb != null && bomb.state() == cn.yaoguang.csgoarena.domain.BombObjective.State.CARRIED
                ? bomb.carrier().orElse(null) : null;
        return MatchHudSnapshot.of(tdm, phase, roundNumber, tScore, ctScore, winTarget, seconds, planted,
                MatchHudSnapshot.faces(tNames, tAlive, carrier), MatchHudSnapshot.faces(ctNames, ctAlive));
    }

    public int freezeSecondsLeft(java.util.UUID roomId) {
        return secondsUntil(roomId == null ? null : freezeDeadlines.get(roomId));
    }

    private static int hudSideScore(Match match, Team side) {
        return match.sideScore(side);
    }

    private static int secondsUntil(Long deadlineNanos) {
        if (deadlineNanos == null) return 0;
        return (int) Math.max(0, Math.ceil((deadlineNanos - System.nanoTime()) / 1_000_000_000.0));
    }

    private static String teamColor(Team t) {
        if (t == null) return "§7"; return t == Team.T ? "§c" : "§9";
    }

    private static String teamName(Team t) {
        if (t == null) return "平局"; return t == Team.T ? "潜伏者" : "保卫者";
    }
}
