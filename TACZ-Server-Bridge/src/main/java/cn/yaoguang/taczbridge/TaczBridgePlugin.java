package cn.yaoguang.taczbridge;

import cn.yaoguang.taczbridge.command.GunCommand;
import cn.yaoguang.taczbridge.crafting.WorkbenchProfileStore;
import cn.yaoguang.taczbridge.crafting.WorkbenchRecipeStore;
import cn.yaoguang.taczbridge.crafting.WorkbenchSessionStore;
import cn.yaoguang.taczbridge.cs2data.Cs2WeaponRegistry;
import cn.yaoguang.taczbridge.damage.GunDamageResolver;
import cn.yaoguang.taczbridge.item.AttachmentMetadataStore;
import cn.yaoguang.taczbridge.item.GunAmmoStore;
import cn.yaoguang.taczbridge.item.GunRegistry;
import cn.yaoguang.taczbridge.integration.ArenaCombatGate;
import cn.yaoguang.taczbridge.integration.CombatGate;
import cn.yaoguang.taczbridge.integration.PermissiveCombatGate;
import cn.yaoguang.taczbridge.integration.RestrictedItemAcquisitionGate;
import cn.yaoguang.taczbridge.integration.GSitHook;
import cn.yaoguang.taczbridge.listener.CreativeSlotListener;
import cn.yaoguang.taczbridge.listener.DefuseLockListener;
import cn.yaoguang.taczbridge.listener.FirearmDamageListener;
import cn.yaoguang.taczbridge.listener.FootstepBroadcaster;
import cn.yaoguang.taczbridge.listener.PlayerJoinListener;
import cn.yaoguang.taczbridge.listener.ProxyGunMendingListener;
import cn.yaoguang.taczbridge.listener.ProxyItemNameListener;
import cn.yaoguang.taczbridge.listener.ArenaMovementTracker;
import cn.yaoguang.taczbridge.listener.WeaponMoveSpeedListener;
import cn.yaoguang.taczbridge.movement.WalkState;
import cn.yaoguang.taczbridge.objective.C4TerrainDestruction;
import cn.yaoguang.taczbridge.protection.ResidenceProtection;
import cn.yaoguang.taczbridge.listener.WorkbenchPlaceListener;
import cn.yaoguang.taczbridge.network.TaczChannels;
import cn.yaoguang.taczbridge.network.TaczClientPresenceService;
import cn.yaoguang.taczbridge.network.TaczMux;
import cn.yaoguang.taczbridge.network.TaczShootHandler;
import cn.yaoguang.taczbridge.network.WorkbenchCraftHandler;
import cn.yaoguang.taczbridge.throwables.SmokeVolumeService;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * TACZServerBridge — Folia compatibility layer for TACZ Fabric clients.
 *
 * <p>Solves two problems:
 * <ol>
 *   <li><b>Creative-slot disconnect</b>: injects a Netty handler that silently
 *       swallows the DecoderException that fires when a TACZ item is placed
 *       into the creative inventory (unknown registry ID on this Paper/Folia
 *       server).</li>
 *   <li><b>C2S gun packets</b>: registers Bukkit plugin-message listeners for
 *       TACZ custom-payload channels so that shoot, reload and other gun actions
 *       reach the server and apply real damage via EntityDamageByEntityEvent.</li>
 * </ol>
 *
 * <p>Also provides vanilla proxy gun items (via {@link cn.yaoguang.taczbridge.item.ProxyGunFactory})
 * that carry TACZ gun data in their {@code minecraft:custom_data} component.
 * These items are recognised by the patched TACZ Fabric mod and render
 * correctly via a resource-pack {@code custom_model_data} override, eliminating
 * all protocol incompatibilities caused by unknown TACZ registry IDs.
 */
public final class TaczBridgePlugin extends JavaPlugin {

    private boolean debug;
    private int c4FuseTicks;
    private int c4PlantTicks;
    private int c4DefuseTicks;
    private int c4DefuseKitTicks;
    private double c4SiteRadius;
    private TaczClientPresenceService taczClients;
    private TaczShootHandler shootHandler;
    private GunRegistry gunRegistry;
    private GunDamageResolver damageResolver;
    private cn.yaoguang.taczbridge.damage.GunBalance gunBalance;
    private volatile byte[] gunNumbers;
    private Cs2WeaponRegistry cs2Weapons;
    private GunAmmoStore ammoStore;
    private AttachmentMetadataStore attachmentMetadata;
    private CombatGate combatGate;
    private RestrictedItemAcquisitionGate acquisitionGate;
    private WorkbenchSessionStore workbenchSessions;
    private WorkbenchRecipeStore workbenchRecipes;
    private WorkbenchProfileStore workbenchProfiles;
    private SmokeVolumeService smokeVolumes;
    private cn.yaoguang.taczbridge.throwables.FireService fires;
    private cn.yaoguang.taczbridge.throwables.DecoyService decoys;
    private C4TerrainDestruction terrainDestruction;
    private GSitHook gsitHook;
    private WeaponMoveSpeedListener moveSpeed;
    private ArenaMovementTracker movementTracker;
    private WalkState walkState;
    private PlayerJoinListener joinListener;
    private int customPayloadPacketId = cn.yaoguang.taczbridge.network.CustomPayloadPacketId.UNKNOWN;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        debug = getConfig().getBoolean("debug", false);
        c4FuseTicks = Math.max(20, getConfig().getInt("c4.fuse-seconds", 40) * 20);
        c4PlantTicks = Math.max(20, (int) Math.round(getConfig().getDouble("c4.plant-seconds", 3.2) * 20));
        c4DefuseTicks = Math.max(20, (int) Math.round(getConfig().getDouble("c4.defuse-seconds", 10) * 20));
        c4DefuseKitTicks = Math.max(20, (int) Math.round(getConfig().getDouble("c4.defuse-kit-seconds", 5) * 20));
        c4SiteRadius = Math.max(1.0, getConfig().getDouble("c4.site-radius", 5.0));

        gunRegistry = new GunRegistry(this);
        damageResolver = new GunDamageResolver(this);
        gunBalance = new cn.yaoguang.taczbridge.damage.GunBalance(this, damageResolver);
        cs2Weapons = Cs2WeaponRegistry.load(this);
        ammoStore = new GunAmmoStore(this);
        attachmentMetadata = new AttachmentMetadataStore(this);
        cn.yaoguang.taczbridge.item.ProxyGunFactory.setBuiltinLookup(gunId -> {
            AttachmentMetadataStore.GunProfile gun = attachmentMetadata.gun(gunId);
            return gun == null ? java.util.Map.of() : gun.builtin();
        });
        workbenchSessions = new WorkbenchSessionStore();
        workbenchRecipes = new WorkbenchRecipeStore(this);
        workbenchProfiles = new WorkbenchProfileStore(this);
        smokeVolumes = new SmokeVolumeService(this);
        fires = new cn.yaoguang.taczbridge.throwables.FireService(this);
        decoys = new cn.yaoguang.taczbridge.throwables.DecoyService(this);
        terrainDestruction = new C4TerrainDestruction(this,
                ResidenceProtection.create(getLogger(), getServer().getPluginManager().isPluginEnabled("Residence")),
                C4TerrainDestruction.Settings.from(getConfig()));
        gsitHook = new GSitHook();
        getLogger().info("TACZServerBridge: GSit crawl integration "
                + (gsitHook.isAvailable() ? "enabled" : "unavailable; using TACZ pose only") + ".");
        combatGate = getServer().getPluginManager().isPluginEnabled("YG-CSGOArena")
                ? new ArenaCombatGate(this) : new PermissiveCombatGate();
        if (combatGate instanceof ArenaCombatGate) ArenaCombatGate.useServerTimes(c4PlantTicks, c4DefuseTicks, c4DefuseKitTicks);
        acquisitionGate = new RestrictedItemAcquisitionGate(this);
        taczClients = new TaczClientPresenceService();
        shootHandler = new TaczShootHandler(this);
        var workbenchCraftHandler = new WorkbenchCraftHandler(
                this, workbenchSessions, workbenchRecipes, acquisitionGate);
        shootHandler.setCraftHandler(workbenchCraftHandler);

        // ── Netty handlers: pre-decoder interceptor + exception guard ─────────
        customPayloadPacketId = detectCustomPayloadPacketId();
        joinListener = new PlayerJoinListener(this);
        getServer().getPluginManager().registerEvents(joinListener, this);

        // ── Creative slot: replace TaczBridgeProxy stub with correct CMD ──────
        getServer().getPluginManager().registerEvents(new CreativeSlotListener(this, acquisitionGate), this);
        getServer().getPluginManager().registerEvents(new ProxyItemNameListener(), this);

        // ── Firearm authoritative damage: cancel vanilla armor/enchant re-mitigation ──
        getServer().getPluginManager().registerEvents(new DefuseLockListener(shootHandler), this);
        getServer().getPluginManager().registerEvents(new FirearmDamageListener(
                entity -> entity instanceof org.bukkit.entity.Player victim && combatGate.isManaged(victim), gunBalance), this);
        getServer().getPluginManager().registerEvents(new cn.yaoguang.taczbridge.movement.HitMomentum(player -> combatGate.isManaged(player)), this);
        getServer().getPluginManager().registerEvents(new ProxyGunMendingListener(this), this);
        walkState = new WalkState();
        moveSpeed = new WeaponMoveSpeedListener(this);
        getServer().getPluginManager().registerEvents(moveSpeed, this);
        movementTracker = new ArenaMovementTracker(this);
        getServer().getPluginManager().registerEvents(movementTracker, this);
        getServer().getPluginManager().registerEvents(new FootstepBroadcaster(this), this);

        // ── 工作台代理方块: 屏障 + ItemDisplay 放置/破坏 ──────────────────────
        getServer().getPluginManager().registerEvents(
                new WorkbenchPlaceListener(this, workbenchSessions, workbenchProfiles), this);

        // ── Bukkit plugin-message channels for all TACZ C2S packets ──────────────
        var messenger = getServer().getMessenger();
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_SHOOT,          shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_RELOAD,         shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_CANCEL_RELOAD,  shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_DRAW_GUN,       shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_AIM,            shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_PLAYER_ZOOM,    shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_BOLT,           shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_FIRE_SELECT,    shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_MELEE,          shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_LR_MELEE,       shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_LR_THROW,       shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_SYNC_TIMESTAMP, shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_PLAYER_REFIT, shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_UNLOAD_ATTACHMENT, shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_BOMB_PLANT,       shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_BOMB_CANCEL_PLANT, shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_BOMB_DEFUSE,      shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_BOMB_CANCEL_DEFUSE, shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_CRAWL,          shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_CRAFT, workbenchCraftHandler);
        // The clients open the page of the matches with their key only where this one is listened to.
        if (getServer().getPluginManager().getPlugin("YG-CSGOArena") != null) {
            messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_CSGO_ACTION, shootHandler);
        }
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_CSGO_WALK, shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_SHOT_AIM, shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_CSGO_USE, shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_CSGO_PIN, shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_CSGO_PING, shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_CSGO_RADIO, shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_CSGO_SILENCER, shootHandler);
        messenger.registerIncomingPluginChannel(this, TaczChannels.C2S_PROXY_LASER_COLOR, shootHandler);

        // ── Outgoing S2C channels ─────────────────────────────────────────────
        // tacz:mux carries every S2C body for current clients (one register slot).
        // The per-packet channels stay so a client that has not updated still receives them.
        messenger.registerOutgoingPluginChannel(this, TaczMux.CHANNEL);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_GUN_NUMBERS);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_GUN_SHOOT);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_GUN_FIRE);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_GUN_HURT);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_GUN_KILL);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_GUN_RELOAD);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_GUN_DRAW);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_GUN_MELEE);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_ACTION_TIMELINE);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_GUN_FIRE_SELECT);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_SOUND);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_SYNC_BASE_TIMESTAMP);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_REFRESH_REFIT_SCREEN);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_OPEN_WORKBENCH);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CRAFT);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CSGO_SNAPSHOT);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CSGO_MATCH_HUD);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CSGO_KILL);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CSGO_MATCH_DETAILS);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CSGO_CALLS);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CSGO_DAMAGE);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CSGO_MATES);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CSGO_FLASH_SEEN);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CSGO_HURT_FROM);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CSGO_PING);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CSGO_SHOP_DETAILS);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CSGO_RADAR);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CSGO_RADAR_MAP);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CSGO_RADAR_PAGE);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CSGO_REFUNDS);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CSGO_RESULT);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CSGO_MONEY);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CSGO_ROOM);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_BRIDGE_BALLISTIC_TRAIL);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_BRIDGE_THROWABLE_STATE);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_BOMB_STATE_V1);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_BOMB_PLANT_STATE);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CORPSE_V1);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_SMOKE_VOLUME_V1);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_SMOKE_CELLS);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_FIRE);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_CS2_FLASH_V1);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_BRIDGE_BLOCK_IMPACTS);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_SYNC_GUNPACK);
        messenger.registerOutgoingPluginChannel(this, TaczChannels.S2C_SYNC_GUNPACK_CHUNK);

        // ── Commands ──────────────────────────────────────────────────────────
        var gunCmd = new GunCommand(this);
        var cmd = getCommand("taczgun");
        if (cmd != null) {
            cmd.setExecutor(gunCmd);
            cmd.setTabCompleter(gunCmd);
        }

        // ── WeaponGiverPort: register + inject into Arena（优雅降级）─────────────
        // 仅当 YG-CSGOArena 已加载时才触碰 Arena 硬类型：所有耦合封装在 ArenaIntegration，
        // JVM 惰性解析 invokestatic 目标 → Arena 缺失/过期时本 Bridge 主类仍可正常加载，
        // 跳过发枪集成并记警告，而非整插件 NoClassDefFoundError 加载失败（历史坑）。
        if (getServer().getPluginManager().getPlugin("YG-CSGOArena") != null) {
            cn.yaoguang.taczbridge.integration.ArenaIntegration.wire(this);
        } else {
            getLogger().warning("TACZServerBridge: YG-CSGOArena not present; "
                    + "weapon-giver integration disabled (other features unaffected).");
        }

        getLogger().info("TACZServerBridge enabled (debug=" + debug + ").");
    }

    @Override
    public void onDisable() {
        shutdownStep("walk state", walkState == null ? null : walkState::clearAll);
        shutdownStep("weapons", shootHandler == null ? null : shootHandler::close);
        shutdownStep("smoke", smokeVolumes == null ? null : smokeVolumes::close);
        shutdownStep("workbench", workbenchSessions == null ? null : workbenchSessions::clear);
        shutdownStep("crawling", gsitHook == null ? null : gsitHook::clearAll);
        // Netty handlers outlive the plugin otherwise: they would keep the old class loader
        // alive and, on a plugin reload, block the new instance from installing its own.
        shutdownStep("network hooks", joinListener == null ? null : joinListener::uninjectAll);
        getServer().getMessenger().unregisterIncomingPluginChannel(this);
        getServer().getMessenger().unregisterOutgoingPluginChannel(this);
        getLogger().info("TACZServerBridge disabled.");
    }

    /** Every step on its own, so that one failure cannot leave the network hooks behind. */
    private void shutdownStep(String name, Runnable step) {
        if (step == null) return;
        try {
            step.run();
        } catch (RuntimeException | LinkageError error) {
            getLogger().warning("TACZServerBridge shutdown: closing " + name + " failed: " + error);
        }
    }

    public boolean isDebug() { return debug; }

    /** Play-phase serverbound custom-payload packet id, or {@code CustomPayloadPacketId.UNKNOWN}. */
    public int getCustomPayloadPacketId() { return customPayloadPacketId; }

    private int detectCustomPayloadPacketId() {
        var result = cn.yaoguang.taczbridge.network.CustomPayloadPacketId.detect(
                getServer().getClass().getClassLoader(), getClass().getClassLoader());
        if (result.reliable()) {
            getLogger().info("TACZServerBridge: custom-payload packet id " + result.packetId()
                    + " (from " + result.source() + ").");
            if (debug && !result.problems().isEmpty()) {
                getLogger().info("TACZServerBridge: packet id detection notes: " + result.problems());
            }
        } else {
            getLogger().warning("TACZServerBridge: could not determine the custom-payload packet id "
                    + result.problems() + "; TACZ payloads are matched by channel name only.");
        }
        return result.packetId();
    }
    public int getC4FuseTicks() { return c4FuseTicks; }
    public int getC4PlantTicks() { return c4PlantTicks; }
    public int getC4DefuseTicks(boolean kit) { return kit ? c4DefuseKitTicks : c4DefuseTicks; }
    public double getC4SiteRadius() { return c4SiteRadius; }

    /** Returns the shared {@link TaczShootHandler} used by both Bukkit messaging and the pre-decoder. */
    public TaczShootHandler getShootHandler() { return shootHandler; }

    public WeaponMoveSpeedListener getMoveSpeed() { return moveSpeed; }

    public ArenaMovementTracker getMovementTracker() { return movementTracker; }

    public WalkState walkState() { return walkState; }

    /** Returns the gun registry that maps gun IDs to CustomModelData values. */
    public GunRegistry getGunRegistry() { return gunRegistry; }

    /** Returns the per-gun damage profile resolver (loaded from gun_damage.yml). */
    public GunDamageResolver getDamageResolver() { return damageResolver; }

    /** Guns against players outside of a match (loaded from gun_balance.yml). */
    public cn.yaoguang.taczbridge.damage.GunBalance getGunBalance() { return gunBalance; }

    /** CS2 v3 weapon table. Unmapped gun IDs still use YAML. */
    public Cs2WeaponRegistry getCs2Weapons() { return cs2Weapons; }

    /** Returns the per-gun ammo/reload profile store (loaded from gun_ammo.yml). */
    public GunAmmoStore getAmmoStore() { return ammoStore; }

    /** Returns the Arena action gate used before TACZ gameplay side effects. */
    public CombatGate getCombatGate() { return combatGate; }

    public RestrictedItemAcquisitionGate getAcquisitionGate() { return acquisitionGate; }

    /** Returns authoritative attachment identities, types, and gun compatibility. */
    public AttachmentMetadataStore getAttachmentMetadata() { return attachmentMetadata; }

    /** Returns the active authoritative workbench sessions. */
    public WorkbenchSessionStore getWorkbenchSessions() { return workbenchSessions; }

    /** Returns the immutable authoritative workbench recipe snapshot. */
    public WorkbenchRecipeStore getWorkbenchRecipes() { return workbenchRecipes; }

    /** Returns trusted logical workbench profiles and footprints. */
    public WorkbenchProfileStore getWorkbenchProfiles() { return workbenchProfiles; }

    /** Returns authoritative smoke volumes and per-viewer packet visibility. */
    public SmokeVolumeService getSmokeVolumes() { return smokeVolumes; }
    public cn.yaoguang.taczbridge.throwables.FireService getFires() { return fires; }
    public cn.yaoguang.taczbridge.throwables.DecoyService getDecoys() { return decoys; }

    /** Null without the matches. */
    private volatile cn.yaoguang.taczbridge.integration.PingService pings;

    public cn.yaoguang.taczbridge.integration.PingService getPings() { return pings; }

    public void setPings(cn.yaoguang.taczbridge.integration.PingService service) { pings = service; }

    /** Null without the matches. */
    private volatile cn.yaoguang.taczbridge.integration.MatesService mates;

    public cn.yaoguang.taczbridge.integration.MatesService getMates() { return mates; }

    public void setMates(cn.yaoguang.taczbridge.integration.MatesService service) { mates = service; }

    private volatile cn.yaoguang.taczbridge.integration.RadioService radio;

    public cn.yaoguang.taczbridge.integration.RadioService getRadio() { return radio; }

    public void setRadio(cn.yaoguang.taczbridge.integration.RadioService service) { radio = service; }

    /** Terrain destruction of C4-破坏 (never touches Residence claims). */
    public C4TerrainDestruction getTerrainDestruction() { return terrainDestruction; }

    /** Optional GSit integration used to synchronize authoritative crawl state. */
    public GSitHook getGsitHook() { return gsitHook; }

    /** Session handshake cache for players that sent a TACZ C2S packet. */
    public TaczClientPresenceService taczClients() { return taczClients; }

    /** A client that does not know the channel gets nothing and keeps its old text. */
    public void sendGunNumbers(org.bukkit.entity.Player player) {
        byte[] numbers = gunNumbers;
        if (numbers == null) {
            gunNumbers = numbers = cn.yaoguang.taczbridge.damage.GunNumbers.encode(gunBalance, damageResolver, cs2Weapons);
        }
        TaczMux.send(this, player, TaczChannels.S2C_GUN_NUMBERS, numbers);
    }

    /** Reloads all generated gun metadata without exposing a partially refreshed store. */
    public ReloadSummary reloadGunMetadata() {
        gunRegistry.reload();
        cs2Weapons = Cs2WeaponRegistry.load(this);
        boolean ammo = ammoStore.reload();
        // Both, whatever the first one says.
        boolean damage = damageResolver.reload() & gunBalance.reload();
        gunNumbers = null;
        for (var player : getServer().getOnlinePlayers()) sendGunNumbers(player);
        boolean attachments = attachmentMetadata.reload();
        boolean recipes = workbenchRecipes.reload();
        return new ReloadSummary(ammo, damage, attachments,
                ammoStore.size(), damageResolver.size(), attachmentMetadata.gunCount(),
                ammoStore.supplementedValues() + damageResolver.supplementedValues()
                        + attachmentMetadata.supplementedValues(), recipes, workbenchRecipes.size());
    }

    public record ReloadSummary(boolean ammoLoaded, boolean damageLoaded,
                                boolean attachmentsLoaded, int ammoProfiles,
                                int damageProfiles, int attachmentGunProfiles,
                                int supplementedValues, boolean recipesLoaded,
                                int workbenchRecipes) {
        public boolean successful() {
            return ammoLoaded && damageLoaded && attachmentsLoaded && recipesLoaded;
        }
    }
}

