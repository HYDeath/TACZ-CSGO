package cn.yaoguang.csgoarena;

import cn.yaoguang.csgoarena.command.CsgoCommand;
import cn.yaoguang.csgoarena.economy.EconomyEventHandler;
import cn.yaoguang.csgoarena.gui.AdminGuiController;
import cn.yaoguang.csgoarena.gui.PlayerGuiController;
import cn.yaoguang.csgoarena.listener.ArenaCaptureListener;
import cn.yaoguang.csgoarena.listener.ArenaPlayerListener;
import cn.yaoguang.csgoarena.listener.ArenaRoundPlayerListener;
import cn.yaoguang.csgoarena.listener.ArenaRuntimeProtectionListener;
import cn.yaoguang.csgoarena.listener.MatchHealthListener;
import cn.yaoguang.csgoarena.port.ArenaBuyPort;
import cn.yaoguang.csgoarena.port.ArenaAcquisitionPort;
import cn.yaoguang.csgoarena.port.ArenaBombPort;
import cn.yaoguang.csgoarena.port.ArenaClientPort;
import cn.yaoguang.csgoarena.port.WeaponGiverPort;
import cn.yaoguang.csgoarena.protection.CombatProtectionListener;
import cn.yaoguang.csgoarena.protection.ProtectionSettings;
import cn.yaoguang.csgoarena.protection.WorldProtectionListener;
import cn.yaoguang.csgoarena.residence.ReflectiveResidenceProtection;
import cn.yaoguang.csgoarena.residence.ResidenceProtectionPort;
import cn.yaoguang.csgoarena.residence.UnavailableResidenceProtection;
import cn.yaoguang.csgoarena.service.*;
import cn.yaoguang.csgoarena.shop.ArenaBuyService;
import cn.yaoguang.csgoarena.shop.ArenaItemLifecycleListener;
import cn.yaoguang.csgoarena.shop.ArenaKitItemListener;
import cn.yaoguang.csgoarena.shop.BuyMenuGui;
import cn.yaoguang.csgoarena.shop.LoadoutManager;
import cn.yaoguang.csgoarena.shop.ShopOpenItemListener;
import cn.yaoguang.csgoarena.shop.WeaponShop;
import cn.yaoguang.csgoarena.storage.RoomTemplateRepositories;
import cn.yaoguang.csgoarena.storage.RoomTemplateRepository;
import cn.yaoguang.csgoarena.storage.StorageConfig;
import cn.yaoguang.csgoarena.tutorial.TutorialManager;
import cn.yaoguang.csgoarena.visual.ArenaNametagService;
import cn.yaoguang.csgoarena.visual.ArenaVisualIntegration;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.UUID;

public final class CsgoArenaPlugin extends JavaPlugin {

    // ── Services (registered to ServicesManager) ──────────────────────────────
    private final CombatContextSnapshot combatContexts = new CombatContextSnapshot();
    private final CombatActionSnapshot  combatActions  = new CombatActionSnapshot();

    // ── Arena runtime ──────────────────────────────────────────────────────────
    private final RoomRegistry     roomRegistry = new RoomRegistry();
    private final ArenaDraftService draftService = new ArenaDraftService(this);
    private ArenaVisualIntegration visualIntegration;
    private ArenaNametagService nametags;
    private cn.yaoguang.csgoarena.visual.ArenaYsmTeamModel ysmTeamModels;
    private cn.yaoguang.csgoarena.listener.ArenaSitListener sitListener;
    private MatchCoordinator       coordinator;
    private BombRuntimeService     bombRuntime;
    private TutorialManager        tutorial;
    private PlayerGuiController    playerGui;
    private AdminGuiController     adminGui;
    private ArenaPlayerListener    arenaListener;
    private ArenaCaptureListener   captureListener;
    private MatchHealthListener     matchHealth;

    // ── Shop / economy / loadout — wired after Bridge enables ─────────────────
    private WeaponShop             shop;
    private BuyMenuGui             buyMenuGui;
    private ArenaBuyService        arenaBuyService;
    private ArenaItemLifecycleListener itemLifecycle;
    private ArenaKitItemListener kitItemListener;
    private WeaponGiverPort weaponGiver;
    private EconomyEventHandler    economyHandler;
    private RoomTemplateRepository roomTemplates;
    private StorageConfig          storageConfig;
    private cn.yaoguang.csgoarena.storage.InventorySnapshotStore inventorySnapshots;
    private cn.yaoguang.csgoarena.storage.FileReconnectTicketStore reconnectTickets;
    private cn.yaoguang.csgoarena.storage.FileStakeLedger stakeLedger;
    private StakeEscrowService stakeEscrows;
    private cn.yaoguang.csgoarena.port.MarketTaxPort marketTax;
    private ArenaPlayerLifecycleService playerLifecycle;
    private OverlayHudSuppressor overlayHud;
    private ArenaSpectatorService spectators;
    private ArenaTrespassService trespass;
    private InventoryLeaseService inventoryLease;
    private ForeignInventoryProbe foreignProbe;
    private ArenaMapEditService mapEdit;

    // ── Lifecycle ──────────────────────────────────────────────────────────────

    @Override
    public void onEnable() {
        saveDefaultConfig();
        storageConfig = StorageConfig.from(getConfig());
        saveResource("arenas.yml", false);
        roomTemplates = RoomTemplateRepositories.open(storageConfig, getDataFolder());
        inventorySnapshots = new cn.yaoguang.csgoarena.storage.InventorySnapshotStore(this);
        reconnectTickets = new cn.yaoguang.csgoarena.storage.FileReconnectTicketStore(
                new File(getDataFolder(), "reconnect-tickets"), getLogger());
        overlayHud = new OverlayHudSuppressor(this);
        spectators = new ArenaSpectatorService(this, roomRegistry);
        trespass = new ArenaTrespassService(this, roomRegistry);
        inventoryLease = new InventoryLeaseService(this, inventorySnapshots);
        nametags = new ArenaNametagService(this);
        ysmTeamModels = cn.yaoguang.csgoarena.visual.ArenaYsmTeamModel.fromConfig(this);
        sitListener = new cn.yaoguang.csgoarena.listener.ArenaSitListener(this, new cn.yaoguang.csgoarena.visual.ArenaGSitHook(getLogger()));
        playerLifecycle = new ArenaPlayerLifecycleService(this, roomRegistry, inventorySnapshots);
        playerLifecycle.setOverlayHud(overlayHud);
        playerLifecycle.setInventoryLease(inventoryLease);
        foreignProbe = new ForeignInventoryProbe(this);
        playerLifecycle.setForeignProbe(foreignProbe);
        playerLifecycle.setNametags(nametags);
        playerLifecycle.setTrespass(trespass);
        getLogger().info("YG-CSGOArena storage mode: " + storageConfig.type()
                + ", published maps=" + roomTemplates.loadAll().size()
                + ", unpublished drafts=" + draftService.listDrafts().size());

        // Register shared combat services so Bridge can look them up
        var sm = getServer().getServicesManager();
        GuildPvpGuard guildPvp = GuildPvpGuard.detect(this);
        playerLifecycle.setGuildPvp(guildPvp);
        if (guildPvp.available()) {
            getLogger().info("PlayerGuild detected; closePvp suspends guild checks in arena.");
        }
        sm.register(CombatContextService.class, combatContexts, this, ServicePriority.Normal);
        sm.register(CombatActionService.class,  combatActions,  this, ServicePriority.Normal);
        sm.register(ArenaAcquisitionPort.class, combatActions, this, ServicePriority.Normal);
        sm.register(cn.yaoguang.csgoarena.port.InventoryLeasePort.class, inventoryLease, this, ServicePriority.Normal);

        // Residence + world protection (pre-existing)
        ResidenceProtectionPort residence = createResidenceProtection();
        var settings = new ProtectionSettings(
                getConfig().getBoolean("residence.protect-block-break", true),
                getConfig().getBoolean("residence.protect-explosions", true),
                getConfig().getBoolean("residence.require-pvp-flag-for-player-damage", true),
                getConfig().getBoolean("residence.fail-closed-on-query-error", true));

        var pm = getServer().getPluginManager();
        pm.registerEvents(new CombatProtectionListener(combatContexts, residence, settings), this);
        pm.registerEvents(new WorldProtectionListener(residence, settings), this);

        // Arena runtime
        visualIntegration = new ArenaVisualIntegration(this, roomRegistry);
        coordinator  = new MatchCoordinator(this, roomRegistry, combatActions);
        mapEdit = new ArenaMapEditService(coordinator.mapLeases());
        coordinator.setCombatContexts(combatContexts);
        marketTax = createMoneyPort(sm);
        coordinator.setMarketTax(marketTax);
        stakeLedger = new cn.yaoguang.csgoarena.storage.FileStakeLedger(
                new File(getDataFolder(), "stakes"), getLogger());
        stakeEscrows = new StakeEscrowService(stakeLedger, marketTax, getLogger());
        stakeEscrows.recoverAtStartup();
        coordinator.setStakeEscrows(stakeEscrows);
        coordinator.setPlayerLifecycle(playerLifecycle);
        coordinator.setSpectators(spectators);
        coordinator.setTrespass(trespass);
        bombRuntime = new BombRuntimeService(roomRegistry,
                roomTemplates instanceof cn.yaoguang.csgoarena.storage.SqlRoomTemplateRepository sql ? sql : null,
                coordinator, this);
        coordinator.setBombRuntime(bombRuntime);
        spectators.setBombRuntime(bombRuntime);
        sm.register(ArenaBombPort.class, bombRuntime, this, ServicePriority.Normal);
        loadConfiguredRooms();
        getServer().getGlobalRegionScheduler().runDelayed(this, task -> {
            if (trespass != null) trespass.reviewAll();
        }, 20L);
        matchHealth  = new MatchHealthListener(this, roomRegistry);
        coordinator.setMatchHealth(matchHealth);
        tutorial     = new TutorialManager(this);
        tutorial.load();

        arenaListener = new ArenaPlayerListener(this, roomRegistry, coordinator);
        captureListener = new ArenaCaptureListener(this);
        playerGui     = new PlayerGuiController(this, roomRegistry, tutorial);
        adminGui      = new AdminGuiController(this, roomRegistry, coordinator, tutorial);

        pm.registerEvents(new cn.yaoguang.csgoarena.listener.OverlayHudChatListener(overlayHud), this);
        pm.registerEvents(arenaListener, this);
        pm.registerEvents(captureListener, this);
        pm.registerEvents(matchHealth,  this);
        pm.registerEvents(new ArenaRoundPlayerListener(this, roomRegistry, coordinator, spectators), this);
        pm.registerEvents(new cn.yaoguang.csgoarena.listener.ArenaSpectatorListener(spectators), this);
        pm.registerEvents(trespass, this);
        pm.registerEvents(new cn.yaoguang.csgoarena.listener.ArenaSiteInventoryListener(this, roomRegistry), this);
        pm.registerEvents(new ArenaRuntimeProtectionListener(this), this);
        pm.registerEvents(sitListener, this);
        sitListener.registerOptionalSitEvents();
        registerPapiExpansion();
        pm.registerEvents(new cn.yaoguang.csgoarena.listener.ArenaFreezeListener(roomRegistry), this);
        pm.registerEvents(new cn.yaoguang.csgoarena.listener.Cs2FallDamageListener(roomRegistry), this);
        pm.registerEvents(new cn.yaoguang.csgoarena.listener.ArenaChatListener(roomRegistry), this);
        pm.registerEvents(playerGui,     this);
        pm.registerEvents(adminGui,      this);

        // /csgo command
        var cmd = getCommand("csgo");
        if (cmd != null) {
            var handler = new CsgoCommand(this, roomRegistry);
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        } else {
            getLogger().severe("Command 'csgo' not found in plugin.yml — /csgo will not work!");
        }

        getLogger().info("YG-CSGOArena enabled: combat context, arena runtime, tutorial, GUI ready.");
    }

    @Override
    public void onDisable() {
        java.util.concurrent.CompletableFuture<Void> shutdown = coordinator == null
                ? java.util.concurrent.CompletableFuture.completedFuture(null)
                : coordinator.shutdown();
        try {
            shutdown.get(10, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception error) {
            getLogger().warning("Arena shutdown did not finish in 10 seconds; site journals stay on disk: "
                    + error.getMessage());
        }
        getServer().getServicesManager().unregisterAll(this);
        if (itemLifecycle != null) itemLifecycle.close();
        if (inventorySnapshots != null) inventorySnapshots.close();
        if (reconnectTickets != null) reconnectTickets.close();
        if (stakeLedger != null) stakeLedger.close();
        if (roomTemplates instanceof AutoCloseable closeable) {
            try { closeable.close(); }
            catch (Exception e) { getLogger().warning("Failed to close CSGO storage: " + e.getMessage()); }
        }
    }

    /**
     * Called by TACZServerBridge after it registers its {@link WeaponGiverPort}
     * implementation. Wires up the weapon shop, loadout manager, buy-menu GUI,
     * and economy event handler — all of which require a live weapon giver.
     *
     * <p>Safe to call from {@code onEnable()} of a soft-depend plugin; all
     * dependencies (coordinator, roomRegistry, shop) are already initialised.
     */
    public void injectWeaponGiver(WeaponGiverPort giver) {
        this.weaponGiver = giver;
        var pm = getServer().getPluginManager();

        // WeaponShop loads shop.yml and uses the giver to extract gun IDs
        shop = new WeaponShop(this);
        shop.setWeaponGiver(giver);
        shop.reload();

        // LoadoutManager uses shop for default knife/pistol per team
        var loadout = new LoadoutManager(this, shop, giver);
        coordinator.setLoadout(loadout);
        playerLifecycle.setLoadout(loadout);

        arenaBuyService = new ArenaBuyService(roomRegistry, shop, giver, this);
        coordinator.setBuyService(arenaBuyService);
        getServer().getServicesManager().register(ArenaBuyPort.class, arenaBuyService, this, ServicePriority.Normal);

        // BuyMenuGui remains registered as the legacy fallback during migration
        buyMenuGui = new BuyMenuGui(this, roomRegistry, shop, giver);
        pm.registerEvents(buyMenuGui, this);
        pm.registerEvents(new ShopOpenItemListener(this, roomRegistry, buyMenuGui), this);

        // EconomyEventHandler tracks attacker→kill rewards and TK penalties
        economyHandler = new EconomyEventHandler(roomRegistry, shop);
        pm.registerEvents(economyHandler, this);

        itemLifecycle = new ArenaItemLifecycleListener(this, roomRegistry, shop, giver);
        pm.registerEvents(itemLifecycle, this);
        kitItemListener = new ArenaKitItemListener(this, roomRegistry, giver);
        pm.registerEvents(kitItemListener, this);

        getLogger().info("YG-CSGOArena: WeaponGiverPort injected — shop, loadout, buy-menu, economy active.");
    }

    public void saveMapPoint(String arenaId, String point, String world,
                             double x, double y, double z, float yaw, float pitch) {
        savePointToSql(arenaId, point, world, x, y, z, yaw, pitch, 0.0);
    }

    public void saveBombSite(String arenaId, String world, String site,                             double x, double y, double z, double radius) {
        savePointToSql(arenaId, site, world, x, y, z, 0.0f, 0.0f, Math.max(1.0, radius));
    }

    private void savePointToSql(String arenaId, String point, String world,
                                double x, double y, double z, float yaw, float pitch, double radius) {
        if (roomTemplates instanceof cn.yaoguang.csgoarena.storage.SqlRoomTemplateRepository sql) {
            sql.database().execute(() -> sql.savePoint(arenaId, point, world, x, y, z, yaw, pitch, radius))
                    .exceptionally(error -> {
                        getLogger().severe("Failed to save arena point " + arenaId + "/" + point + ": " + error.getMessage());
                        return null;
                    });
        }
    }

    public boolean createRoom(String arenaId, String world, int minPlayers,
                              int maxPlayers, int targetWins) {
        return createRoomReason(arenaId, arenaId, world, minPlayers, maxPlayers, targetWins,
                cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode.DEFUSAL, true, true, 0L, null) == null;
    }

    public boolean createRoom(String arenaId, String world, int minPlayers,
                              int maxPlayers, int targetWins,
                              cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode mode,
                              boolean allowMidJoin, boolean allowSpectate,
                              long stakeAmount, UUID ownerId) {
        return createRoomReason(arenaId, arenaId, world, minPlayers, maxPlayers, targetWins,
                mode, allowMidJoin, allowSpectate, stakeAmount, ownerId) == null;
    }

    public boolean createRoom(String arenaId, String displayName, String world, int minPlayers,
                              int maxPlayers, int targetWins,
                              cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode mode,
                              boolean allowMidJoin, boolean allowSpectate,
                              long stakeAmount, UUID ownerId) {
        return createRoomReason(arenaId, displayName, world, minPlayers, maxPlayers, targetWins,
                mode, allowMidJoin, allowSpectate, stakeAmount, ownerId) == null;
    }

    /** {@code null} means the room was created; otherwise a player-facing reason. */
    public String createRoomReason(String arenaId, String displayName, String world, int minPlayers,
                                   int maxPlayers, int targetWins,
                                   cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode mode,
                                   boolean allowMidJoin, boolean allowSpectate,
                                   long stakeAmount, UUID ownerId) {
        if (roomRegistry.allRooms().stream().anyMatch(s -> s.def().id().equalsIgnoreCase(arenaId))) {
            return "房间ID已存在";
        }
        var template = resolvePublishedTemplate(world);
        if (template.isEmpty()) {
            return "没有已发布的地图模板，请让管理员先发布地图";
        }
        var published = template.get();
        String mapId = published.mapTemplateId();
        String bounds = published.boundsSpec();
        String tZone = published.tBuyzoneSpec();
        String ctZone = published.ctBuyzoneSpec();
        boolean midJoin = stakeAmount > 0 ? false : allowMidJoin;
        final cn.yaoguang.csgoarena.domain.RoomDefinition definition;
        try {
            definition = new cn.yaoguang.csgoarena.domain.RoomDefinition(
                    arenaId, displayName, mapId, minPlayers, maxPlayers, targetWins, mode, midJoin, allowSpectate, stakeAmount,
                    bounds, tZone, ctZone);
        } catch (IllegalArgumentException ex) {
            getLogger().warning("Invalid arena '" + arenaId + "': " + ex.getMessage());
            return ex.getMessage() == null ? "房间规则无效" : ex.getMessage();
        }
        try {
            if (ownerId == null && roomTemplates != null) roomTemplates.save(definition);
            var session = coordinator.openRoom(UUID.randomUUID(), definition, ownerId);
            if (ownerId != null) {
                session.addParticipant(ownerId, cn.yaoguang.csgoarena.domain.Team.CT);
                if (playerLifecycle != null) playerLifecycle.enterMatchZone(ownerId);
            }
            return null;
        } catch (IllegalArgumentException | IllegalStateException ex) {
            getLogger().warning("Failed to create arena '" + arenaId + "': " + ex.getMessage());
            return ex.getMessage() == null ? "创建房间失败" : ex.getMessage();
        }
    }

    private java.util.Optional<cn.yaoguang.csgoarena.domain.RoomDefinition> resolvePublishedTemplate(String world) {
        if (roomTemplates == null || world == null || world.isBlank()) return java.util.Optional.empty();
        var template = roomTemplates.find(world);
        if (template.isPresent()) return template;
        return roomTemplates.loadAll().stream()
                .filter(d -> d.id().equalsIgnoreCase(world) || d.mapTemplateId().equalsIgnoreCase(world))
                .findFirst();
    }

    public String updateOwnedRoom(java.util.UUID ownerId, String displayName, String world, int minPlayers,
                                  int maxPlayers, int targetWins,
                                  cn.yaoguang.csgoarena.domain.RoomDefinition.GameMode mode,
                                  boolean allowMidJoin, boolean allowSpectate, long stakeAmount,
                                  boolean friendlyFire) {
        var session = roomRegistry.findByPlayer(ownerId).orElse(null);
        if (session == null) return "你不在房间中";
        if (!session.isOwner(ownerId)) return "只有房主可以修改规则";
        if (session.state() != cn.yaoguang.csgoarena.domain.RoomState.LOBBY) return "比赛已开始，无法修改规则";
        if (session.activeCount() > maxPlayers) return "当前人数超过新的人数上限";
        var template = resolvePublishedTemplate(world);
        String mapId = template.map(cn.yaoguang.csgoarena.domain.RoomDefinition::mapTemplateId)
                .orElse(session.def().mapTemplateId());
        String bounds = template.map(cn.yaoguang.csgoarena.domain.RoomDefinition::boundsSpec)
                .orElse(session.def().boundsSpec());
        String tZone = template.map(cn.yaoguang.csgoarena.domain.RoomDefinition::tBuyzoneSpec)
                .orElse(session.def().tBuyzoneSpec());
        String ctZone = template.map(cn.yaoguang.csgoarena.domain.RoomDefinition::ctBuyzoneSpec)
                .orElse(session.def().ctBuyzoneSpec());
        boolean midJoin = stakeAmount > 0 ? false : allowMidJoin;
        try {
            var base = new cn.yaoguang.csgoarena.domain.RoomDefinition(
                    session.def().id(), displayName, mapId, minPlayers, maxPlayers, targetWins, mode,
                    midJoin, allowSpectate, stakeAmount, bounds, tZone, ctZone);
            session.replaceDefinition(new cn.yaoguang.csgoarena.domain.RoomDefinition(
                    base.id(), base.displayName(), base.mapTemplateId(), base.minPlayers(), base.maxPlayers(),
                    base.rules().withFriendlyFire(friendlyFire), base.gameMode(), base.allowMidJoin(),
                    base.allowSpectate(), base.stakeAmount(), base.officialRewardFallback(),
                    base.boundsSpec(), base.tBuyzoneSpec(), base.ctBuyzoneSpec()));
            return null;
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return ex.getMessage() == null ? "规则无效" : ex.getMessage();
        }
    }

    public boolean applyFriendlyFire(java.util.UUID ownerId, boolean friendlyFire) {
        var session = roomRegistry.findByPlayer(ownerId).orElse(null);
        if (session == null || session.state() != cn.yaoguang.csgoarena.domain.RoomState.LOBBY) return false;
        var def = session.def();
        if (def.rules().friendlyFire() == friendlyFire) return true;
        session.replaceDefinition(new cn.yaoguang.csgoarena.domain.RoomDefinition(
                def.id(), def.displayName(), def.mapTemplateId(), def.minPlayers(), def.maxPlayers(),
                def.rules().withFriendlyFire(friendlyFire), def.gameMode(), def.allowMidJoin(),
                def.allowSpectate(), def.stakeAmount(), def.officialRewardFallback(),
                def.boundsSpec(), def.tBuyzoneSpec(), def.ctBuyzoneSpec()));
        return true;
    }

    public boolean deleteRoom(String arenaId) {
        return deleteMap(arenaId) == null;
    }

    /**
     * Deletes a published map template and its unpublished draft. Live matches
     * using the map must be closed first. Players waiting in a room stay where
     * they are — the room is closed, they are not teleported to a lobby.
     *
     * @return {@code null} on success, otherwise a player-facing reason
     */
    public String deleteMap(String arenaId) {
        if (arenaId == null || arenaId.isBlank()) return "地图ID无效";
        String id = arenaId.trim();
        boolean found = roomTemplates != null && roomTemplates.find(id).isPresent();
        if (draftService != null && draftService.listDrafts().stream()
                .anyMatch(draft -> draft.id().equalsIgnoreCase(id))) {
            found = true;
        }
        for (RoomSession session : java.util.List.copyOf(roomRegistry.allRooms())) {
            if (!session.def().id().equalsIgnoreCase(id)
                    && !session.def().mapTemplateId().equalsIgnoreCase(id)) continue;
            found = true;
            if (MapDeletePolicy.blocksDelete(session.state())) {
                return "该地图有正在进行的对局，请先关闭房间";
            }
            if (coordinator != null) coordinator.closeRoom(session.id());
        }
        if (!found) return "找不到地图";
        if (draftService != null) draftService.delete(id);
        if (roomTemplates != null) roomTemplates.delete(id);
        loadConfiguredRooms();
        return null;
    }

    public int reloadConfiguredRooms() {
        loadConfiguredRooms();
        return roomRegistry.size();
    }

    /** Refreshes bounds/buyzones on lobby rooms after a map republish. Live matches stay frozen. */
    public int refreshLobbyRoomsFromPublished(String mapTemplateId) {
        if (roomTemplates == null || mapTemplateId == null || mapTemplateId.isBlank()) return 0;
        var published = roomTemplates.find(mapTemplateId).orElse(null);
        if (published == null) return 0;
        int refreshed = 0;
        for (RoomSession session : java.util.List.copyOf(roomRegistry.allRooms())) {
            if (!session.def().mapTemplateId().equalsIgnoreCase(mapTemplateId)
                    && !session.def().id().equalsIgnoreCase(mapTemplateId)) continue;
            if (!PublishedMapRefresh.canRefresh(session.state())) continue;
            try {
                session.replaceDefinition(PublishedMapRefresh.overlayGeometry(session.def(), published));
                refreshed++;
            } catch (IllegalStateException ignored) {
            }
        }
        if (trespass != null) trespass.refreshPublishedSites();
        return refreshed;
    }

    private void loadConfiguredRooms() {
        if (coordinator == null || roomTemplates == null) return;
        java.util.Set<String> templateIds = new java.util.HashSet<>();
        for (var definition : roomTemplates.loadAll()) {
            templateIds.add(definition.id().toLowerCase(java.util.Locale.ROOT));
        }
        for (var session : java.util.List.copyOf(roomRegistry.allRooms())) {
            if (session.ownerId().isPresent() || session.activeCount() > 0) continue;
            if (session.state() != cn.yaoguang.csgoarena.domain.RoomState.LOBBY
                    && session.state() != cn.yaoguang.csgoarena.domain.RoomState.CREATED) continue;
            if (!templateIds.contains(session.def().id().toLowerCase(java.util.Locale.ROOT))) continue;
            getLogger().info("Closing leftover template room '" + session.def().id()
                    + "' so players can create rooms from the published map.");
            coordinator.closeRoom(session.id());
        }
        if (trespass != null) trespass.refreshPublishedSites();
    }

    public void cleanupArenaDrops(UUID roomId) {
        if (itemLifecycle == null) return;
        String boundsSpec = roomRegistry.find(roomId)
                .map(session -> session.def().boundsSpec())
                .orElse("");
        itemLifecycle.cleanupRoom(roomId, boundsSpec);
    }

    public RoomRegistry          getRoomRegistry()  { return roomRegistry; }
    public MatchCoordinator      getCoordinator()   { return coordinator; }
    public TutorialManager       getTutorial()      { return tutorial; }
    public PlayerGuiController   getPlayerGui()     { return playerGui; }
    public AdminGuiController    getAdminGui()      { return adminGui; }
    public ArenaDraftService     getDraftService()  { return draftService; }
    public ArenaVisualIntegration getVisualIntegration() { return visualIntegration; }
    public ArenaNametagService getNametags() { return nametags; }
    public cn.yaoguang.csgoarena.visual.ArenaYsmTeamModel getYsmTeamModels() { return ysmTeamModels; }
    public cn.yaoguang.csgoarena.listener.ArenaSitListener getSitListener() { return sitListener; }
    public ArenaPlayerListener   getArenaListener() { return arenaListener; }
    public ArenaCaptureListener  getCaptureListener() { return captureListener; }
    public BombRuntimeService    getBombRuntime() { return bombRuntime; }
    public WeaponShop            getShop()          { return shop; }
    public BuyMenuGui          getBuyMenuGui()    { return buyMenuGui; }
    public ArenaBuyService     getArenaBuyService() { return arenaBuyService; }
    public cn.yaoguang.csgoarena.storage.InventorySnapshotStore getInventorySnapshots() { return inventorySnapshots; }
    public cn.yaoguang.csgoarena.port.ReconnectPort getReconnectTickets() { return reconnectTickets; }
    public StakeEscrowService getStakeEscrows() { return stakeEscrows; }
    public cn.yaoguang.csgoarena.port.MarketTaxPort getMarketTax() { return marketTax; }
    public ArenaPlayerLifecycleService getPlayerLifecycle() { return playerLifecycle; }
    public OverlayHudSuppressor getOverlayHud() { return overlayHud; }
    public ArenaSpectatorService getSpectators() { return spectators; }
    public ArenaTrespassService getTrespass() { return trespass; }
    public InventoryLeaseService getInventoryLease() { return inventoryLease; }
    public ForeignInventoryProbe getForeignProbe() { return foreignProbe; }
    public ArenaMapEditService getMapEdit() { return mapEdit; }
    public WeaponGiverPort getWeaponGiver() { return weaponGiver; }
    public ArenaItemLifecycleListener getItemLifecycle() { return itemLifecycle; }
    public cn.yaoguang.csgoarena.storage.RoomTemplateRepository getRoomTemplates() { return roomTemplates; }

    public ArenaClientPort     getArenaClientPort() {
        var registration = getServer().getServicesManager().getRegistration(ArenaClientPort.class);
        return registration == null ? null : registration.getProvider();
    }

    // ── Internal ──────────────────────────────────────────────────────────────

    private void registerPapiExpansion() {
        if (!getServer().getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            getLogger().warning("[Arena] PlaceholderAPI 未安装：Velocity TAB 无法读取 %csgo_in_match%，请在 CSGO 后端装 PAPI + TAB-Bridge。");
            return;
        }
        try {
            Class<?> type = Class.forName("cn.yaoguang.csgoarena.visual.ArenaPapiExpansion");
            Object expansion = type.getConstructor(CsgoArenaPlugin.class).newInstance(this);
            boolean ok = Boolean.TRUE.equals(type.getMethod("register").invoke(expansion));
            getLogger().info("[Arena] PlaceholderAPI %csgo_in_match% "
                    + (ok ? "已注册。请在 Velocity TAB 的 config.yml 设置 scoreboard-teams.invisible-nametags: \"%csgo_in_match%=yes\""
                    : "注册失败"));
        } catch (Throwable error) {
            getLogger().warning("[Arena] PlaceholderAPI expansion skipped: " + error.getMessage());
        }
    }

    private ResidenceProtectionPort createResidenceProtection() {
        if (!getConfig().getBoolean("residence.enabled", true))
            return new UnavailableResidenceProtection();
        if (!getServer().getPluginManager().isPluginEnabled("Residence")) {
            getLogger().warning("Residence not installed; Residence-specific protection unavailable.");
            return new UnavailableResidenceProtection();
        }
        return ReflectiveResidenceProtection.create(getLogger());
    }

    /**
     * Picks the money backend from {@code economy-provider}: auto (YG-MarketTax, then Vault,
     * then none), markettax, vault or none. With none, official matches pay no rewards and
     * stake rooms are disabled.
     */
    private cn.yaoguang.csgoarena.port.MarketTaxPort createMoneyPort(org.bukkit.plugin.ServicesManager sm) {
        String provider = getConfig().getString("economy-provider", "auto").trim().toLowerCase(java.util.Locale.ROOT);
        var pm = getServer().getPluginManager();
        if ((provider.equals("auto") || provider.equals("markettax")) && pm.isPluginEnabled("YG-MarketTax")) {
            try {
                getLogger().info("Money backend: YG-MarketTax");
                return new ServicesMarketTaxBridge(sm);
            } catch (LinkageError | RuntimeException error) {
                getLogger().warning("YG-MarketTax present but API mismatch: " + error);
            }
        }
        if ((provider.equals("auto") || provider.equals("vault")) && pm.isPluginEnabled("Vault")) {
            try {
                var gateway = cn.yaoguang.csgoarena.service.VaultEconomyGateway.create(sm);
                if (gateway != null) {
                    getLogger().info("Money backend: Vault (" + gateway.providerName() + ")");
                    return new cn.yaoguang.csgoarena.service.VaultMarketTaxPort(gateway,
                            new File(getDataFolder(), "vault-economy-ledger.tsv").toPath(), getLogger());
                }
                getLogger().warning("Vault is enabled but no economy plugin is registered with it.");
            } catch (LinkageError | RuntimeException error) {
                getLogger().warning("Vault economy unavailable: " + error);
            }
        }
        getLogger().warning("No money backend (economy-provider=" + provider
                + "): official matches pay no rewards and stake rooms are disabled.");
        return new cn.yaoguang.csgoarena.service.NoRewardMarketTaxPort();
    }

}
