package cn.yaoguang.taczbridge.network;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.ballistics.Barriers;
import cn.yaoguang.taczbridge.ballistics.Cs2BulletTrace;
import cn.yaoguang.taczbridge.ballistics.BallisticSessionStore;
import cn.yaoguang.taczbridge.ballistics.HipFireInaccuracy;
import cn.yaoguang.taczbridge.ballistics.RocketFlight;
import cn.yaoguang.taczbridge.ballistics.ShotClock;
import cn.yaoguang.taczbridge.ballistics.ShotPatternGenerator;
import cn.yaoguang.taczbridge.bomb.DefuseLookPolicy;
import cn.yaoguang.taczbridge.integration.CombatGate;
import cn.yaoguang.taczbridge.integration.MatchMagazine;
import cn.yaoguang.taczbridge.integration.TaczCombatAction;
import cn.yaoguang.taczbridge.cs2data.Cs2Accuracy;
import cn.yaoguang.taczbridge.cs2data.Cs2DamagePipeline;
import cn.yaoguang.taczbridge.cs2data.Cs2Recoil;
import cn.yaoguang.taczbridge.cs2data.Cs2WeaponDefinition;
import cn.yaoguang.taczbridge.damage.CsgoKevlar;
import cn.yaoguang.taczbridge.damage.KnifeDamage;
import cn.yaoguang.taczbridge.throwables.Cs2HeGrenade;
import cn.yaoguang.taczbridge.damage.GunBalance;
import cn.yaoguang.taczbridge.damage.GunDamageResolver;
import cn.yaoguang.taczbridge.damage.ZeusDamageRule;
import cn.yaoguang.taczbridge.item.AttachmentEffects;
import cn.yaoguang.taczbridge.item.AttachmentMetadataStore;
import cn.yaoguang.taczbridge.item.FireModes;
import cn.yaoguang.taczbridge.item.GunAmmoStore;
import cn.yaoguang.taczbridge.item.ProxyGunFactory;
import cn.yaoguang.taczbridge.item.ProxyItemReader;
import cn.yaoguang.taczbridge.item.Silencer;
import cn.yaoguang.taczbridge.movement.HitSlowdown;
import cn.yaoguang.taczbridge.movement.WalkState;
import cn.yaoguang.taczbridge.movement.WeaponMoveSpeed;
import cn.yaoguang.taczbridge.objective.BlastField;
import cn.yaoguang.taczbridge.objective.BombListeners;
import cn.yaoguang.taczbridge.objective.C4FuseSound;
import cn.yaoguang.taczbridge.objective.C4BlastWave;
import cn.yaoguang.taczbridge.objective.C4PlantPlacement;
import cn.yaoguang.taczbridge.objective.C4OutsideDamage;
import cn.yaoguang.taczbridge.objective.C4TerrainDestruction;
import cn.yaoguang.taczbridge.objective.C4Variant;
import cn.yaoguang.taczbridge.objective.C4ExplosionDamage;
import cn.yaoguang.taczbridge.objective.C4ExplosionRay;
import cn.yaoguang.taczbridge.objective.C4ExplosionVisual;
import cn.yaoguang.taczbridge.objective.C4Sounds;
import cn.yaoguang.taczbridge.objective.C4Timing;
import cn.yaoguang.taczbridge.objective.C4TrueDamage;
import cn.yaoguang.taczbridge.objective.PlantLockPolicy;
import cn.yaoguang.taczbridge.objective.StandaloneBombAudiencePolicy;
import cn.yaoguang.taczbridge.throwables.Cs2FlashProtocol;
import cn.yaoguang.taczbridge.throwables.Cs2Flashbang;
import cn.yaoguang.taczbridge.throwables.Cs2GrenadeFlight;
import cn.yaoguang.taczbridge.throwables.DecoyService;
import cn.yaoguang.taczbridge.throwables.FlashBounceFuse;
import cn.yaoguang.taczbridge.throwables.FlashLineOfSight;
import cn.yaoguang.taczbridge.throwables.FlashProximityPolicy;
import cn.yaoguang.taczbridge.throwables.ThrowableProfileStore;
import cn.yaoguang.taczbridge.throwables.ThrowableThrowPolicy;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Handles all incoming TACZ C2S plugin-message channels on the Folia server.
 *
 * <p>The TACZ Fabric client sends custom-payload packets for gun actions (shoot,
 * reload, aim, etc.). On a vanilla Fabric server the mod registers these channels
 * via {@code PayloadTypeRegistry} and processes them. On this Paper/Folia server
 * the channels are not registered, so Paper would silently drop them. We intercept
 * them here via Bukkit's plugin-messaging API and implement minimal server-side
 * responses so the client behaves correctly.
 *
 * <h2>Thread safety</h2>
 * <p>Bukkit delivers {@link PluginMessageListener#onPluginMessageReceived} on the
 * primary thread for Bukkit and on an unspecified thread for Folia. All entity and
 * world access is therefore dispatched through {@link Player#getScheduler()} so it
 * runs on the owning region's thread.
 *
 * <h2>Damage attribution</h2>
 * <p>Server-side hit detection uses {@link org.bukkit.World#rayTraceEntities} from
 * the player's eye location. The resulting damage event flows through the normal
 * Bukkit event chain, so TACZProtect (and any other plugin) sees it.
 */
public final class TaczShootHandler implements PluginMessageListener {

    private static final double DEFAULT_GUN_RANGE   = 128.0;   // blocks
    /** Clients fire a frame early now and then; the average rate still is the weapon's. */
    private static final long MAX_EARLY_SHOT_MS = 50L;
    /** CS2 since 2025: so long after a defuse was given up the weapon does not fire. */
    private static final long AFTER_DEFUSE_MS = 150L;
    /** Shot times are milliseconds and get turned into nanoseconds; this still fits, with room to grow. */
    private static final long MAX_SHOT_TIMESTAMP = 4_000_000_000_000L;
    private static final double DEFAULT_HIT_BOX     = 0.5;    // expansion radius
    private static final double DEFAULT_GUN_BROADCAST_RANGE = 128.0;
    /** TACZ ignite_entity_time default: 2 s. */
    private static final int IGNITE_ENTITY_TICKS = 40;
    private static final double DEFAULT_GUN_DAMAGE  = 10.0;   // half-hearts — rough placeholder
    private static final int MAX_AUTHORITY_PELLETS  = 32;
    private static final float GRENADE_FORCE_MULTIPLIER = 2.0f;
    /**
     * Shotguns (pellets &gt; 1) must reward LANDING MORE PELLETS, not a lucky head pellet.
     * A rifle-grade head multiplier (e.g. mag7 head=4.4) stacked per-pellet lets a handful
     * of head-hitbox pellets one-shot at range. For multi-pellet guns we clamp the effective
     * head multiplier to this cap so total damage tracks pellet count, not head luck.
     */
    private static final double SHOTGUN_HEAD_MULT_CAP = 1.5;
    /** Below this many connecting pellets, a shotgun cannot deal lethal-spike damage. */
    private static final int SHOTGUN_MIN_PELLETS = 2;
    private static final double PLAYER_SHOT_DAMAGE_CAP = 20.0;
    /** Keep shotgun overkill above 100 so armor is applied after the full pellet budget. */
    private static final double ARENA_PLAYER_SHOT_DAMAGE_CAP = 500.0;
    private static final double MOB_SHOT_DAMAGE_CAP = 50.0;
    private static final double SNIPER_MOB_SHOT_DAMAGE_CAP = 150.0;
    private static final double SNIPER_HIP_CONE_MIN = 12.0;
    private static final double SNIPER_HIP_CONE_MAX = 20.0;
    private static final double SNIPER_ADS_MOVE_CONE = 7.0;
    private static final double STILL_MOVEMENT_SCALE = 0.05;
    private static final double PROTECTION_REDUCTION = 0.20;
    private static final double PROJECTILE_PROTECTION_REDUCTION = 0.50;
    // 射手每级“力量”附魔抵消的护甲/弹射保护减伤比例。达到 10 级时保护近乎失效，
    // 伤害重新顶回上限（=满血）恢复一枪死；armor-ignore 先天削弱保护，再与力量叠乘。
    private static final double POWER_PROTECTION_CANCEL_PER_LEVEL = 0.10;
    private static final int BLOCK_IMPACT_VERSION   = 1;

    private static final double MELEE_RANGE         = 3.5;    // blocks — LR knife reach
    private static final double MELEE_HIT_BOX       = 0.4;    // expansion radius
    /** How far a knife is heard, in blocks. */
    private static final int KNIFE_SOUND_RANGE = 24;
    /** CS2 knife reach: 48 units for a slash, 32 for a stab (plus the width of the swing). */
    private static final double MATCH_SLASH_RANGE = 48.0 * Cs2Accuracy.BLOCKS_PER_CS_UNIT;
    private static final double MATCH_STAB_RANGE = 32.0 * Cs2Accuracy.BLOCKS_PER_CS_UNIT;
    private static final long   LIGHT_MELEE_COOLDOWN_MS = 500L;
    private static final long   THROWABLE_COOLDOWN_MS   = 2000L;
    /** In a match the client waits a second before the same grenade again; a little less here for the network. */
    private static final long   MATCH_THROWABLE_COOLDOWN_MS = 900L;
    private static final int    MAX_LR_PACKET_BYTES     = 512;
    private static final int    MAX_PROXY_ID_BYTES      = 128;
    private static final int    MAX_EFFECT_TYPE_BYTES   = 64;
    private static final double HEAVY_MELEE_DAMAGE  = 18.0;   // 18 health points = 9 hearts

    private final TaczBridgePlugin plugin;
    private volatile PluginMessageListener craftHandler;

    /** 服务端权威换弹会话，绑定玩家和稳定枪实例。 */
    private final Map<UUID, ReloadSession> reloadSessions = new ConcurrentHashMap<>();
    private final Map<UUID, Long> blindUntil = new ConcurrentHashMap<>();
    private final Map<UUID, Cs2Recoil> recoils = new ConcurrentHashMap<>();
    private final Map<UUID, ShotClock> shotClocks = new ConcurrentHashMap<>();
    /** The direction a client sent for the shot that follows; written and taken on its network thread. */
    private final Map<UUID, ShotAim> shotAims = new ConcurrentHashMap<>();
    private final Map<UUID, AimWitness> aimWitnesses = new ConcurrentHashMap<>();
    /** Stays when a player leaves and comes back into the same match. */
    private final Map<UUID, AimRecord> aimRecords = new ConcurrentHashMap<>();
    private static final int MOST_REFUTED = 3;

    /** How often a player shot where they did not look in this match. */
    private record AimRecord(String match, int times) {}
    /**
     * 每名玩家的换弹命令代次。收包线程先递增，再把开始/取消排到玩家 region；
     * 这样即使 cancel 在 queued start 执行前到达，旧 start 也会因代次过期而被丢弃。
     */
    private final Map<UUID, AtomicLong> reloadEpochs = new ConcurrentHashMap<>();
    /** 刀的挥砍频率由服务端裁定（LR 刀与枪包刀共用），不信任客户端上报的冷却。 */
    private final MeleeRateLimiter knifeRate = new MeleeRateLimiter();
    /** 普通 TACZ 近战确认广播的服务端冷却，防止重复包刷屏/扇出。 */
    private final Map<UUID, Long> gunMeleeCooldownUntil = new ConcurrentHashMap<>();
    /** 投掷冷却：同一投掷物 id 的重复包只能消费一次库存，换雷不继承。 */
    private final Map<UUID, ThrowableCool> throwableCooldownUntil = new ConcurrentHashMap<>();
    /** 服务端从 C2S_AIM 观察到的 ADS 状态，绑定当前枪实例，防止换枪后残留。 */
    private final Map<UUID, AimState> aiming = new ConcurrentHashMap<>();
    /** Timeline sequence of the AIM state observers were told about, until its END. */
    private final Map<UUID, Long> aimTimeline = new ConcurrentHashMap<>();
    /** Whose pin is out, with the number of that action. */
    private final Map<UUID, Long> pinTimeline = new ConcurrentHashMap<>();
    private static final long PIN_REPEAT_TICKS = 10L;
    private final Map<UUID, PlantedBomb> plantedBombs = new ConcurrentHashMap<>();
    private final Map<UUID, io.papermc.paper.threadedregions.scheduler.ScheduledTask> bombTasks = new ConcurrentHashMap<>();
    private final java.util.Set<GrenadeInFlight> grenadesInFlight = ConcurrentHashMap.newKeySet();
    /** When a fired Zeus is ready again, by gun instance. */
    private final Map<String, Long> zeusReadyAt = new ConcurrentHashMap<>();
    private final Map<UUID, io.papermc.paper.threadedregions.scheduler.ScheduledTask> defuseTasks = new ConcurrentHashMap<>();
    /** In-flight plant/defuse progress loops (WarZ-style, cancelled on move/item-switch). */
    private final Map<UUID, io.papermc.paper.threadedregions.scheduler.ScheduledTask> plantProgressTasks = new ConcurrentHashMap<>();
    private final Map<UUID, org.bukkit.boss.BossBar> progressBars = new ConcurrentHashMap<>();
    private final Map<UUID, double[]> recentHorizontalSpeed = new ConcurrentHashMap<>();
    private static final long BOMB_FUSE_TICKS = 40 * 20L;
    private static final long BOMB_DEFUSE_TICKS = 10 * 20L;

    /** Server-secret per-instance burst state and authoritative cadence gate. */
    private final BallisticSessionStore ballisticSessions = new BallisticSessionStore();
    private final ThrowableProfileStore throwableProfiles = new ThrowableProfileStore();
    /** Accepted trigger sequence retained for the block-impact packet protocol. */
    private final Map<UUID, AtomicInteger> shotSequence = new ConcurrentHashMap<>();
    private final AtomicLong ballisticTrailSent = new AtomicLong();
    private final AtomicLong ballisticTrailLastLog = new AtomicLong();
    /**
     * 正在进行中的延迟拉栓：C2S_BOLT 到达时（= 客户端拉栓动画开始）置入，整段 bolt_action_time
     * 走完才置弹。既避免同一拉栓循环内重复的 C2S_BOLT 造成多次扣弹，也保证服务端在动画结束前
     * 膛内保持空、开火被拦截（问题1/6）。客户端无实体数据同步（getSynIsBolting 恒 false），
     * 故拉栓循环时长门控只能落在服务端。
     */
    private final java.util.Set<UUID> boltInProgress = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Draws> deploying = new ConcurrentHashMap<>();
    private final Map<UUID, HandQueue> hands = new ConcurrentHashMap<>();
    /** Who is busy with the silencer; whoever takes something else into the hand stops. */
    private final Map<UUID, Deploy> silencing = new ConcurrentHashMap<>();
    private final Map<UUID, Long> defuseLeft = new ConcurrentHashMap<>();
    private final HitSlowdown hitSlowdown;
    private final java.util.Set<UUID> warnedNoArena = ConcurrentHashMap.newKeySet();

    public TaczShootHandler(TaczBridgePlugin plugin) {
        this.hitSlowdown = new HitSlowdown(plugin);
        this.plugin = plugin;
    }

    public void setCraftHandler(PluginMessageListener craftHandler) {
        this.craftHandler = craftHandler;
    }

    public boolean isDefusing(UUID playerId) {
        return playerId != null && defuseTasks.containsKey(playerId);
    }

    public boolean isPlanting(UUID playerId) {
        return playerId != null && plantProgressTasks.containsKey(playerId);
    }

    public void interruptDefuse(UUID playerId) {
        if (playerId == null) return;
        cancelDefuseProgress(playerId, progressBars.get(playerId));
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        try {
            dispatchPluginMessage(channel, player, message);
        } catch (LinkageError | RuntimeException error) {
            plugin.getLogger().warning("[TaczBridge] dropped " + channel + " from "
                    + (player == null ? "?" : player.getName()) + ": " + error);
        }
    }

    private void dispatchPluginMessage(String channel, Player player, byte[] message) {
        if (player != null && plugin.taczClients() != null) {
            plugin.taczClients().markConfirmed(player.getUniqueId());
        }
        if (player != null && plugin.getCombatGate() != null && TaczChannels.isKeyPress(channel, message)) plugin.getCombatGate().active(player);
        switch (channel) {
            case TaczChannels.C2S_SHOT_AIM      -> handleShotAim(player, message);
            case TaczChannels.C2S_SHOOT         -> handleShoot(player, message);
            case TaczChannels.C2S_RELOAD        -> handleReload(player);
            case TaczChannels.C2S_CANCEL_RELOAD -> handleCancelReload(player);
            case TaczChannels.C2S_DRAW_GUN      -> handleDrawGun(player);
            case TaczChannels.C2S_AIM           -> handleAim(player, message);
            case TaczChannels.C2S_PLAYER_ZOOM   -> handleZoom(player);
            case TaczChannels.C2S_BOLT          -> handleBolt(player);
            case TaczChannels.C2S_FIRE_SELECT   -> handleFireSelect(player, message);
            case TaczChannels.C2S_MELEE         -> handleMelee(player, message);
            case TaczChannels.C2S_LR_MELEE      -> handleLrMelee(player, message);
            case TaczChannels.C2S_LR_THROW       -> handleThrow(player, message);
            case TaczChannels.C2S_SYNC_TIMESTAMP -> handleSyncTimestamp(player);
            case TaczChannels.C2S_PLAYER_REFIT -> handleRefit(player, message);
            case TaczChannels.C2S_UNLOAD_ATTACHMENT -> handleUnloadAttachment(player, message);
            case TaczChannels.C2S_BOMB_PLANT -> handleBombPlant(player, message);
            case TaczChannels.C2S_BOMB_CANCEL_PLANT -> handleBombCancelPlant(player);
            case TaczChannels.C2S_BOMB_DEFUSE -> handleBombDefuse(player);
            case TaczChannels.C2S_BOMB_CANCEL_DEFUSE -> handleBombCancelDefuse(player);
            case TaczChannels.C2S_CRAWL       -> handleCrawl(player, message);
            case TaczChannels.C2S_CRAFT -> {
                PluginMessageListener handler = craftHandler;
                if (handler != null) handler.onPluginMessageReceived(channel, player, message);
            }
            case TaczChannels.C2S_CSGO_ACTION -> handleCsgoAction(player, message);
            case TaczChannels.C2S_CSGO_WALK -> handleCsgoWalk(player, message);
            case TaczChannels.C2S_CSGO_USE -> handleCsgoUse(player, message);
            case TaczChannels.C2S_CSGO_PIN -> handleCsgoPin(player, message);
            case TaczChannels.C2S_CSGO_SILENCER -> handleSilencer(player, message);
            case TaczChannels.C2S_PROXY_LASER_COLOR -> handleLaserColor(player, message);
            case TaczChannels.C2S_CSGO_RADIO -> {
                if (plugin.getRadio() != null) plugin.getRadio().say(player, message);
            }
            case TaczChannels.C2S_CSGO_PING -> {
                AimWitness witness = aimWitnesses.get(player.getUniqueId());
                ShotAim look = witness == null ? null : witness.latest();
                player.getScheduler().run(plugin, task -> {
                    if (!player.isOnline() || plugin.getPings() == null) return;
                    Location eye = player.getEyeLocation();
                    // The packet with the last turn may still wait for its tick.
                    if (look != null) {
                        if (plugin.isDebug()) plugin.getLogger().info("[TaczBridge][ping] " + player.getName() + " looks at " + look.yaw() + " " + look.pitch() + ", the server still had " + eye.getYaw() + " " + eye.getPitch());
                        look.turn(eye);
                    }
                    plugin.getPings().ping(player, eye);
                }, null);
            }
            default -> {} // ignore unknown TACZ channels
        }
    }

    // ── Crawl ──────────────────────────────────────────────────────────────────

    private void handleCsgoUse(Player player, byte[] message) {
        if (player == null || message == null || message.length < Integer.BYTES) return;
        int entity = java.nio.ByteBuffer.wrap(message).getInt();
        player.getScheduler().run(plugin, task -> {
            // Both hands are at the bomb.
            if (!player.isOnline() || isDefusing(player.getUniqueId()) || isPlanting(player.getUniqueId())) return;
            plugin.getCombatGate().useItem(player, entity);
        }, null);
    }

    /** Others see the arm go back. It is a picture only: the throw is decided when it arrives. */
    private void handleCsgoPin(Player player, byte[] message) {
        if (player == null || message == null || message.length != 1) return;
        boolean out = message[0] != 0;
        player.getScheduler().run(plugin, task -> {
            UUID id = player.getUniqueId();
            if (!out || !holdsGrenade(player)) {
                pinIn(player);
                return;
            }
            long sequence = ActionTimeline.nextSequence();
            if (pinTimeline.putIfAbsent(id, sequence) != null) return;
            showPin(player, sequence);
            player.getScheduler().runAtFixedRate(plugin, again -> {
                Long now = pinTimeline.get(id);
                if (now == null || now != sequence) again.cancel();
                else if (holdsGrenade(player)) showPin(player, sequence);
                else pinIn(player);
            }, () -> pinTimeline.remove(id, sequence), PIN_REPEAT_TICKS, PIN_REPEAT_TICKS);
        }, null);
    }

    private boolean holdsGrenade(Player player) {
        if (!player.isOnline() || player.isDead() || player.getGameMode() == GameMode.SPECTATOR
                || !plugin.getCombatGate().isManaged(player)) return false;
        String held = ProxyItemReader.readThrowableId(player.getInventory().getItemInMainHand());
        return held != null && !C4Variant.isPlantable(held);
    }

    private void showPin(Player player, long sequence) {
        sendTimeline(actionObservers(player), ActionTimeline.start(player.getEntityId(), sequence, ActionTimeline.Action.PIN, 0L, 0L, 0));
    }

    private void pinIn(Player player) {
        Long sequence = pinTimeline.remove(player.getUniqueId());
        if (sequence == null || !player.isOnline()) return;
        sendTimeline(actionObservers(player), ActionTimeline.end(player.getEntityId(), sequence,
                ActionTimeline.Action.PIN, 0L, ActionTimeline.EndReason.COMPLETED));
    }

    private void handleCsgoWalk(Player player, byte[] message) {
        if (player == null || message == null || message.length < 1) return;
        boolean walking = message[0] != 0;
        // The combat gate looks at the player's arena state: ask it on the player's region thread.
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            WalkState walkState = plugin.walkState();
            if (walkState == null) return;
            if (!plugin.getCombatGate().isManaged(player)) {
                walkState.clear(player.getUniqueId());
                return;
            }
            walkState.set(player.getUniqueId(), walking);
            if (plugin.isDebug()) {
                plugin.getLogger().info("[walk] " + player.getName() + " walking=" + walking);
            }
            if (plugin.getMoveSpeed() != null) plugin.getMoveSpeed().apply(player);
        }, null);
    }

    private void handleCrawl(Player player, byte[] message) {
        if (message.length != 1) return;
        boolean crawling = message[0] != 0;
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            if (!crawling) {
                plugin.getGsitHook().setCrawling(player, false);
                return;
            }
            if (player.isDead() || player.isInsideVehicle() || player.isSwimming()) return;
            if (plugin.getCombatGate().isManaged(player)) return; // CS2 has no prone
            if (ProxyItemReader.readState(player.getInventory().getItemInMainHand()) == null) return;
            plugin.getGsitHook().setCrawling(player, true);
        }, null);
    }

    /**
     * These take or give the player's own items: they run on the player's thread. Everything else
     * changes rooms and matches, and those change on the global thread only.
     */
    private static final java.util.Set<String> OWN_THING_ACTIONS = java.util.Set.of("buy_item", "sell_item", "ask_item", "buy_for", "leave");

    private void handleCsgoAction(Player player, byte[] message) {
        final CsgoRequest request;
        try {
            ByteBuf buffer = Unpooled.wrappedBuffer(message);
            request = new CsgoRequest(readString(buffer, 32),
                    // The client counts letters, here are bytes: a room name in Chinese takes three for each.
                    readString(buffer, 768), readUuid(buffer));
            if (buffer.isReadable()) return;
        } catch (IllegalArgumentException | IndexOutOfBoundsException ignored) {
            return;
        }
        if (!plugin.getServer().getPluginManager().isPluginEnabled("YG-CSGOArena")) {
            if (player != null && player.isOnline() && warnedNoArena.add(player.getUniqueId())) {
                player.sendMessage("§c[TACZ] 本服未启用 CSGO 竞技场");
            }
            return;
        }
        java.util.function.Consumer<io.papermc.paper.threadedregions.scheduler.ScheduledTask> work = task -> {
            try {
                cn.yaoguang.taczbridge.integration.ArenaIntegration.handleCsgoAction(
                        plugin, player, request.action(), request.value(), request.requestId());
            } catch (LinkageError | RuntimeException error) {
                plugin.getLogger().warning("[TaczBridge] CSGO action failed for "
                        + (player == null ? "?" : player.getName()) + ": " + error);
                if (player != null && player.isOnline()) {
                    player.sendMessage("§c[TACZ] CSGO 竞技场暂时不可用");
                }
            }
        };
        if (player != null && OWN_THING_ACTIONS.contains(request.action().toLowerCase(java.util.Locale.ROOT))) {
            player.getScheduler().run(plugin, work, null);
        } else {
            plugin.getServer().getGlobalRegionScheduler().run(plugin, work);
        }
    }

    private static String readString(ByteBuf buffer, int maxBytes) {
        int length = readVarIntCsgo(buffer);
        if (length < 0 || length > maxBytes || !buffer.isReadable(length)) throw new IllegalArgumentException();
        return buffer.readCharSequence(length, java.nio.charset.StandardCharsets.UTF_8).toString();
    }

    private static java.util.UUID readUuid(ByteBuf buffer) {
        return new java.util.UUID(buffer.readLong(), buffer.readLong());
    }

    private static int readVarIntCsgo(ByteBuf buffer) {
        int value = 0;
        for (int i = 0; i < 5; i++) {
            int part = buffer.readUnsignedByte();
            value |= (part & 0x7f) << (i * 7);
            if ((part & 0x80) == 0) return value;
        }
        throw new IllegalArgumentException();
    }

    private record CsgoRequest(String action, String value, java.util.UUID requestId) {}

    // ── Shoot ─────────────────────────────────────────────────────────────────

    private void logShootReject(Player player, ProxyItemReader.ProxyState state, String reason) {
        if (!plugin.isDebug()) return;
        String details = state == null ? "" : " gun=" + state.gunId()
                + " instance=" + state.instanceId() + " ammo=" + state.ammo()
                + " barrel=" + state.bulletInBarrel() + " mode=" + state.fireMode();
        plugin.getLogger().info("[TaczBridge][shoot-reject] player=" + player.getName()
                + " reason=" + reason + details);
    }

    /**
     * The game tells the server where a player looks once per tick, and a shot is worked out on the next
     * server tick: a bullet fired while the view turns flew to where it was up to a tick earlier or later.
     */
    private void handleShotAim(Player player, byte[] message) {
        ShotAim aim = ShotAim.read(message);
        if (aim == null) return;
        shotAims.put(player.getUniqueId(), aim);
        claimed(player, aim);
    }

    /** On the network thread, like {@link #looked} and {@link #endedTick}. */
    private void claimed(Player player, ShotAim aim) {
        refuted(player, aimWitnesses.computeIfAbsent(player.getUniqueId(), ignored -> new AimWitness()).claim(aim));
    }

    void looked(Player player, ShotAim look) {
        aimWitnesses.computeIfAbsent(player.getUniqueId(), ignored -> new AimWitness()).look(look);
    }

    void endedTick(Player player) {
        AimWitness witness = aimWitnesses.get(player.getUniqueId());
        if (witness != null) refuted(player, witness.tick());
    }

    /** Somebody shot where they never looked. A few times in one match, and their own word no longer counts in it. */
    private void refuted(Player player, AimWitness.Refuted shot) {
        if (shot == null) return;
        CombatGate.MatchRef match = plugin.getCombatGate() == null ? null : plugin.getCombatGate().matchOf(player);
        if (match == null) return;
        AimRecord record = aimRecords.compute(player.getUniqueId(), (id, old) ->
                old != null && old.match().equals(match.id()) ? new AimRecord(old.match(), old.times() + 1) : new AimRecord(match.id(), 1));
        if (record.times() != MOST_REFUTED) return;
        plugin.getLogger().warning(String.format(java.util.Locale.ROOT,
                "[TaczBridge] %s in room %s shot %d times where they did not look, last at yaw %.1f pitch %.1f while looking at"
                        + " yaw %.1f pitch %.1f (%.0f degrees off). For the rest of this match the server's own view of them counts.",
                player.getName(), match.room(), record.times(), shot.claimed().yaw(), shot.claimed().pitch(),
                shot.look().yaw(), shot.look().pitch(), shot.off()));
    }

    /** The records of matches that are over. */
    public void forgetOldAimRecords() {
        CombatGate gate = plugin.getCombatGate();
        aimRecords.values().removeIf(record -> gate == null || !gate.isRunning(record.match()));
    }

    /** Whether the direction in this player's packets still counts. */
    private boolean aimBelieved(Player player) {
        AimRecord record = aimRecords.get(player.getUniqueId());
        if (record == null || record.times() < MOST_REFUTED) return true;
        CombatGate.MatchRef match = plugin.getCombatGate().matchOf(player);
        return match == null || !match.id().equals(record.match());
    }

    private void handleShoot(Player player, byte[] message) {
        ShotAim shotAim = shotAims.remove(player.getUniqueId());
        // Payload: long timestamp, float chargeProgress.
        if (message.length != 12) {
            logShootReject(player, null, "payload-length");
            return;
        }
        ByteBuf buf = Unpooled.wrappedBuffer(message);
        long timestamp = buf.readLong();
        float chargeProgress = buf.readFloat();
        if (!Float.isFinite(chargeProgress) || timestamp < 0L) {
            logShootReject(player, null, "invalid-timestamp");
            return;
        }
        // buf is a wrapped (not heap-allocated) buffer — no explicit release needed.
        // Receive time on the server clock: the cadence gate must not trust the client's timestamps alone.
        long receivedNanos = System.nanoTime();

        // All entity / world operations must run on the owning Folia region thread.
        withTheHand(player, () -> {
            if (!player.isOnline() || cannotAttack(player)) {
                logShootReject(player, null, "spectator-or-dead");
                return;
            }

            // ── 服务端权威弹药闸门 ────────────────────────────────────────────
            // 服务端只负责弹道/命中/子弹：开火前先校验手中代理纸的弹药>0，且该玩家
            // 无进行中的换弹。任一不满足则直接忽略（不 raytrace、不扣弹、不回发）。
            ItemStack held = player.getInventory().getItemInMainHand();
            ProxyItemReader.ProxyState state = ProxyItemReader.readState(held);
            if (state == null) {
                logShootReject(player, null, "proxy-state-null");
                return;
            }
            if (state.exhausted()) {
                logShootReject(player, state, "durability");
                return;
            }
            // A knife gun attacks with its swing only. Its pack "bullet" would land a second,
            // instant hit on top of the swing every time the player left-clicks.
            if (KnifeDamage.isKnifeGun(state.gunId(), plugin.getAmmoStore().get(state.gunId()).ammoId())) {
                logShootReject(player, state, "knife-gun");
                return;
            }
            if (isReloading(player) && !interruptShellReloadForShot(player, state)) {
                logShootReject(player, state, "reloading");
                return;
            }
            int ammo = state.ammo();
            boolean bulletInBarrel = state.bulletInBarrel();
            if (ammo <= 0 && !bulletInBarrel) {
                logShootReject(player, state, "no-ammo");
                return;
            }

            String gunId = state.gunId();
            GunAmmoStore.Profile ammoProfile = plugin.getAmmoStore().get(gunId);
            Cs2WeaponDefinition cs2 = cs2For(player, gunId);
            boolean managed = plugin.getCombatGate().isManaged(player);
            String safeFireMode = cs2 != null ? cs2.matchFireMode(isMatchClient(player) ? state.fireMode() : "") : ammoProfile.sanitizeFireMode(state.fireMode());
            if (!managed) safeFireMode = FireModes.name(gunId, safeFireMode);
            if (!safeFireMode.equals(state.fireMode())) {
                state = state.withFireMode(safeFireMode);
            }
            ammo = state.ammo();
            bulletInBarrel = state.bulletInBarrel();
            if (isPlanting(player.getUniqueId())) {
                logShootReject(player, state, "planting");
                return;
            }
            if (isDefusing(player.getUniqueId())) {
                interruptDefuse(player.getUniqueId());
            }
            if (managed && System.currentTimeMillis() - defuseLeft.getOrDefault(player.getUniqueId(), 0L) < AFTER_DEFUSE_MS - MAX_EARLY_SHOT_MS) {
                logShootReject(player, state, "defusing");
                return;
            }
            if (!plugin.getCombatGate().allows(player, TaczCombatAction.GUN_FIRE, gunId)) {
                logShootReject(player, state, "combat-gate");
                return;
            }
            if (ammoProfile.isManualAction() && !bulletInBarrel) {
                logShootReject(player, state, "manual-empty-chamber");
                return;
            }
            if (isDeploying(player, gunId)) {
                logShootReject(player, state, "deploying");
                return;
            }
            GunDamageResolver resolver = plugin.getDamageResolver();
            // 比赛外的 CS2 枪照样按 CS2 的伤害模型算（距离衰减、部位倍率、穿甲比例），只是把
            // 100 血的数值折算到生存玩家的 20 血。射速、散布、移速在比赛外仍按枪包自己的数据。
            Cs2WeaponDefinition cs2Damage = cs2 != null ? cs2 : plugin.getCs2Weapons().outsideMatch(gunId);
            // 配件属性修正（伤害/爆头/穿甲/散布/射速/射程，与 MOD 的 AttachmentCacheProperty 同义）。
            // 比赛里的 CS2 武器用冻结的 CS2 数值，不吃配件修正。
            AttachmentEffects effects = cs2 == null ? attachmentEffects(state) : AttachmentEffects.NONE;
            // Outside of matches the fire mode counts, as in the client: rate, damage, head, armour-piercing and bursts.
            FireModes.Mode mode = managed ? FireModes.Mode.PLAIN : FireModes.of(gunId, state.fireMode());
            GunDamageResolver.Profile profile = cs2 == null
                    ? resolver.get(gunId).inMode(mode).withAttachments(effects)
                    : resolver.get(gunId);
            UUID uuid = player.getUniqueId();
            long shotMillis = shotClocks.computeIfAbsent(uuid, ignored -> new ShotClock())
                    .shot(Math.min(timestamp, MAX_SHOT_TIMESTAMP), receivedNanos);
            long shotTimeNanos = shotMillis * 1_000_000L;
            // 客户端按配件修正后的射速开火；服务端限速不跟着改，装了提速配件的枪会被判成超速丢弹。
            long minimumInterval = mode.intervalMillis(ammoProfile, effects);
            long gap = managed ? 0L : plugin.getGunBalance().gapMillis(gunId);
            minimumInterval = Math.max(minimumInterval, gap);
            double projectileSpeed = effects.ammoSpeed(ammoProfile.projectileSpeed());
            long earlyMillis = 0L;
            BallisticSessionStore.Burst burst = null;
            if (cs2 != null) {
                minimumInterval = Math.max(1L, cs2.cycleTimeMillis());
                earlyMillis = Math.min(MAX_EARLY_SHOT_MS, minimumInterval / 2L);
                if ("BURST".equals(state.fireMode())) {
                    burst = new BallisticSessionStore.Burst(cs2.burstShots, Math.round(cs2.burstGapSeconds * 1000.0),
                            Math.max(Math.round(cs2.burstCycleSeconds * 1000.0), cs2.burstShots * minimumInterval));
                    earlyMillis = Math.min(earlyMillis, burst.gapMs() / 2L);
                }
            } else if ((burst = mode.burst()) != null) {
                minimumInterval = FireModes.singleMillis(gunId, mode, ammoProfile, effects);
                earlyMillis = Math.min(MAX_EARLY_SHOT_MS, burst.gapMs() / 2L);
            }
            BallisticSessionStore.Shot authoritativeShot = ballisticSessions.accept(
                    uuid, state.instanceId(), gunId, shotTimeNanos, minimumInterval, receivedNanos, earlyMillis, burst);
            if (authoritativeShot == null) {
                logShootReject(player, state, "rate-or-duplicate");
                return;
            }

            int load = Math.min(cs2Damage != null ? cs2Damage.pellets : profile.pellets, MAX_AUTHORITY_PELLETS);
            // Outside of a match slug and explosive shells are one projectile that carries the whole load, as in the mod.
            boolean slug = !managed && load > 1 && firesSlug(state);
            int pelletCount = slug ? 1 : load;
            boolean secondary = cs2 != null && isSecondaryFireMode(player, cs2);
            Cs2Recoil recoil = null;
            if (cs2 != null && cs2.recoilPrimary != null && isMatchClient(player)) {
                recoil = recoils.computeIfAbsent(uuid, ignored -> new Cs2Recoil());
                String instance = state.instanceId() == null || state.instanceId().isBlank() ? gunId : state.instanceId();
                recoil.shot(shotMillis / 1000.0, timestamp, instance, secondary ? cs2.recoilSecondary : cs2.recoilPrimary,
                        cs2.automatic && burst == null, cs2.cycleTimeSeconds, cs2.recoveryStandFinal);
            }
            ShotPatternGenerator.Result pattern = cs2 != null
                    ? cs2Pattern(player, cs2, secondary, state, gunId, authoritativeShot, shotTimeNanos, recoil != null)
                    // The class "shotgun" never shoots closer than a load of pellets does; a slug does.
                    : slug ? ShotPatternGenerator.generate(gunId, 1, 0.0, authoritativeShot,
                            ShotPatternGenerator.normalizedConeDegrees(selectedInaccuracy(player, profile, gunId),
                                    ShotPatternGenerator.WeaponClass.RIFLE, 1))
                    : ShotPatternGenerator.generate(gunId, pelletCount, selectedInaccuracy(player, profile, gunId),
                    authoritativeShot, hipFireConeOverride(player, profile, gunId, pelletCount));
            if (cs2 == null && ShotPatternGenerator.isCfStyle(gunId)) {
                ballisticSessions.updateHorizontalDrift(uuid, state.instanceId(), gunId,
                        ShotPatternGenerator.nextCfDrift(authoritativeShot.horizontalDrift(),
                                authoritativeShot.seed(), authoritativeShot.shotIndex()));
            }
            Location eyeLoc = player.getEyeLocation();
            if (shotAim != null && aimBelieved(player)) shotAim.turn(eyeLoc);
            Location aim = eyeLoc.clone();
            if (recoil != null) {
                aim.setYaw((float) (aim.getYaw() - recoil.yaw()));
                aim.setPitch((float) Math.clamp(aim.getPitch() + recoil.pitch(), -90.0, 90.0));
            }
            Vector forward = aim.getDirection().normalize();
            Location muzzleLoc = eyeLoc.clone().add(forward.clone().multiply(0.6)).add(0.0, -0.22, 0.0);
            Vector helper = Math.abs(forward.getY()) < 0.99
                    ? new Vector(0.0, 1.0, 0.0) : new Vector(1.0, 0.0, 0.0);
            Vector right = forward.clone().crossProduct(helper).normalize();
            Vector up = right.clone().crossProduct(forward).normalize();
            double gunRange = DEFAULT_GUN_RANGE;
            if (cs2 != null) {
                gunRange = cs2.maxRangeBlocks();
            }

            boolean rocket = "tacz:rpg_rocket".equalsIgnoreCase(ammoProfile.ammoId())
                    || "tacz:40mm".equalsIgnoreCase(ammoProfile.ammoId())
                    || gunId.toLowerCase(java.util.Locale.ROOT).endsWith(":m320");
            RocketFlight rocketFlight = null;
            List<BallisticTrail> ballisticTrails = new ArrayList<>();
            if (rocket) {
                // YAML speed is already TACZ JSON / 20 (blocks/tick). A second /20
                // made RPG crawl at 0.2 blk/tick and sit until the old 600-tick cap.
                double blocksPerTick = RocketFlight.blocksPerTick(projectileSpeed);
                int rocketLifeTicks = RocketFlight.lifeTicksForAmmo(ammoProfile.ammoId());
                Vector rocketInitialVelocity = forward.clone().multiply(blocksPerTick);
                try {
                    rocketFlight = RocketFlight.simulate(player, muzzleLoc, rocketInitialVelocity,
                            blocksPerTick,
                            Math.max(0.0, ammoProfile.projectileGravity()),
                            ammoProfile.projectileFriction(), DEFAULT_GUN_RANGE, rocketLifeTicks, DEFAULT_HIT_BOX);
                } catch (Throwable error) {
                    plugin.getLogger().warning("[TaczBridge] rocket sim failed: " + error);
                    rocketFlight = RocketFlight.at(muzzleLoc.clone().add(forward.clone().multiply(8.0)), 4);
                }
                ballisticTrails.add(new BallisticTrail(rocketFlight.impact(), rocketInitialVelocity));
                scheduleRocketExplosion(player, rocketFlight.impact(), 120.0, 6.0, rocketFlight.ticks());
            }

            int sequence = shotSequence.computeIfAbsent(uuid, ignored -> new AtomicInteger())
                    .getAndIncrement();
            Map<LivingEntity, HitAggregate> hits = new HashMap<>();
            List<BlockImpact> blockImpacts = new ArrayList<>();

            // Outside of a match explosive rounds explode where the first projectile of the shot ends.
            var blast = managed || rocket ? null : plugin.getGunBalance().blast(gunId, effects.explosion() != null);
            Location blastAt = null;

            Barriers barriers = plugin.getCombatGate().barriers(player);
            if (!rocket && cs2 != null) {
                List<Cs2BulletTrace.Target> targets = matchTargets(player);
                for (ShotPatternGenerator.Offset offset : pattern.pellets()) {
                    Vector direction = forward.clone()
                            .add(right.clone().multiply(offset.x()))
                            .add(up.clone().multiply(offset.y()))
                            .normalize();
                    Cs2BulletTrace.Result bullet = Cs2BulletTrace.trace(eyeLoc, direction, cs2,
                            plugin.getCs2Weapons().materials(), withMobs(targets, player, eyeLoc, direction, gunRange, barriers), barriers);
                    for (Cs2BulletTrace.Wall wall : bullet.walls()) {
                        int face = directionId(wall.face());
                        if (face >= 0) {
                            blockImpacts.add(new BlockImpact(wall.position().getX(), wall.position().getY(),
                                    wall.position().getZ(), wall.block().getX(), wall.block().getY(),
                                    wall.block().getZ(), face));
                        }
                    }
                    ballisticTrails.add(new BallisticTrail(bullet.end(),
                            direction.clone().multiply(Math.max(0.1, projectileSpeed))));
                    for (Cs2BulletTrace.Hit hit : bullet.hits()) {
                        HitAggregate aggregate = hits.computeIfAbsent(hit.target(), ignored -> new HitAggregate());
                        aggregate.addCs2(cs2, hit);
                        aggregate.noScope = !secondary && "sniper".equals(cs2.category);
                    }
                }
            } else if (!rocket) {
                List<Cs2BulletTrace.Target> seen = managed ? matchTargets(player) : List.of();
                for (int pellet = 0; pellet < pelletCount; pellet++) {
                ShotPatternGenerator.Offset offset = pattern.pellets()[pellet];
                Vector pelletDirection = forward.clone()
                        .add(right.clone().multiply(offset.x()))
                        .add(up.clone().multiply(offset.y()))
                        .normalize();
                BlockTrace blockTrace = traceBlockingBlock(
                        player.getWorld(), eyeLoc, pelletDirection, gunRange, barriers);
                if (blockTrace.range <= 0.0) continue;

                // In a match the Zeus and other guns without CS2 numbers hit where the shooter saw somebody, like the rest.
                Cs2BulletTrace.Hit body = !managed ? null : Cs2BulletTrace.first(
                        withMobs(seen, player, eyeLoc, pelletDirection, blockTrace.range, barriers), eyeLoc, pelletDirection, blockTrace.range);
                double reach = managed ? 0.0 : ownedReach(player.getWorld(), eyeLoc, pelletDirection, blockTrace.range);
                RayTraceResult result = reach <= 0.0 ? null : player.getWorld().rayTraceEntities(
                        eyeLoc, pelletDirection, reach, DEFAULT_HIT_BOX, candidate -> isShootableTarget(candidate, player));
                LivingEntity target = body != null ? body.target()
                        : result != null && result.getHitEntity() instanceof LivingEntity living ? living : null;
                double hitDistance = body != null ? body.distance()
                        : result == null || result.getHitPosition() == null ? Double.POSITIVE_INFINITY
                        : eyeLoc.toVector().distance(result.getHitPosition());
                Location tracerEnd = blockTrace.impact == null
                        ? eyeLoc.clone().add(pelletDirection.clone().multiply(blockTrace.range))
                        : new Location(player.getWorld(), blockTrace.impact.x(), blockTrace.impact.y(), blockTrace.impact.z());
                Vector pelletInitialVelocity = pelletDirection.clone()
                        .multiply(Math.max(0.1, projectileSpeed));
                ballisticTrails.add(new BallisticTrail(tracerEnd, pelletInitialVelocity));
                if (target == null || hitDistance > blockTrace.range) {
                    if (blockTrace.impact != null) blockImpacts.add(blockTrace.impact);
                    if (blast != null && blastAt == null && blockTrace.impact != null) blastAt = tracerEnd.clone();
                    continue;
                }
                if (blast != null && blastAt == null) blastAt = eyeLoc.clone().add(pelletDirection.clone().multiply(hitDistance));

                GunDamageResolver.HitZone zone = body != null ? body.zone() : resolveHitZone(result, eyeLoc, pelletDirection);
                if (ZeusDamageRule.isZeus(gunId)) {
                    if (!ZeusDamageRule.isLethalHit(gunId, hitDistance)) continue;
                    HitAggregate aggregate = hits.computeIfAbsent(target, ignored -> new HitAggregate());
                    aggregate.enchantments = state.enchantments();
                    aggregate.execute = true;
                    aggregate.feedbackMultiplier = 1.0;
                    aggregate.pellets++;
                    continue;
                }
                double shotBudget;
                double zoneMult;
                if (cs2Damage != null) {
                    shotBudget = Cs2DamagePipeline.toMinecraft20Hp(
                            effects.damage(Cs2DamagePipeline.rangeDamage(cs2Damage, hitDistance)));
                    zoneMult = Cs2DamagePipeline.hitboxMultiplier(cs2Damage, zone);
                } else {
                    shotBudget = resolver.normalizeDamage(profile.damageAtDistance(hitDistance));
                    if (managed) shotBudget *= 5.0;
                    zoneMult = resolver.zoneMultiplier(profile, zone);
                }
                if (isMachineGun(gunId) && cs2Damage == null) shotBudget = Math.max(0.0, shotBudget - 0.5);
                // The pellet head cap is a balance rule for pack shotguns; a CS2 shotgun pellet to the head is x4.
                if (cs2Damage == null && pelletCount >= SHOTGUN_MIN_PELLETS && zone == GunDamageResolver.HitZone.HEAD) {
                    zoneMult = Math.min(zoneMult, SHOTGUN_HEAD_MULT_CAP);
                }
                // CS2 damage is per pellet; pack damage is for the whole trigger pull.
                double damage = cs2Damage != null
                        ? shotBudget * zoneMult * (slug ? load : 1)
                        : shotBudget / pelletCount * zoneMult;
                HitAggregate aggregate = hits.computeIfAbsent(target, ignored -> new HitAggregate());
                aggregate.enchantments = state.enchantments();
                aggregate.rawDamage += damage;
                if (!managed) {
                    aggregate.bareDamage += bareDamage(gunId, mode, cs2Damage, hitDistance, zone, pelletCount)
                            * (slug && cs2Damage != null ? load : 1);
                }
                aggregate.armorIgnore = Math.max(aggregate.armorIgnore, cs2Damage != null
                        ? Math.min(1.0, effects.armorIgnore(Cs2DamagePipeline.armorFactor(cs2Damage)))
                        : profile.armorIgnore);
                aggregate.ignite |= effects.igniteEntity();
                aggregate.headShot |= zone == GunDamageResolver.HitZone.HEAD;
                aggregate.limbShot |= zone == GunDamageResolver.HitZone.LIMB;
                if (hitZoneRank(zone) >= hitZoneRank(aggregate.zone)) {
                    aggregate.zone = zone;
                }
                aggregate.feedbackMultiplier = Math.max(
                        aggregate.feedbackMultiplier, zoneMult);
                aggregate.hitDistance = Math.min(aggregate.hitDistance, hitDistance);
                if (cs2Damage != null) {
                    aggregate.mappedWeaponId = cs2Damage.id;
                    aggregate.rangeModifier = cs2Damage.rangeModifier;
                    aggregate.rawCs = aggregate.rawDamage / Cs2DamagePipeline.MINECRAFT_HEALTH_SCALE;
                }
                aggregate.pellets++;
                if (target instanceof Player shieldTarget
                        && isFrontShieldBlock(shieldTarget, pelletDirection, profile.frontHalfAngle)) {
                    aggregate.shieldHits++;
                }
                }
            }

            if (blast != null) for (HitAggregate struck : hits.values()) struck.blast = blast.damage();

            // The authoritative inventory mutation must commit before any damage is applied.
            // Otherwise a failed proxy rewrite can still hurt the target while preserving ammo.

            // ── 扣弹：无论命中与否都消耗一发（miss 也是一次开火）───────────────
            // 手动枪机只消耗膛内待发弹，弹匣留给下一次拉栓；其他枪型沿用现有
            // 弹匣优先语义。写回后库存同步把权威状态下发给客户端。
            int newAmmo = ammo;
            boolean newBullet = bulletInBarrel;
            if (ammoProfile.isManualAction()) {
                if (!newBullet) return;
                newBullet = false;
                // 开火后膛内清空。真正的拉栓循环计时从客户端拉栓动画开始的那一刻算起
                // （见 handleBolt），而不是从开火时刻算起——否则对射速间隔≥拉栓时长的枪，
                // 客户端拉栓时截止点早已过期会导致瞬间上膛（无冷却连发）；对其它枪也会
                // 在动画中途就上膛。空膛的手动枪机开火被上方 (isManualAction && !bulletInBarrel)
                // 拦截，从而强制“开火->整段拉栓动作走完->才能再次开火”（问题1）。
            } else if (newAmmo > 0) {
                newAmmo--;
                // 闭锁枪械（CLOSED_BOLT）每次开火后自动完成抛壳+上膛循环，
                // 膛内始终保持有弹状态（只要弹匣非空）。不显式设置此标志，
                // 代理 NBT 里 HasBulletInBarrel 会一直保持默认的 false，
                // 客户端动画状态机将误判为"空仓挂机"（static_bolt_caught），
                // 表现为每发子弹后都触发一次"拉栓"动作。
                // 开放枪机（OPEN_BOLT）不追踪膛内弹，保持原值无害。
                if (!ammoProfile.isOpenBolt()) {
                    newBullet = true;
                }
            } else if (newBullet) {
                newBullet = false;
            }
            // Guns do not wear out in a match.
            int newDurability = managed ? state.durability() : state.durability() + 1;
            boolean exhausted = !managed && newDurability >= state.maxDurability();
            if (exhausted) {
                ItemStack exhaustedGun = player.getInventory().getItemInMainHand();
                if (!consumeGunBreakProtection(exhaustedGun)) {
                    player.getInventory().setItemInMainHand(new ItemStack(Material.AIR));
                    ReloadSession brokenReload = reloadSessions.get(player.getUniqueId());
                    if (brokenReload != null) {
                        endReloadSession(player, player.getUniqueId(), brokenReload, ActionTimeline.EndReason.ABORTED);
                    }
                } else {
                    if (!rewriteHeldProxy(player, state.withDurability(0), newAmmo, newBullet)) {
                        plugin.getLogger().warning("[TaczBridge] rewriteHeldProxy failed after authorized break gun="
                                + gunId + " player=" + player.getName());
                    }
                    player.sendMessage("§b护碎符生效，枪械已恢复耐久。");
                }
                player.updateInventory();
            } else if (!setProxyAtSlot(player, player.getInventory().getHeldItemSlot(), state.withDurability(newDurability), newAmmo, newBullet)) {
                plugin.getLogger().warning("[TaczBridge] rewriteHeldProxy failed after authorized shot gun="
                        + gunId + " player=" + player.getName());
            }
            if (ZeusDamageRule.isZeus(gunId)) {
                if (managed) {
                    rechargeZeus(player, state);
                } else {
                    player.getInventory().setItemInMainHand(new ItemStack(Material.AIR));
                    player.updateInventory();
                }
            }

            for (Map.Entry<LivingEntity, HitAggregate> entry : hits.entrySet()) {
                dispatchGunHit(player, entry.getKey(), gunId, profile, entry.getValue());
            }
            if (blast != null && blastAt != null) {
                java.util.Set<UUID> struck = new java.util.HashSet<>();
                for (LivingEntity entity : hits.keySet()) struck.add(entity.getUniqueId());
                scheduleExplosion(player, blastAt, blast.damage(), blast.radius(), 1, struck, Particle.EXPLOSION);
            }

            if (!blockImpacts.isEmpty()) {
                byte[] impactPacket = buildBlockImpactsPacket(sequence, gunId, blockImpacts);
                if (impactPacket != null) {
                    TaczMux.send(plugin, player, TaczChannels.S2C_BRIDGE_BLOCK_IMPACTS, impactPacket);
                    java.util.Set<UUID> impactRecipients = new java.util.HashSet<>();
                    for (BlockImpact impact : blockImpacts) {
                        Location impactCenter = new Location(player.getWorld(), impact.x(), impact.y(), impact.z());
                        Collection<Entity> impactViewers = player.getWorld().getNearbyEntities(
                                impactCenter, DEFAULT_GUN_BROADCAST_RANGE, DEFAULT_GUN_BROADCAST_RANGE,
                                DEFAULT_GUN_BROADCAST_RANGE,
                                // Holes and tracers are seen even when the shooter stands in smoke.
                                entity -> entity instanceof Player && entity != player);
                        for (Entity viewer : impactViewers) {
                            if (impactRecipients.add(viewer.getUniqueId())) {
                                TaczMux.send(plugin, (Player) viewer, TaczChannels.S2C_BRIDGE_BLOCK_IMPACTS, impactPacket);
                            }
                        }
                    }
                }
            }

            Location visualStart = muzzleLoc;
            // Out of a silencer nobody sees the bullets fly: 0 in the files of these guns.
            if (!ballisticTrails.isEmpty() && !Silencer.on(cs2, state)) {
                for (BallisticTrail trail : ballisticTrails.subList(0, Math.min(8, ballisticTrails.size()))) {
                    sendBallisticTrail(player, visualStart, trail.end(), rocket, gunId, state.displayId(), ammoProfile.ammoId(),
                            trail.initialVelocity(), ammoProfile.projectileGravity(), ammoProfile.projectileFriction(),
                            rocket && rocketFlight != null ? rocketFlight.ticks() : null);
                }
            }

            // Send the shoot-confirmation packet so the client triggers cooldown and
            // broadcasts the muzzle-flash animation to spectators.
            byte[] shootPacket = buildGunShootPacket(player.getEntityId());
            TaczMux.send(plugin, player, TaczChannels.S2C_GUN_SHOOT, shootPacket);
            TaczMux.send(plugin, player, TaczChannels.S2C_GUN_FIRE, shootPacket);
            if (plugin.isDebug()) {
                plugin.getLogger().info("[TaczBridge][shoot-accepted] player=" + player.getName()
                        + " gun=" + gunId + " sequence=" + sequence
                        + " impacts=" + blockImpacts.size() + " trails=" + ballisticTrails.size());
            }

            // 消音器：别人听到的是消音枪声，而且传得更近（distance_addend 为负）。
            boolean inMatch = plugin.getCombatGate().isManaged(player);
            ShotSound.Shot shot = inMatch ? ShotSound.inMatch(cs2, state)
                    : new ShotSound.Shot(effects.useSilenceSound() ? "silence_3p" : ShotSound.PLAIN, effects.soundDistance(ShotSound.RANGE));
            sendShot(player, player.getEntityId(), gunId, state.displayId(), shot, inMatch, player.getEyeLocation());
            // P5 (带宽): 48-block radius is ample for muzzle-flash visibility and cuts the
            // per-shot fan-out vs. the old 64. The shooter already got the packet above, so
            // the predicate excludes self to avoid a duplicate send.
            Collection<Entity> nearby = player.getWorld().getNearbyEntities(
                    player.getLocation(), DEFAULT_GUN_BROADCAST_RANGE, DEFAULT_GUN_BROADCAST_RANGE,
                    DEFAULT_GUN_BROADCAST_RANGE,
                    e -> e instanceof Player && e != player && canSeeShooterVisual((Player) e, player));
            byte[] fireTimeline = ActionTimeline.start(player.getEntityId(), ActionTimeline.nextSequence(),
                    ActionTimeline.Action.FIRE, 0L, FIRE_ACTION_MS, 0);
            for (Entity spectator : nearby) {
                TaczMux.send(plugin, (Player) spectator, TaczChannels.S2C_ACTION_TIMELINE, fireTimeline);
                TaczMux.send(plugin, (Player) spectator, TaczChannels.S2C_GUN_SHOOT, shootPacket);
                TaczMux.send(plugin, (Player) spectator, TaczChannels.S2C_GUN_FIRE, shootPacket);
            }
        });
    }

    // ── Draw gun ──────────────────────────────────────────────────────────────

    /**
     * Handles {@code c2s_player_draw_gun}.
     *
     * <p>The TACZ client expects {@code s2c_gundraw} in response.
     * Without this reply the client blocks on the network thread waiting for
     * the confirmation, keep-alive responses stop, and the server times out the
     * player ~30 s later.
     *
     * <p>Payload (ServerMessageGunDraw):
     * <pre>VarInt entityId | ItemStack previousGun | ItemStack currentGun</pre>
     * We send empty (air) ItemStacks for both since we don't hold TACZ item data.
     */
    private void handleDrawGun(Player player) {
        HandQueue hand = hands.get(player.getUniqueId());
        if (hand != null) hand.switched();
        if (plugin.isDebug())
            plugin.getLogger().info("[TaczBridge] " + player.getName() + " TACZ action: draw_gun");

        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            byte[] pkt = buildEntityDualItemPacket(player.getEntityId());
            TaczMux.send(plugin, player, TaczChannels.S2C_GUN_DRAW, pkt);
            // The client lowers the scope with every draw and says nothing about it. Kept here, the same sniper rifle
            // would come back scoped: at half the speed, and exact from the hip.
            if (aiming.remove(player.getUniqueId()) != null && plugin.getMoveSpeed() != null) plugin.getMoveSpeed().apply(player);
            // Observers: a weapon switch ends any aim, and a drawn gun gets a DRAW state.
            broadcastAimEnd(player, ActionTimeline.EndReason.CANCELLED);
            ProxyItemReader.ProxyState drawn = ProxyItemReader.readState(player.getInventory().getItemInMainHand());
            if (drawn != null) {
                // An empty Zeus somebody else fired goes on charging in the new owner's hands.
                if (drawn.instanceId() != null && ZeusDamageRule.isZeus(drawn.gunId()) && roundsIn(drawn) == 0) {
                    refillZeusLater(player, drawn.instanceId());
                }
                sendTimeline(actionObservers(player), ActionTimeline.start(player.getEntityId(),
                        ActionTimeline.nextSequence(), ActionTimeline.Action.DRAW, 0L, DRAW_ACTION_MS, 0));
                sendHands(player, drawn.gunId(), drawn.displayId(), HandSound.DRAW);
            }
        }, null);
    }

    // ── Reload ────────────────────────────────────────────────────────────────

    /**
     * Handles {@code c2s_player_reload}.
     *
     * <p>Sends {@code s2c_gun_reload} confirmation so the client's reload
     * animation state machine can proceed. Without this the client loops
     * waiting for server acknowledgment.
     *
     * <p>Payload (ServerMessageGunReload):
     * <pre>VarInt entityId | ItemStack gunItem</pre>
     */
    private void handleReload(Player player) {
        if (plugin.isDebug())
            plugin.getLogger().info("[TaczBridge] " + player.getName() + " TACZ action: reload");

        UUID playerId = player.getUniqueId();
        long requestedEpoch = nextReloadEpoch(playerId);
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline() || currentReloadEpoch(playerId) != requestedEpoch) return;

            // ── 服务端权威换弹 ────────────────────────────────────────────────
            // 必须先完成全部校验，再创建 epoch/session 或回发 S2C。
            ItemStack held = player.getInventory().getItemInMainHand();
            ProxyItemReader.ProxyState state = ProxyItemReader.readState(held);
            if (state == null) return; // 手中不是代理枪
            if (!plugin.getCombatGate().allows(player, TaczCombatAction.GUN_RELOAD, state.gunId())) return;

            ReloadSession active = reloadSessions.get(playerId);
            if (active != null) return; // 幂等：不替换 deadline，也不重播动画
            if (silencing.containsKey(playerId)) return;

            GunAmmoStore.Profile profile = plugin.getAmmoStore().get(state.gunId());
            // 比赛里的 CS2 枪按 CS2 的弹匣容量换弹（AWP 5 发、M4A1-S 20 发），比赛外是枪包容量。
            int baseCapacity = cn.yaoguang.taczbridge.integration.ArenaReserveAmmo.magazine(
                    cs2For(player, state.gunId()), profile.capacity());
            int capacity = effectiveCapacity(state, baseCapacity);
            Cs2WeaponDefinition cs2 = cs2For(player, state.gunId());
            if (cs2 != null) {
                if (roundsIn(state) >= cs2.magazine) return;
                if (player.getGameMode() != GameMode.CREATIVE && countAmmoProxies(player, state.gunId()) <= 0) return;
            } else if (plugin.getCombatGate().isManaged(player) && ZeusDamageRule.isZeus(state.gunId())) {
                return; // it charges on its own
            } else if (state.ammo() >= capacity
                    && (profile.isOpenBolt() || state.bulletInBarrel())) return; // 已满

            int slot = player.getInventory().getHeldItemSlot();
            String instanceId = state.instanceId();
            if (instanceId == null) {
                instanceId = UUID.randomUUID().toString();
                state = withInstanceId(state, instanceId);
                if (!rewriteProxyAtSlot(player, slot, state, state.ammo(), state.bulletInBarrel())) return;
            }

            boolean wasEmpty = state.ammo() <= 0 && !state.bulletInBarrel();
            boolean shellReload = cs2 != null ? cs2.singleShell
                    : profile.shellReload() && plugin.getCombatGate().isManaged(player);
            long reloadMillis = shellReload ? profile.reloadFeedMillis(wasEmpty) : profile.reloadMillis(wasEmpty);
            long shellMillis = profile.reloadFeedMillis(false);
            if (cs2 != null && cs2.reloadSeconds > 0.0) {
                shellMillis = Math.round(cs2.reloadSeconds * 1000.0);
                reloadMillis = shellReload ? Math.round(cs2.firstShellSeconds * 1000.0) : shellMillis;
            }
            long delayTicks = Math.max(1L, (reloadMillis + 49L) / 50L);
            long timelineSequence = ActionTimeline.nextSequence();
            // Shell reloads feed one round per tick; the nominal length covers every missing round. The END
            // packet still reports the real finish, so this is only the observer's initial estimate.
            long nominalReloadMillis = shellReload
                    ? reloadMillis + Math.max(0, capacity - state.ammo() - 1) * shellMillis
                    : reloadMillis;
            ReloadSession session = new ReloadSession(instanceId, state.gunId(), slot,
                    requestedEpoch, baseCapacity, shellReload, shellMillis, cs2,
                    timelineSequence, System.currentTimeMillis());
            if (reloadSessions.putIfAbsent(playerId, session) != null) return;
            // The shots before it stay on record: starting and cancelling a reload must not calm the gun.
            sendHands(player, state.gunId(), state.displayId(), wasEmpty ? HandSound.RELOAD_EMPTY : HandSound.RELOAD);

            // Broadcast reload to the shooter and nearby clients so third-person observers
            // receive the same reload event as the player who initiated it.
            byte[] pkt = buildEntityItemPacket(player.getEntityId());
            TaczMux.send(plugin, player, TaczChannels.S2C_GUN_RELOAD, pkt);
            Collection<Entity> nearbyReload = player.getWorld().getNearbyEntities(
                    player.getLocation(), DEFAULT_GUN_BROADCAST_RANGE, DEFAULT_GUN_BROADCAST_RANGE,
                    DEFAULT_GUN_BROADCAST_RANGE,
                    e -> e instanceof Player && e != player && canSeeShooterVisual((Player) e, player));
            int reloadFlags = ActionTimeline.FLAG_INTERRUPTIBLE
                    | (wasEmpty ? ActionTimeline.FLAG_EMPTY_RELOAD : 0)
                    | (shellReload ? ActionTimeline.FLAG_SHELL_RELOAD : 0);
            byte[] reloadTimeline = ActionTimeline.start(player.getEntityId(), timelineSequence,
                    ActionTimeline.Action.RELOAD, 0L, nominalReloadMillis, reloadFlags);
            for (Entity spectator : nearbyReload) {
                // Timeline first: a v1 client then ignores the legacy fixed-duration marker that follows.
                TaczMux.send(plugin, (Player) spectator, TaczChannels.S2C_ACTION_TIMELINE, reloadTimeline);
                TaczMux.send(plugin, (Player) spectator, TaczChannels.S2C_GUN_RELOAD, pkt);
            }

            scheduleReloadTick(player, playerId, session, delayTicks);
        }, null);
    }

    private void scheduleReloadTick(Player player, UUID playerId, ReloadSession session, long delayTicks) {
        player.getScheduler().runDelayed(plugin, delayed -> applyReloadTick(player, playerId, session),
                () -> reloadSessions.remove(playerId, session), delayTicks);
    }

    private void applyReloadTick(Player player, UUID playerId, ReloadSession session) {
        if (!player.isOnline()) {
            reloadSessions.remove(playerId, session);
            return;
        }
        ReloadSession current = reloadSessions.get(playerId);
        if (current != session) return;

        int targetSlot = findGunSlot(player, current.instanceId(), current.preferredSlot());
        if (targetSlot < 0) {
            endReloadSession(player, playerId, current, ActionTimeline.EndReason.ABORTED);
            return;
        }
        ProxyItemReader.ProxyState nowState = ProxyItemReader.readState(
                player.getInventory().getItem(targetSlot));
        if (nowState == null || !current.gunId().equals(nowState.gunId())) {
            endReloadSession(player, playerId, current, ActionTimeline.EndReason.ABORTED);
            return;
        }

        if (current.cs2() != null) {
            applyMatchReload(player, playerId, current, targetSlot, nowState);
            return;
        }
        boolean bulletInBarrel = nowState.bulletInBarrel();
        int currentCapacity = effectiveCapacity(nowState, current.baseCapacity());
        // 闭锁枪械换弹完成后，只要弹匣有弹就应自动上膛（bulletInBarrel=true）。
        // 若开枪时 HasBulletInBarrel 曾被漏置为 false，此处统一修正，
        // 防止换弹后仍残留 static_bolt_caught（空仓挂机）动画。
        // 手动枪机（MANUAL_ACTION）换弹后需用户手动拉栓，不在此处设置。
        if (currentCapacity > 0) {
            GunAmmoStore.Profile completionProfile = plugin.getAmmoStore().get(current.gunId());
            if (!completionProfile.isOpenBolt() && !completionProfile.isManualAction()) {
                bulletInBarrel = true;
            }
        }

        if (current.shellReload()) {
            int missing = Math.max(0, currentCapacity - nowState.ammo());
            if (missing <= 0) {
                rewriteProxyAtSlot(player, targetSlot, nowState, nowState.ammo(), bulletInBarrel);
                endReloadSession(player, playerId, current, ActionTimeline.EndReason.COMPLETED);
                return;
            }
            int loaded = player.getGameMode() == GameMode.CREATIVE
                    ? 1
                    : consumeAmmoProxies(player, 1, nowState.gunId());
            if (loaded <= 0) {
                endReloadSession(player, playerId, current, ActionTimeline.EndReason.ABORTED);
                return;
            }
            int newAmmo = Math.min(currentCapacity, nowState.ammo() + loaded);
            if (!rewriteProxyAtSlot(player, targetSlot, nowState, newAmmo, bulletInBarrel)) {
                endReloadSession(player, playerId, current, ActionTimeline.EndReason.ABORTED);
                return;
            }
            if (plugin.isDebug()) {
                plugin.getLogger().info("[TaczBridge] " + player.getName()
                        + " shell reload: " + current.gunId() + " -> "
                        + newAmmo + "/" + currentCapacity + " [slot=" + targetSlot + "]");
            }
            if (newAmmo >= currentCapacity) {
                endReloadSession(player, playerId, current, ActionTimeline.EndReason.COMPLETED);
                return;
            }
            long nextTicks = Math.max(1L, (current.shellMillis() + 49L) / 50L);
            scheduleReloadTick(player, playerId, session, nextTicks);
            return;
        }

        int missing = Math.max(0, currentCapacity - nowState.ammo());
        int loaded;
        if (player.getGameMode() == GameMode.CREATIVE) {
            loaded = missing;
        } else {
            loaded = consumeAmmoProxies(player, missing, nowState.gunId());
        }
        if (loaded <= 0 && missing > 0) {
            endReloadSession(player, playerId, current, ActionTimeline.EndReason.ABORTED);
            return;
        }
        int newAmmo = Math.min(currentCapacity, nowState.ammo() + loaded);
        if (rewriteProxyAtSlot(player, targetSlot, nowState, newAmmo, bulletInBarrel)) {
            endReloadSession(player, playerId, current, ActionTimeline.EndReason.COMPLETED);
            if (plugin.isDebug()) {
                plugin.getLogger().info("[TaczBridge] " + player.getName()
                        + " reload complete: " + current.gunId() + " -> "
                        + currentCapacity + " rounds [slot=" + targetSlot + "]");
            }
        }
    }

    /** CS2 reload: a fresh magazine, or one shell after the other. */
    private void applyMatchReload(Player player, UUID playerId, ReloadSession session, int slot,
                                  ProxyItemReader.ProxyState gun) {
        Cs2WeaponDefinition cs2 = session.cs2();
        boolean creative = player.getGameMode() == GameMode.CREATIVE;
        int wanted = session.shellReload() ? Math.min(cs2.magazine, roundsIn(gun) + 1) : cs2.magazine;
        MatchMagazine.Reload reload = MatchMagazine.reload(roundsIn(gun), wanted,
                creative ? Integer.MAX_VALUE : countAmmoProxies(player, gun.gunId()),
                cs2.discardMagazine && !session.shellReload());
        if (reload.takenFromReserve() <= 0) {
            endReloadSession(player, playerId, session, ActionTimeline.EndReason.ABORTED);
            return;
        }
        if (!creative) consumeAmmoProxies(player, reload.takenFromReserve(), gun.gunId());
        MatchMagazine.Load load = MatchMagazine.load(reload.total(),
                plugin.getAmmoStore().get(gun.gunId()).isOpenBolt());
        boolean written = rewriteProxyAtSlot(player, slot, gun, load.ammo(), load.chambered());
        if (written && session.shellReload() && reload.total() < cs2.magazine) {
            sendHands(player, gun.gunId(), gun.displayId(), HandSound.SHELL);
            scheduleReloadTick(player, playerId, session, Math.max(1L, (session.shellMillis() + 49L) / 50L));
            return;
        }
        if (written && session.shellReload()) sendHands(player, gun.gunId(), gun.displayId(), HandSound.RELOAD_END);
        endReloadSession(player, playerId, session,
                written ? ActionTimeline.EndReason.COMPLETED : ActionTimeline.EndReason.ABORTED);
    }

    private static int roundsIn(ProxyItemReader.ProxyState gun) {
        return gun.ammo() + (gun.bulletInBarrel() ? 1 : 0);
    }

    private int countAmmoProxies(Player player, String gunId) {
        return ProxyItemReader.countAmmo(player.getInventory(), plugin.getAmmoStore().getAmmoId(gunId), gunId);
    }

    /** CS2: an empty Zeus stays in the hand and is ready again after 30 seconds. */
    private void rechargeZeus(Player player, ProxyItemReader.ProxyState fired) {
        ProxyItemReader.ProxyState empty = fired.instanceId() != null ? fired
                : withInstanceId(fired, UUID.randomUUID().toString());
        rewriteHeldProxy(player, empty, 0, false);
        long now = System.currentTimeMillis();
        zeusReadyAt.values().removeIf(readyAt -> readyAt < now - 600_000L);
        zeusReadyAt.put(empty.instanceId(), now + ZeusDamageRule.RECHARGE_TICKS * 50L);
        refillZeusLater(player, empty.instanceId());
    }

    /** Whoever holds the Zeus when it is ready gets it loaded: it may have changed hands. */
    private void refillZeusLater(Player player, String instanceId) {
        Long readyAt = zeusReadyAt.get(instanceId);
        if (readyAt == null) return;
        long ticks = ZeusDamageRule.ticksUntil(readyAt, System.currentTimeMillis());
        player.getScheduler().runDelayed(plugin, task -> {
            Long due = zeusReadyAt.get(instanceId);
            // Fired again meanwhile: that shot has its own timer.
            if (due == null || due > System.currentTimeMillis() + 100L) return;
            int slot = findGunSlot(player, instanceId, 0);
            ProxyItemReader.ProxyState state = slot < 0 ? null
                    : ProxyItemReader.readState(player.getInventory().getItem(slot));
            if (state == null) return;
            zeusReadyAt.remove(instanceId);
            if (roundsIn(state) == 0) rewriteProxyAtSlot(player, slot, state, 1, false);
        }, null, ticks);
    }

    /** Players a bullet can hit, where the shooter saw them. */
    private List<Cs2BulletTrace.Target> matchTargets(Player shooter) {
        List<Cs2BulletTrace.Target> targets = new ArrayList<>();
        int ping = shooter.getPing();
        for (Player candidate : shooter.getWorld().getPlayers()) {
            if (!isShootableTarget(candidate, shooter)) continue;
            targets.add(new Cs2BulletTrace.Target(candidate, plugin.getMovementTracker() == null
                    ? candidate.getBoundingBox() : plugin.getMovementTracker().seenBy(ping, candidate)));
        }
        return targets;
    }

    /** Adds the first mob in the way, so shooting-range targets keep working. */
    private static List<Cs2BulletTrace.Target> withMobs(List<Cs2BulletTrace.Target> players, Player shooter,
                                                        Location eye, Vector direction, double range, Barriers barriers) {
        RayTraceResult wall = barriers.trace(shooter.getWorld(), eye, direction, range);
        double reach = ownedReach(shooter.getWorld(), eye, direction, wall == null || wall.getHitPosition() == null ? range
                : eye.toVector().distance(wall.getHitPosition()));
        if (reach <= 0.0) return players;
        RayTraceResult mob = shooter.getWorld().rayTraceEntities(eye, direction, reach, 0.0,
                candidate -> !(candidate instanceof Player) && isShootableTarget(candidate, shooter));
        if (mob == null || !(mob.getHitEntity() instanceof LivingEntity living)) return players;
        List<Cs2BulletTrace.Target> all = new ArrayList<>(players);
        all.add(new Cs2BulletTrace.Target(living, living.getBoundingBox()));
        return all;
    }

    /**
     * How far one may look for entities along this line. Folia refuses to search in a box that reaches into
     * another region, and a shot over the edge of a map goes a long way.
     */
    private static double ownedReach(World world, Location from, Vector direction, double range) {
        Vector way = direction.clone().normalize();
        for (double reach = range; reach > 0.0; reach -= 16.0) {
            double x = from.getX() + way.getX() * reach;
            double z = from.getZ() + way.getZ() * reach;
            if (Bukkit.isOwnedByCurrentRegion(world, (int) Math.floor(Math.min(from.getX(), x) - 3.0) >> 4, (int) Math.floor(Math.min(from.getZ(), z) - 3.0) >> 4,
                    (int) Math.floor(Math.max(from.getX(), x) + 3.0) >> 4, (int) Math.floor(Math.max(from.getZ(), z) + 3.0) >> 4)) return reach;
        }
        return 0.0;
    }

    /** m_flDeployDuration of the knife, the grenades and the Zeus, and of the C4. */
    private static final double DEPLOY_SECONDS = 1.0;
    private static final double C4_DEPLOY_SECONDS = 1.233333;

    /** Starts the draw time of what a player switched to. Called when the held slot changes. */
    private void handleSilencer(Player player, byte[] message) {
        if (message == null || message.length != 1) return;
        boolean on = message[0] != 0;
        UUID id = player.getUniqueId();
        player.getScheduler().run(plugin, task -> {
            ProxyItemReader.ProxyState gun = player.isOnline() && !player.isDead() ? ProxyItemReader.readState(player.getInventory().getItemInMainHand()) : null;
            Cs2WeaponDefinition weapon = gun == null ? null : cs2For(player, gun.gunId());
            if (weapon == null || !weapon.usesSecondaryWhenSilenced() || Silencer.on(weapon, gun) == on
                    || isDeploying(player, gun.gunId()) || reloadSessions.containsKey(id)) return;
            long nanos = Math.round(Silencer.SECONDS * 1.0e9);
            Deploy hands = new Deploy(gun.gunId(), System.nanoTime() + nanos);
            draws(id).take(gun.gunId(), gun.gunId(), nanos, System.nanoTime());
            silencing.put(id, hands);
            player.getScheduler().runDelayed(plugin, done -> {
                if (!silencing.remove(id, hands) || !player.isOnline() || player.isDead()) return;
                int slot = player.getInventory().getHeldItemSlot();
                ProxyItemReader.ProxyState now = ProxyItemReader.readState(player.getInventory().getItem(slot));
                if (now == null || !java.util.Objects.equals(now.instanceId(), gun.instanceId()) || !now.gunId().equals(gun.gunId())) return;
                rewriteProxyAtSlot(player, slot, Silencer.with(now, Silencer.part(now.gunId(), plugin.getAttachmentMetadata()), on), now.ammo(), now.bulletInBarrel());
            }, null, Math.round((Silencer.SECONDS - Silencer.RAISE_SECONDS) * 20.0));
        }, null);
    }

    /** Shots and swings that left the client before the switch the server is about to make. On the player's own thread. */
    public void beforeSwitch(Player player) {
        HandQueue hand = hands.get(player.getUniqueId());
        if (hand != null) hand.beforeSwitch(error -> plugin.getLogger().log(java.util.logging.Level.WARNING, "[TaczBridge] a shot before a switch failed", error));
    }

    /** Runs what is done with the item in the hand: on the player's own thread, and before a switch that was sent after it. */
    private void withTheHand(Player player, Runnable action) {
        HandQueue hand = hands.computeIfAbsent(player.getUniqueId(), ignored -> new HandQueue());
        hand.add(action);
        player.getScheduler().run(plugin, task -> hand.rest(), null);
    }

    public void noteWeaponSwitch(Player player, ItemStack next) {
        silencing.remove(player.getUniqueId());
        String id = heldId(next);
        if (!plugin.getCombatGate().isManaged(player)) {
            deploying.remove(player.getUniqueId());
            return;
        }
        double seconds = id == null ? 0.0 : deploySeconds(player, next, id);
        long nanos = seconds > 0.0 ? Math.round(seconds * 1.0e9) - MAX_EARLY_SHOT_MS * 1_000_000L : 0L;
        draws(player.getUniqueId()).take(heldId(player.getInventory().getItemInMainHand()), id, nanos, System.nanoTime());
    }

    private Draws draws(UUID player) { return deploying.computeIfAbsent(player, key -> new Draws()); }

    private double deploySeconds(Player player, ItemStack item, String id) {
        if (ProxyItemReader.readThrowableId(item) != null) return C4Variant.isPlantable(id) ? C4_DEPLOY_SECONDS : DEPLOY_SECONDS;
        if (ProxyItemReader.readMeleeId(item) != null || ZeusDamageRule.isZeus(id)
                || KnifeDamage.isKnifeGun(id, plugin.getAmmoStore().get(id).ammoId())) return DEPLOY_SECONDS;
        Cs2WeaponDefinition cs2 = cs2For(player, id);
        return cs2 == null ? 0.0 : cs2.deploySeconds;
    }

    private static String heldId(ItemStack item) {
        String gun = ProxyItemReader.readGunId(item);
        if (gun != null) return gun;
        String melee = ProxyItemReader.readMeleeId(item);
        return melee != null ? melee : ProxyItemReader.readThrowableId(item);
    }

    /** @param id of the gun, knife, grenade or C4 that is about to be used */
    private boolean isDeploying(Player player, String id) {
        Draws draws = deploying.get(player.getUniqueId());
        return draws != null && draws.tooEarly(id, System.nanoTime());
    }

    /** A grenade that is not in the hand any more: the next weapon came into it in the same moment. */
    private boolean justHeld(Player player, String id) {
        if (!plugin.getCombatGate().isManaged(player)) return true;
        Draws draws = deploying.get(player.getUniqueId());
        return draws != null && draws.justHeld(id, System.nanoTime());
    }

    private int consumeAmmoProxies(Player player, int needed, String gunId) {
        if (needed <= 0) return 0;
        int loaded = 0;
        String expected = plugin.getAmmoStore().getAmmoId(gunId);
        if (expected == null) return 0;
        for (int slot = 0; slot < 36 && loaded < needed; slot++) {
            ItemStack item = player.getInventory().getItem(slot);
            if (!ProxyItemReader.isAmmoFor(item, expected, gunId)) continue;
            int take = Math.min(item.getAmount(), needed - loaded);
            item.setAmount(item.getAmount() - take);
            loaded += take;
        }
        if (loaded > 0) player.updateInventory();
        return loaded;
    }
    private long nextReloadEpoch(UUID playerId) {
        return reloadEpochs.compute(playerId, (ignored, epoch) -> {
            if (epoch == null) return new AtomicLong(1L);
            epoch.incrementAndGet();
            return epoch;
        }).get();
    }

    private long currentReloadEpoch(UUID playerId) {
        AtomicLong epoch = reloadEpochs.get(playerId);
        return epoch == null ? 0L : epoch.get();
    }

    /** 该玩家是否存在进行中的权威换弹会话。 */
    private boolean isReloading(Player player) {
        return reloadSessions.containsKey(player.getUniqueId());
    }

    /** 托管场内管装弹：开火取消剩余装填并放行射击。 */
    private boolean interruptShellReloadForShot(Player player, ProxyItemReader.ProxyState state) {
        UUID playerId = player.getUniqueId();
        ReloadSession session = reloadSessions.get(playerId);
        if (session == null || !session.shellReload()) return false;
        if (!plugin.getCombatGate().isManaged(player)) return false;
        nextReloadEpoch(playerId);
        endReloadSession(player, playerId, session, ActionTimeline.EndReason.INTERRUPTED);
        if (plugin.isDebug()) {
            plugin.getLogger().info("[TaczBridge] " + player.getName()
                    + " interrupted shell reload to shoot: " + state.gunId());
        }
        return true;
    }

    private ProxyItemReader.ProxyState withInstanceId(
            ProxyItemReader.ProxyState state, String instanceId) {
        return new ProxyItemReader.ProxyState(state.gunId(), instanceId, state.ammo(),
                state.fireMode(), state.bulletInBarrel(), state.displayId(),
                state.attachmentLock(), state.attachments(), state.enchantments(), state.durability(), state.maxDurability());
    }

    private int findGunSlot(Player player, String instanceId, int preferredSlot) {
        if (preferredSlot >= 0 && preferredSlot < player.getInventory().getSize()) {
            ProxyItemReader.ProxyState preferred = ProxyItemReader.readState(
                    player.getInventory().getItem(preferredSlot));
            if (preferred != null && instanceId.equals(preferred.instanceId())) return preferredSlot;
        }
        for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
            if (slot == preferredSlot) continue;
            ProxyItemReader.ProxyState candidate = ProxyItemReader.readState(
                    player.getInventory().getItem(slot));
            if (candidate != null && instanceId.equals(candidate.instanceId())) return slot;
        }
        return -1;
    }

    private boolean rewriteProxyAtSlot(Player player, int slot,
                                       ProxyItemReader.ProxyState state,
                                       int newAmmo, boolean bulletInBarrel) {
        if (!setProxyAtSlot(player, slot, state, newAmmo, bulletInBarrel)) return false;
        player.updateInventory();
        return true;
    }

    /** Without sending the whole inventory: the game itself tells the client about the slot in the same tick. */
    private boolean setProxyAtSlot(Player player, int slot,
                                   ProxyItemReader.ProxyState state,
                                   int newAmmo, boolean bulletInBarrel) {
        float cmd = plugin.getGunRegistry().getCustomModelData(state.gunId());
        ProxyItemReader.ProxyState updated = new ProxyItemReader.ProxyState(
                state.gunId(), state.instanceId(), Math.max(0, newAmmo), state.fireMode(),
                bulletInBarrel, state.displayId(), state.attachmentLock(), state.attachments(),
                state.enchantments(), state.durability(), state.maxDurability());
        ItemStack previous = player.getInventory().getItem(slot);
        ItemStack rebuilt = ProxyGunFactory.create(updated, cmd, 1, previous);
        if (rebuilt == null) {
            plugin.getLogger().warning("[TaczBridge] rewriteProxyAtSlot: create returned null"
                    + " gunId=" + state.gunId() + " ammo=" + newAmmo + " slot=" + slot);
            return false;
        }
        ProxyGunFactory.applyDisplayName(rebuilt, plugin.getGunRegistry().getDisplayName(state.gunId()));
        player.getInventory().setItem(slot, rebuilt);
        return true;
    }

    /**
     * 用新的弹药/膛内状态重建手中代理纸，写回主手槽。
     *
     * <p>代理纸的 CustomModelData 由 GunRegistry 按 GunId 提供；GunId/FireMode/DisplayId
     * 保持不变，只更新 GunCurrentAmmoCount 与 HasBulletInBarrel。必须在拥有该玩家的
     * region 线程上调用。
     */
    private boolean rewriteHeldProxy(Player player, ProxyItemReader.ProxyState state,
                                     int newAmmo, boolean bulletInBarrel) {
        return rewriteProxyAtSlot(player, player.getInventory().getHeldItemSlot(),
                state, newAmmo, bulletInBarrel);
    }

    private static boolean consumeGunBreakProtection(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        var meta = item.getItemMeta();
        var pdc = meta.getPersistentDataContainer();
        org.bukkit.NamespacedKey key = new org.bukkit.NamespacedKey("ygenchantforge", "protect_break");
        int count = pdc.getOrDefault(key, org.bukkit.persistence.PersistentDataType.INTEGER, 0);
        if (count <= 0) return false;
        if (count == 1) pdc.remove(key);
        else pdc.set(key, org.bukkit.persistence.PersistentDataType.INTEGER, count - 1);
        java.util.List<String> lore = meta.hasLore() ? new java.util.ArrayList<>(meta.getLore()) : new java.util.ArrayList<>();
        lore.removeIf(line -> line != null && line.replaceAll("§.", "").trim().startsWith("护碎(防破碎)"));
        if (count > 1) lore.add("§d护碎(防破碎): §f" + (count - 1));
        meta.setLore(lore);
        item.setItemMeta(meta);
        return true;
    }
    private int effectiveCapacity(ProxyItemReader.ProxyState state, int baseCapacity) {
        ProxyItemReader.AttachmentState mag = state.attachment(AttachmentMetadataStore.Type.EXTENDED_MAG);
        if (mag == null) return baseCapacity;
        AttachmentMetadataStore.AttachmentProfile attachment =
                plugin.getAttachmentMetadata().attachment(mag.id());
        AttachmentMetadataStore.GunProfile gun = plugin.getAttachmentMetadata().gun(state.gunId());
        if (attachment == null || attachment.type() != AttachmentMetadataStore.Type.EXTENDED_MAG
                || gun == null || !gun.allows(AttachmentMetadataStore.Type.EXTENDED_MAG, mag.id(),
                plugin.getAttachmentMetadata().aliases())) {
            return baseCapacity;
        }
        return gun.capacityForLevel(baseCapacity,
                plugin.getAttachmentMetadata().extendedMagLevel(state.gunId(), mag.id()));
    }

    /** The tag tacz:intrinsic/slug of the default gun pack. */
    private static final java.util.Set<String> SLUGS = java.util.Set.of("tacz:ammo_mod_slug", "tacz:ammo_mod_he");

    private static boolean firesSlug(ProxyItemReader.ProxyState state) {
        if (state == null) return false;
        for (ProxyItemReader.AttachmentState attachment : state.attachments().values()) {
            if (attachment != null && attachment.id() != null && SLUGS.contains(attachment.id())) return true;
        }
        return false;
    }

    /** Everything the attachments installed on this gun change about it. */
    private AttachmentEffects attachmentEffects(ProxyItemReader.ProxyState state) {
        if (state == null || state.attachments().isEmpty()) return AttachmentEffects.NONE;
        List<String> ids = new ArrayList<>(state.attachments().size());
        for (ProxyItemReader.AttachmentState attachment : state.attachments().values()) {
            if (attachment != null && attachment.id() != null) ids.add(attachment.id());
        }
        return plugin.getAttachmentMetadata().effects(state.gunId(), ids);
    }

    // ── Attachment refit ───────────────────────────────────────────────────────

    private void handleRefit(Player player, byte[] message) {
        final int attachmentSlot;
        final int gunSlot;
        final AttachmentMetadataStore.Type packetType;
        try {
            ByteBuf buf = Unpooled.wrappedBuffer(message);
            if (!buf.isReadable(8)) return;
            attachmentSlot = buf.readInt();
            gunSlot = buf.readInt();
            packetType = AttachmentMetadataStore.Type.fromOrdinal(readVarIntStrict(buf));
            if (buf.isReadable() || packetType == null) return;
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) {
            return;
        }
        player.getScheduler().run(plugin, task -> {
            if (fixedGuns(player, "install")) return;
            installAttachment(player, attachmentSlot, gunSlot, packetType);
        }, null);
    }

    /** Every message rewrites the gun; the client sends one when it closes the screen. Our number. */
    private static final long LASER_APART_NANOS = 500_000_000L;
    private final Map<UUID, Long> lastLaserColor = new ConcurrentHashMap<>();

    /** @return null for a message that is none */
    static Map<AttachmentMetadataStore.Type, Integer> laserColors(byte[] message) {
        Map<AttachmentMetadataStore.Type, Integer> colors = new java.util.EnumMap<>(AttachmentMetadataStore.Type.class);
        try {
            ByteBuf buf = Unpooled.wrappedBuffer(message);
            int count = buf.readUnsignedByte();
            for (int i = 0; i < count; i++) {
                AttachmentMetadataStore.Type type = AttachmentMetadataStore.Type.fromOrdinal(readVarIntStrict(buf));
                if (type == null || colors.put(type, buf.readInt() & 0xFFFFFF) != null) return null;
            }
            return buf.isReadable() || colors.isEmpty() ? null : colors;
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) {
            return null;
        }
    }

    /** Only what is on the gun in the hand gets a colour, and a gun of a match stays as it is. */
    private void handleLaserColor(Player player, byte[] message) {
        Map<AttachmentMetadataStore.Type, Integer> colors = laserColors(message);
        if (colors == null) return;
        long now = System.nanoTime();
        Long before = lastLaserColor.get(player.getUniqueId());
        if (before != null && now - before < LASER_APART_NANOS) return;
        lastLaserColor.put(player.getUniqueId(), now);
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline() || player.isDead() || fixedGuns(player, "laser")) return;
            int slot = player.getInventory().getHeldItemSlot();
            ItemStack held = player.getInventory().getItem(slot);
            ProxyItemReader.ProxyState gun = ProxyItemReader.readState(held);
            // Proxy guns are paper and can stack.
            if (gun == null || held.getAmount() != 1 || gun.attachmentLock()) return;
            ProxyItemReader.ProxyState updated = gun;
            for (var entry : colors.entrySet()) {
                ProxyItemReader.AttachmentState part = gun.attachment(entry.getKey());
                if (part == null || ProxyGunFactory.laserColor(part.itemStackSnbt()) == entry.getValue()) continue;
                updated = updated.withAttachment(entry.getKey(), new ProxyItemReader.AttachmentState(part.id(),
                        ProxyGunFactory.withLaserColor(part.itemStackSnbt(), entry.getValue()), part.zoomNumber()), updated.ammo());
            }
            if (updated != gun) rewriteProxyAtSlot(player, slot, updated, updated.ammo(), updated.bulletInBarrel());
        }, null);
    }

    /** In a match the parts of a gun belong to it, such as the sight of the AUG. */
    private boolean fixedGuns(Player player, String action) {
        if (!plugin.getCombatGate().isManaged(player)) return false;
        logRefitReject(player, action, "in a match");
        return true;
    }

    /** Every refused install/unload leaves a line in the debug log; a silent drop is undiagnosable. */
    private void logRefitReject(Player player, String action, String reason) {
        if (!plugin.isDebug()) return;
        plugin.getLogger().info("[TaczBridge][refit-reject] player=" + player.getName()
                + " action=" + action + " reason=" + reason);
    }

    private static String describeSlot(ItemStack item) {
        if (item == null || item.getType().isAir()) return "empty";
        return item.getType() + "/" + ProxyItemReader.readProxyType(item);
    }

    private void installAttachment(Player player, int attachmentSlot, int gunSlot,
                                   AttachmentMetadataStore.Type packetType) {
        if (!player.isOnline()) return;
        if (!validMainInventorySlot(attachmentSlot) || !validMainInventorySlot(gunSlot)
                || attachmentSlot == gunSlot) {
            logRefitReject(player, "install", "bad slots attachment=" + attachmentSlot + " gun=" + gunSlot);
            return;
        }
        if (gunSlot != player.getInventory().getHeldItemSlot()) {
            logRefitReject(player, "install", "gun slot " + gunSlot + " is not the held slot "
                    + player.getInventory().getHeldItemSlot());
            return;
        }
        ItemStack gunItem = player.getInventory().getItem(gunSlot);
        ItemStack attachmentItem = player.getInventory().getItem(attachmentSlot);
        if (!ProxyGunFactory.TYPE_GUN.equals(ProxyItemReader.readProxyType(gunItem))
                || !ProxyGunFactory.TYPE_ATTACHMENT.equals(ProxyItemReader.readProxyType(attachmentItem))) {
            logRefitReject(player, "install", "slot contents gun[" + gunSlot + "]=" + describeSlot(gunItem)
                    + " attachment[" + attachmentSlot + "]=" + describeSlot(attachmentItem));
            return;
        }
        // Proxy guns are paper and can stack; one attachment must not end up on every gun of a stack.
        if (gunItem.getAmount() != 1) {
            logRefitReject(player, "install", "gun stack of " + gunItem.getAmount());
            return;
        }
        ProxyItemReader.ProxyState gun = ProxyItemReader.readState(gunItem);
        ProxyItemReader.AttachmentState attachment = ProxyItemReader.readAttachment(attachmentItem);
        if (gun == null || attachment == null) {
            logRefitReject(player, "install", "unreadable state gun=" + (gun != null)
                    + " attachment=" + (attachment != null));
            return;
        }
        if (gun.attachmentLock()) {
            logRefitReject(player, "install", "attachment lock on " + gun.gunId());
            return;
        }
        AttachmentMetadataStore.AttachmentProfile attachmentProfile =
                plugin.getAttachmentMetadata().attachment(attachment.id());
        AttachmentMetadataStore.GunProfile gunProfile = plugin.getAttachmentMetadata().gun(gun.gunId());
        if (attachmentProfile == null || gunProfile == null) {
            logRefitReject(player, "install", "not in attachments.yml: attachment=" + attachment.id()
                    + (attachmentProfile == null ? "(unknown)" : "") + " gun=" + gun.gunId()
                    + (gunProfile == null ? "(unknown)" : ""));
            return;
        }
        if (attachmentProfile.type() != packetType) {
            logRefitReject(player, "install", "type mismatch " + attachment.id() + " is "
                    + attachmentProfile.type() + ", packet says " + packetType);
            return;
        }
        if (!gunProfile.allows(packetType, attachment.id(), plugin.getAttachmentMetadata().aliases())) {
            logRefitReject(player, "install", gun.gunId() + " does not allow " + attachment.id()
                    + " (" + packetType + ")");
            return;
        }

        String canonicalAttachmentId = plugin.getAttachmentMetadata().canonicalAttachmentId(attachment.id());
        if (canonicalAttachmentId == null) return;
        ProxyItemReader.AttachmentState old = gun.attachment(packetType);
        // A built-in part is not an item: replacing it hands nothing back (it returns when the
        // replacement comes off again).
        boolean oldIsBuiltin = old != null
                && plugin.getAttachmentMetadata().isBuiltin(gun.gunId(), packetType, old.id());
        if (oldIsBuiltin) old = null;
        ItemStack returnedOld = old == null ? null : ProxyGunFactory.createAttachment(old.id(), 1);
        int attachmentCount = attachmentItem.getAmount();
        if (returnedOld != null && attachmentCount > 1
                && !hasCapacityFor(player, returnedOld, gunSlot, attachmentSlot)) {
            logRefitReject(player, "install", "no room to return " + old.id());
            return;
        }
        int capacity = effectiveCapacityAfterChange(gun, packetType, attachment.id());
        ProxyItemReader.AttachmentState trusted = new ProxyItemReader.AttachmentState(
                canonicalAttachmentId, ProxyGunFactory.attachmentItemSnbt(canonicalAttachmentId));
        ProxyItemReader.ProxyState updated = gun.withAttachment(packetType, trusted,
                Math.min(gun.ammo(), capacity));
        ItemStack rebuiltGun = ProxyGunFactory.create(updated,
                plugin.getGunRegistry().getCustomModelData(gun.gunId()), gunItem.getAmount(), gunItem);
        ItemStack remainingNew = attachmentCount <= 1 ? new ItemStack(Material.AIR)
                : ProxyGunFactory.createAttachment(attachment.id(), attachmentCount - 1);
        if (rebuiltGun == null || remainingNew == null || (old != null && returnedOld == null)) return;
        ProxyGunFactory.applyDisplayName(rebuiltGun, plugin.getGunRegistry().getDisplayName(gun.gunId()));

        player.getInventory().setItem(gunSlot, rebuiltGun);
        player.getInventory().setItem(attachmentSlot,
                attachmentCount == 1 && returnedOld != null ? returnedOld : remainingNew);
        if (returnedOld != null && attachmentCount > 1) {
            Map<Integer, ItemStack> leftovers = player.getInventory().addItem(returnedOld);
            if (!leftovers.isEmpty()) {
                player.getInventory().setItem(gunSlot, gunItem);
                player.getInventory().setItem(attachmentSlot, attachmentItem);
                return;
            }
        }
        refreshRefit(player);
        if (plugin.getMoveSpeed() != null) plugin.getMoveSpeed().apply(player);
        if (plugin.isDebug()) {
            plugin.getLogger().info("[TaczBridge][refit] player=" + player.getName() + " installed "
                    + canonicalAttachmentId + " (" + packetType + ") on " + gun.gunId());
        }
    }

    private void handleUnloadAttachment(Player player, byte[] message) {
        final int gunSlot;
        final AttachmentMetadataStore.Type packetType;
        try {
            ByteBuf buf = Unpooled.wrappedBuffer(message);
            if (!buf.isReadable(4)) return;
            gunSlot = buf.readInt();
            packetType = AttachmentMetadataStore.Type.fromOrdinal(readVarIntStrict(buf));
            if (buf.isReadable() || packetType == null) return;
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) {
            return;
        }
        player.getScheduler().run(plugin, task -> {
            if (!fixedGuns(player, "unload")) unloadAttachment(player, gunSlot, packetType);
        }, null);
    }

    private void unloadAttachment(Player player, int gunSlot, AttachmentMetadataStore.Type type) {
        if (!player.isOnline()) return;
        if (!validMainInventorySlot(gunSlot) || gunSlot != player.getInventory().getHeldItemSlot()) {
            logRefitReject(player, "unload", "gun slot " + gunSlot + " is not the held slot "
                    + player.getInventory().getHeldItemSlot());
            return;
        }
        ItemStack gunItem = player.getInventory().getItem(gunSlot);
        if (!ProxyGunFactory.TYPE_GUN.equals(ProxyItemReader.readProxyType(gunItem))) {
            logRefitReject(player, "unload", "slot contents gun[" + gunSlot + "]=" + describeSlot(gunItem));
            return;
        }
        if (gunItem.getAmount() != 1) {
            logRefitReject(player, "unload", "gun stack of " + gunItem.getAmount());
            return;
        }
        ProxyItemReader.ProxyState gun = ProxyItemReader.readState(gunItem);
        if (gun == null || gun.attachmentLock()) {
            logRefitReject(player, "unload", gun == null ? "unreadable gun state" : "attachment lock on " + gun.gunId());
            return;
        }
        ProxyItemReader.AttachmentState installed = gun.attachment(type);
        if (installed == null) {
            logRefitReject(player, "unload", "nothing installed in " + type + " on " + gun.gunId());
            return;
        }
        AttachmentMetadataStore.AttachmentProfile profile =
                plugin.getAttachmentMetadata().attachment(installed.id());
        if (profile == null || profile.type() != type) {
            logRefitReject(player, "unload", installed.id() + " is not a known " + type + " attachment");
            return;
        }
        if (plugin.getAttachmentMetadata().isBuiltin(gun.gunId(), type, installed.id())) {
            logRefitReject(player, "unload", installed.id() + " is built into " + gun.gunId());
            return;
        }
        ItemStack returned = ProxyGunFactory.createAttachment(installed.id(), 1);
        if (returned == null || !hasCapacityFor(player, returned, gunSlot, -1)) {
            logRefitReject(player, "unload", "no inventory room for " + installed.id());
            return;
        }

        int baseCapacity = plugin.getAmmoStore().get(gun.gunId()).capacity();
        int capacityAfterUnload = type == AttachmentMetadataStore.Type.EXTENDED_MAG
                ? baseCapacity : effectiveCapacity(gun, baseCapacity);
        // Taking a replacement off a slot with a built-in part puts the built-in part back.
        String builtinId = plugin.getAttachmentMetadata().builtin(gun.gunId(), type);
        ProxyItemReader.AttachmentState restored = builtinId == null ? null
                : new ProxyItemReader.AttachmentState(builtinId, ProxyGunFactory.attachmentItemSnbt(builtinId));
        ProxyItemReader.ProxyState updated = gun.withAttachment(type, restored,
                Math.min(gun.ammo(), capacityAfterUnload));
        ItemStack rebuiltGun = ProxyGunFactory.create(updated,
                plugin.getGunRegistry().getCustomModelData(gun.gunId()), gunItem.getAmount(), gunItem);
        if (rebuiltGun == null) return;
        ProxyGunFactory.applyDisplayName(rebuiltGun, plugin.getGunRegistry().getDisplayName(gun.gunId()));
        player.getInventory().setItem(gunSlot, rebuiltGun);
        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(returned);
        if (!leftovers.isEmpty()) {
            player.getInventory().setItem(gunSlot, gunItem);
            return;
        }
        refreshRefit(player);
        if (plugin.getMoveSpeed() != null) plugin.getMoveSpeed().apply(player);
    }

    private int effectiveCapacityAfterChange(ProxyItemReader.ProxyState gun,
                                             AttachmentMetadataStore.Type type, String newId) {
        int base = plugin.getAmmoStore().get(gun.gunId()).capacity();
        if (type != AttachmentMetadataStore.Type.EXTENDED_MAG) return effectiveCapacity(gun, base);
        AttachmentMetadataStore.AttachmentProfile attachment = plugin.getAttachmentMetadata().attachment(newId);
        AttachmentMetadataStore.GunProfile profile = plugin.getAttachmentMetadata().gun(gun.gunId());
        return attachment == null || profile == null ? base
                : profile.capacityForLevel(base,
                plugin.getAttachmentMetadata().extendedMagLevel(gun.gunId(), newId));
    }

    private static boolean validMainInventorySlot(int slot) {
        return slot >= 0 && slot < 36;
    }

    private static boolean hasCapacityFor(Player player, ItemStack item,
                                          int excludedSlot, int secondExcludedSlot) {
        int remaining = item.getAmount();
        for (int slot = 0; slot < 36; slot++) {
            if (slot == excludedSlot || slot == secondExcludedSlot) continue;
            ItemStack existing = player.getInventory().getItem(slot);
            if (existing == null || existing.getType().isAir()) return true;
            if (existing.isSimilar(item)) {
                remaining -= Math.max(0, existing.getMaxStackSize() - existing.getAmount());
                if (remaining <= 0) return true;
            }
        }
        return false;
    }

    private void refreshRefit(Player player) {
        player.updateInventory();
        TaczMux.send(plugin, player, TaczChannels.S2C_REFRESH_REFIT_SCREEN, new byte[0]);
    }

    /**
     * Handles {@code c2s_player_cancel_reload}.
     *
     * <p>No dedicated S2C cancel packet in TACZ — the reload state is reset
     * by the absence of a follow-up reload confirmation.  We only log here.
     */
    private void handleCancelReload(Player player) {
        if (plugin.isDebug())
            plugin.getLogger().info("[TaczBridge] " + player.getName() + " TACZ action: cancel_reload");

        UUID playerId = player.getUniqueId();
        long cancelEpoch = nextReloadEpoch(playerId);
        // 与 start 使用同一 player scheduler 串行化；epoch 还可淘汰尚未执行的 queued start。
        player.getScheduler().run(plugin, task -> {
            ReloadSession current = reloadSessions.get(playerId);
            if (current != null && current.generation() <= cancelEpoch) {
                endReloadSession(player, playerId, current, ActionTimeline.EndReason.CANCELLED);
            }
        }, null);
    }

    // ── Melee ─────────────────────────────────────────────────────────────────

    /**
     * Handles {@code c2s_player_melee}.
     *
     * <p>Sends {@code s2c_gun_melee} confirmation.
     *
     * <p>C2S payload: empty (light), or one VarInt action (0 = light, 1 = heavy).
     * Only knife guns tell the two apart; a bayonet or stock strike has one attack.
     *
     * <p>Payload (ServerMessageGunMelee):
     * <pre>VarInt entityId | ItemStack gunItem</pre>
     */
    private void handleMelee(Player player, byte[] message) {
        ShotAim aim = shotAims.remove(player.getUniqueId());
        if (message.length > 5) return;
        // When the click came, not when the server gets to it: after a slow tick two swings are done at once
        long now = System.currentTimeMillis();
        final boolean heavy;
        try {
            heavy = message.length > 0 && readVarIntStrict(Unpooled.wrappedBuffer(message)) == 1;
        } catch (IllegalArgumentException e) {
            return;
        }
        if (plugin.isDebug())
            plugin.getLogger().info("[TaczBridge] " + player.getName() + " TACZ action: melee"
                    + (heavy ? " (heavy)" : ""));

        withTheHand(player, () -> {
            if (!player.isOnline() || cannotAttack(player)) return;
            ProxyItemReader.ProxyState state = ProxyItemReader.readState(
                    player.getInventory().getItemInMainHand());
            if (state == null || !plugin.getCombatGate().allows(
                    player, TaczCombatAction.GUN_MELEE, state.gunId())) return;
            if (KnifeDamage.isKnifeGun(state.gunId(), plugin.getAmmoStore().get(state.gunId()).ammoId())) {
                swingKnifeGun(player, state.gunId(), !heavy, now, aim);
                return;
            }
            // CS2 has no blow with the gun.
            if (plugin.getCombatGate().isManaged(player)) return;
            Long coolUntil = gunMeleeCooldownUntil.get(player.getUniqueId());
            if (coolUntil != null && now < coolUntil) return;
            gunMeleeCooldownUntil.put(player.getUniqueId(), now + LIGHT_MELEE_COOLDOWN_MS);

            Location eyeLoc = eyeAtClick(player, aim);
            RayTraceResult result = traceMelee(player, eyeLoc, eyeLoc.getDirection());
            if (result != null && result.getHitEntity() instanceof LivingEntity target
                    && allowsPvpDamage(player, target, CombatGate.DamageKind.MELEE)) {
                GunDamageResolver.Profile profile = plugin.getDamageResolver().get(state.gunId());
                double damage = plugin.getGunBalance().enabled()
                        && !(target instanceof Player victim && plugin.getCombatGate().isManaged(victim))
                        ? plugin.getGunBalance().butt(state.gunId())
                        : plugin.getDamageResolver().normalizeDamage(profile.damageAtDistance(0.0));
                target.setNoDamageTicks(0);
                cn.yaoguang.taczbridge.listener.FirearmDamageListener.begin();
                try {
                    target.damage(damage, player);
                } finally {
                    cn.yaoguang.taczbridge.listener.FirearmDamageListener.end();
                }
                if (plugin.isDebug()) {
                    plugin.getLogger().info("[TaczBridge] " + player.getName()
                            + " TACZ melee hit " + target.getType()
                            + " for " + String.format("%.1f", damage)
                            + " dmg [gun=" + state.gunId() + "]");
                }
            }

            byte[] pkt = buildEntityItemPacket(player.getEntityId());
            TaczMux.send(plugin, player, TaczChannels.S2C_GUN_MELEE, pkt);
            Collection<Entity> nearby = player.getWorld().getNearbyEntities(player.getLocation(), DEFAULT_GUN_BROADCAST_RANGE, DEFAULT_GUN_BROADCAST_RANGE,
                    DEFAULT_GUN_BROADCAST_RANGE,
                    e -> e instanceof Player && e != player && canSeeShooterVisual((Player) e, player));
            byte[] meleeTimeline = ActionTimeline.start(player.getEntityId(), ActionTimeline.nextSequence(),
                    ActionTimeline.Action.MELEE, 0L, GUN_MELEE_ACTION_MS, 0);
            for (Entity spectator : nearby) {
                TaczMux.send(plugin, (Player) spectator, TaczChannels.S2C_ACTION_TIMELINE, meleeTimeline);
                TaczMux.send(plugin, (Player) spectator, TaczChannels.S2C_GUN_MELEE, pkt);
            }
        });
    }

    /** The eyes of the player, turned to where they looked at the click when their client told it. */
    private Location eyeAtClick(Player player, ShotAim aim) {
        Location eye = player.getEyeLocation();
        if (aim != null && aimBelieved(player)) aim.turn(eye);
        return eye;
    }

    /**
     * What a swing meets.
     *
     * @param hit    null when it meets nobody
     * @param behind whether it goes into the back
     */
    private record Blow(Location eye, RayTraceResult hit, boolean behind) {}

    /** As in CS2 the click decides who is hit and whether from behind; the wound comes when the blade is there. */
    private Blow blowOf(Player player, Location eye, double range) {
        RayTraceResult hit = traceMelee(player, eye, eye.getDirection(), range);
        return new Blow(eye, hit, hit != null && hit.getHitEntity() instanceof LivingEntity target && isBehind(player, target));
    }

    private static boolean isBehind(Player player, LivingEntity target) {
        var facing = target.getLocation().getDirection();
        var toAttacker = player.getLocation().toVector().subtract(target.getLocation().toVector());
        return KnifeDamage.backstab(facing.getX(), facing.getY(), facing.getZ(),
                toAttacker.getX(), toAttacker.getY(), toAttacker.getZ());
    }

    /** One swing of a gun-pack knife. Runs on the player's region thread. */
    private void swingKnifeGun(Player player, String gunId, boolean isLeft, long now, ShotAim aim) {
        if (isDefusing(player.getUniqueId()) || isDeploying(player, gunId)) return;
        MeleeRateLimiter.Swing swing = knifeRate.tryAcquire(
                player.getUniqueId(), now, KnifeDamage.knifeGunIntervalMillis(gunId, isLeft));
        if (!swing.accepted()) return;
        boolean firstSwing = KnifeDamage.firstSwing(now, swing.previousReadyAt());
        // Observers animate a knife gun like an LR knife: light and heavy are separate actions.
        sendTimeline(actionObservers(player), ActionTimeline.start(player.getEntityId(),
                ActionTimeline.nextSequence(),
                isLeft ? ActionTimeline.Action.MELEE_LEFT : ActionTimeline.Action.MELEE_RIGHT,
                0L, Math.max(250L, KnifeDamage.knifeGunIntervalMillis(gunId, isLeft)), 0));

        Blow blow = plugin.getCombatGate().isManaged(player)
                ? blowOf(player, eyeAtClick(player, aim), matchReach(isLeft)) : null;
        player.getScheduler().runDelayed(plugin,
                // Outside of a match the blade of some packs lands long after the click: hit what the player faces then.
                delayed -> applyKnifeDamage(player, gunId, true, isLeft, firstSwing,
                        blow != null ? blow : blowOf(player, player.getEyeLocation(), MELEE_RANGE)),
                null, KnifeDamage.strikeDelayTicks(gunId));

        byte[] pkt = buildEntityItemPacket(player.getEntityId());
        TaczMux.send(plugin, player, TaczChannels.S2C_GUN_MELEE, pkt);
        Collection<Entity> nearby = player.getWorld().getNearbyEntities(player.getLocation(),
                DEFAULT_GUN_BROADCAST_RANGE, DEFAULT_GUN_BROADCAST_RANGE, DEFAULT_GUN_BROADCAST_RANGE,
                e -> e instanceof Player && e != player && canSeeShooterVisual((Player) e, player));
        for (Entity spectator : nearby) {
            TaczMux.send(plugin, (Player) spectator, TaczChannels.S2C_GUN_MELEE, pkt);
        }
        // The player with the knife has heard the swing already.
        knifeSound(player, player, player.getInventory().getItemInMainHand(), isLeft ? "melee_light" : "melee_heavy");
    }

    /** A sound of the knife {@code from} the one who swings it or the one who is hit; {@code except} does not get it. */
    private void knifeSound(Player from, Player except, ItemStack knife, String sound) {
        ProxyItemReader.ProxyState state = ProxyItemReader.readState(knife);
        if (state == null) return;
        byte[] packet = buildGunSoundPacket(from.getEntityId(), state.gunId(), state.displayId(), sound, 1.0f, 1.0f, KNIFE_SOUND_RANGE);
        sendSound(from.getWorld().getNearbyEntities(from.getLocation(), KNIFE_SOUND_RANGE, KNIFE_SOUND_RANGE, KNIFE_SOUND_RANGE,
                entity -> entity instanceof Player && entity != except), packet, from.getEyeLocation());
    }

    /**
     * Whoever stands behind a smoke is no entity for the others, and one far away is none either: with the place they
     * are heard all the same.
     *
     * @param packet of {@link #buildGunSoundPacket}
     */
    private void sendSound(Collection<? extends Entity> listeners, byte[] packet, Location at) { sendSound(listeners, packet, packet, at); }

    /** @param older for clients that know neither the place nor all sounds */
    private void sendSound(Collection<? extends Entity> listeners, byte[] packet, byte[] older, Location at) {
        byte[] placed = null;
        for (Entity entity : listeners) {
            if (!(entity instanceof Player listener)) continue;
            if (!TaczMux.channelsOf(listener).contains(TaczChannels.READS_THE_PLACE_OF_A_SOUND)) {
                TaczMux.send(plugin, listener, TaczChannels.S2C_SOUND, older);
                continue;
            }
            if (placed == null) placed = withPlace(packet, at.getX(), at.getY(), at.getZ());
            TaczMux.send(plugin, listener, TaczChannels.S2C_SOUND, placed);
        }
    }

    /**
     * @param shooter hears the own shot already; null when nobody has fired it
     * @param entityId whom clients think it comes from
     */
    public void sendShot(@Nullable Player shooter, int entityId, String gunId, @Nullable String displayId, ShotSound.Shot shot, boolean inMatch, Location at) {
        byte[] packet = buildGunSoundPacket(entityId, gunId, displayId, shot.sound(), 1.0f, 1.0f, (int) Math.ceil(shot.range()));
        byte[] older = inMatch && !shot.sound().equals(ShotSound.PLAIN)
                ? buildGunSoundPacket(entityId, gunId, displayId, ShotSound.PLAIN, 1.0f, 1.0f, (int) Math.ceil(shot.range())) : packet;
        sendSound(ShotSound.listeners(at, shot.range(), shooter), packet, older, at);
    }

    private void sendHands(Player player, String gunId, @Nullable String displayId, HandSound what) {
        if (!plugin.getCombatGate().isManaged(player)) return;
        Location at = player.getEyeLocation();
        byte[] packet = null;
        for (Entity listener : ShotSound.listeners(at, what.carries, player)) {
            if (!TaczMux.channelsOf((Player) listener).contains(TaczChannels.READS_THE_PLACE_OF_A_SOUND)) continue;
            if (packet == null) packet = withPlace(buildGunSoundPacket(player.getEntityId(), gunId, displayId, what.id(), 1.0f, 1.0f, what.carries), at.getX(), at.getY(), at.getZ());
            TaczMux.send(plugin, (Player) listener, TaczChannels.S2C_SOUND, packet);
        }
    }

    /**
     * Call it right before the damage: the client leaves out the game's own sound of a hit that follows.
     *
     * @param except hears the hit from the own gun
     * @param sound  of {@link HitNews}, or null when something else makes it
     * @param from   where it came from, or null
     */
    private void tellHit(Player victim, @Nullable Player except, @Nullable String sound, @Nullable Location from, double damage) {
        // The dead of a match watch from the place of a mate: what goes off there does not hit them.
        if (victim.isDead() || victim.getGameMode() == GameMode.SPECTATOR || !plugin.getCombatGate().isManaged(victim)) return;
        Location at = victim.getEyeLocation();
        if (sound != null) {
            for (Entity listener : ShotSound.listeners(at, HitNews.CARRIES, null)) {
                if (listener != except) tellHit((Player) listener, victim, sound, HitNews.CARRIES, at);
            }
        }
        if (except != null) tellHit(except, victim, "hit_body", 0, at);
        if (from == null || !at.getWorld().equals(from.getWorld()) || !TaczMux.channelsOf(victim).contains(TaczChannels.S2C_CSGO_HURT_FROM)) return;
        double dx = from.getX() - at.getX();
        double dz = from.getZ() - at.getZ();
        if (dx * dx + dz * dz > 0.01) TaczMux.send(plugin, victim, TaczChannels.S2C_CSGO_HURT_FROM, HitNews.from(dx, dz, damage));
    }

    private void tellHit(Player listener, Player victim, String sound, int carries, Location at) {
        if (!TaczMux.channelsOf(listener).contains(TaczChannels.READS_THE_PLACE_OF_A_SOUND)) return;
        TaczMux.send(plugin, listener, TaczChannels.S2C_SOUND, withPlace(
                buildGunSoundPacket(victim.getEntityId(), "tacz:hit", "tacz:hit", sound, 1.0f, 1.0f, carries), at.getX(), at.getY(), at.getZ()));
    }

    /** A grenade is heard where it jumps off something; one that rolls is not. */
    private void tellBounce(int grenade, Location at, float volume) {
        if (volume <= 0.0f) return;
        byte[] packet = withPlace(buildGunSoundPacket(grenade, "tacz:hit", "tacz:hit", "grenade_bounce", volume, 1.0f, HitNews.CARRIES), at.getX(), at.getY(), at.getZ());
        for (Entity listener : ShotSound.listeners(at, HitNews.CARRIES, null)) {
            if (TaczMux.channelsOf((Player) listener).contains(TaczChannels.READS_THE_PLACE_OF_A_SOUND)) TaczMux.send(plugin, (Player) listener, TaczChannels.S2C_SOUND, packet);
        }
    }

    static byte[] withPlace(byte[] packet, double x, double y, double z) {
        java.nio.ByteBuffer out = java.nio.ByteBuffer.allocate(packet.length + 12).put(packet);
        for (double value : new double[]{x, y, z}) out.putInt((int) Math.round(value * 16.0));
        return out.array();
    }

    // ── LR Tactical melee ─────────────────────────────────────────────────────

    /**
     * Handles {@code tacz:c2s_lrtactical_melee} — LR Tactical 刀左/右键近战攻击。
     *
     * <p>客户端在发包前已在本地立即触发动画（修复后的 MeleeCompatClient），
     * 无需服务端回发 accepted 包。Bridge 只需在 region 线程做 raytrace + 伤害。
     *
     * <p>Payload: VarInt sequence, VarInt action (0=LEFT 轻击, 1=RIGHT 重击).
     */
    private void handleLrMelee(Player player, byte[] message) {
        ShotAim aim = shotAims.remove(player.getUniqueId());
        if (message.length == 0 || message.length > 10) return;

        final int sequence;
        final int actionOrdinal;
        final int delayTicks;
        final int cooldownTicks;
        try {
            ByteBuf buf = Unpooled.wrappedBuffer(message);
            sequence = readVarIntStrict(buf);
            actionOrdinal = readVarIntStrict(buf);
            delayTicks = buf.isReadable() ? readVarIntStrict(buf) : -1;
            cooldownTicks = buf.isReadable() ? readVarIntStrict(buf) : -1;
            if (buf.isReadable() || sequence < 0 || (actionOrdinal != 0 && actionOrdinal != 1)
                    || delayTicks < -1 || delayTicks > 80 || cooldownTicks < -1 || cooldownTicks > 120) return;
        } catch (IllegalArgumentException e) {
            return;
        }

        withTheHand(player, () -> {
            if (!player.isOnline() || cannotAttack(player)) return;

            ItemStack held = player.getInventory().getItemInMainHand();
            String meleeId = ProxyItemReader.readMeleeId(held);
            if (meleeId == null || held.getAmount() <= 0) return;
            if (isDefusing(player.getUniqueId()) || isDeploying(player, meleeId)) return;
            if (!plugin.getCombatGate().allows(player, TaczCombatAction.MELEE_ATTACK, meleeId)) return;

            boolean isLeft = actionOrdinal == 0;
            long now = System.currentTimeMillis();
            boolean arenaMelee = plugin.getCombatGate().isManaged(player);
            // The pack's own cooldown may slow a knife down outside matches, never speed it up:
            // the value comes from the client.
            long interval = KnifeDamage.intervalMillis(isLeft);
            if (!arenaMelee && cooldownTicks > 0) interval = Math.max(interval, cooldownTicks * 50L);
            MeleeRateLimiter.Swing swing = knifeRate.tryAcquire(player.getUniqueId(), now, interval);
            if (!swing.accepted()) return;
            boolean firstSwing = KnifeDamage.firstSwing(now, swing.previousReadyAt());
            sendTimeline(actionObservers(player), ActionTimeline.start(player.getEntityId(),
                    ActionTimeline.nextSequence(),
                    isLeft ? ActionTimeline.Action.MELEE_LEFT : ActionTimeline.Action.MELEE_RIGHT,
                    0L, Math.max(250L, interval), 0));

            if (plugin.isDebug()) {
                plugin.getLogger().info("[TaczBridge] " + player.getName()
                        + " LR melee (" + (isLeft ? "L" : "R") + ") seq=" + sequence
                        + " melee=" + meleeId);
            }

            // 挥刀坐标只作同区域延迟命中。玩家在延迟期间被传送后，实体任务会跟着
            // 玩家去新区域，旧坐标上的 rayTraceEntities 会触发 Folia 的 getEntities 检查。
            Location swingEye = eyeAtClick(player, aim);
            Blow blow = arenaMelee ? blowOf(player, swingEye, matchReach(isLeft)) : null;
            long damageDelay = Math.max(0L, delayTicks > 0 ? delayTicks : (!isLeft ? 8L : 0L));
            player.getScheduler().runDelayed(plugin,
                    delayed -> applyKnifeDamage(player, meleeId, false, isLeft, firstSwing,
                            blow != null ? blow : blowOf(player, swingEye, MELEE_RANGE)),
                    null, Math.max(1L, damageDelay));
        });
    }

    /**
     * Lands one knife swing. {@code knifeGun} tells a gun-pack knife (a TACZ gun
     * item) from an LR Tactical melee item; both share the CS2 rules in a match.
     */
    private void applyKnifeDamage(Player player, String knifeId, boolean knifeGun, boolean isLeft,
                                  boolean firstSwing, Blow blow) {
        if (!player.isOnline() || cannotAttack(player)) return;
        ItemStack held = player.getInventory().getItemInMainHand();
        String heldId;
        if (knifeGun) {
            ProxyItemReader.ProxyState heldState = ProxyItemReader.readState(held);
            heldId = heldState == null ? null : heldState.gunId();
        } else {
            heldId = ProxyItemReader.readMeleeId(held);
        }
        if (!knifeId.equals(heldId)) return;
        boolean arenaMelee = plugin.getCombatGate().isManaged(player);
        if (blow.hit() == null || !(blow.hit().getHitEntity() instanceof LivingEntity target)) {
            if (knifeGun && sameWorld(player.getWorld(), blow.eye().getWorld())) {
                scrape(player, blow.eye(), blow.eye().getDirection(), arenaMelee ? matchReach(isLeft) : MELEE_RANGE);
            }
            return;
        }
        // Died, or was taken to another place, between the click and now.
        if (!Bukkit.isOwnedByCurrentRegion(target) || !target.isValid() || !sameWorld(player.getWorld(), target.getWorld())
                || !isShootableTarget(target, player)) return;

        if (!allowsPvpDamage(player, target, CombatGate.DamageKind.MELEE)) return;
        if (knifeGun) knifeSound(player, null, held, isLeft ? "melee_hit" : "melee_heavy_hit");
        GunDamageResolver.Profile profile = plugin.getDamageResolver().get(knifeId);
        boolean backstab = blow.behind();
        double damage;
        if (arenaMelee) {
            damage = Math.floor(CsgoKevlar.absorb(target,
                    KnifeDamage.arena(isLeft, backstab, firstSwing, false), KnifeDamage.ARMOR_FACTOR));
        } else if (KnifeDamage.isCs2Knife(knifeId)) {
            // Outside a match a CS2 knife keeps the CS2 numbers, scaled from 100 HP to 20 HP.
            damage = KnifeDamage.arena(isLeft, backstab, firstSwing, false) * Cs2DamagePipeline.MINECRAFT_HEALTH_SCALE;
        } else if (knifeGun) {
            double light = plugin.getDamageResolver().normalizeDamage(profile.damageAtDistance(0.0));
            damage = isLeft ? light : light * KnifeDamage.HEAVY_RATIO;
        } else {
            damage = isLeft ? profile.damageAtDistance(0.0) + 3.0 : HEAVY_MELEE_DAMAGE;
        }
        if (target instanceof Player victim) {
            damage *= plugin.getCombatGate().damageMultiplier(player, victim, CombatGate.DamageKind.MELEE);
            plugin.getCombatGate().noteHit(player, victim, CombatGate.HitInfo.of(knifeId, "刀"));
            tellHit(victim, player, null, player.getLocation(), damage);
        }
        target.setNoDamageTicks(0);
        cn.yaoguang.taczbridge.listener.FirearmDamageListener.begin();
        try {
            target.damage(damage, player);
        } finally {
            cn.yaoguang.taczbridge.listener.FirearmDamageListener.end();
        }
        if (arenaMelee) slow(target, HitSlowdown.KNIFE);

        if (plugin.isDebug()) {
            plugin.getLogger().info("[TaczBridge] " + player.getName()
                    + " knife (" + (isLeft ? "light" : "heavy") + (backstab ? ", back" : "")
                    + (isLeft && !firstSwing ? ", chained" : "") + ") hit "
                    + target.getType() + " for " + String.format("%.1f", damage) + " dmg"
                    + " [knife=" + knifeId + "]");
        }
    }

    private static double matchReach(boolean isLeft) {
        return isLeft ? MATCH_SLASH_RANGE : MATCH_STAB_RANGE;
    }

    /** The blade meets a wall instead of somebody. */
    private void scrape(Player player, Location eye, Vector dir, double range) {
        RayTraceResult wall = plugin.getCombatGate().barriers(player).trace(player.getWorld(), eye, dir, range);
        if (wall == null || wall.getHitBlock() == null) return;
        org.bukkit.SoundGroup sounds = wall.getHitBlock().getBlockData().getSoundGroup();
        player.getWorld().playSound(wall.getHitPosition().toLocation(player.getWorld()), sounds.getHitSound(),
                org.bukkit.SoundCategory.PLAYERS, 0.8f, 1.2f);
    }

    /**
     * Ray-traces a knife swing on the player's region thread.
     * A swing captured before a teleport is discarded when its box leaves the
     * region that now owns the player. A swing that only spills across a region
     * border never calls {@code getEntities}; it tests players this region owns.
     */
    private RayTraceResult traceMelee(Player player, Location preferredEye, Vector preferredDir) {
        return traceMelee(player, preferredEye, preferredDir, MELEE_RANGE);
    }

    private RayTraceResult traceMelee(Player player, Location preferredEye, Vector preferredDir, double range) {
        RayTraceResult hit = traceMeleeTarget(player, preferredEye, preferredDir, range);
        if (hit == null || hit.getHitPosition() == null || hit.getHitEntity() == null) return hit;
        // A blade does not reach through walls and doors. The box that was hit is wider than the body and
        // can stick out in front of a door the victim leans on, so the way has to be free up to the body.
        Location eye = player.getEyeLocation();
        Vector body = hit.getHitEntity() instanceof Player && plugin.getCombatGate().isManaged(player) ? hit.getHitPosition()
                : nearestIn(hit.getHitEntity().getBoundingBox(), hit.getHitPosition());
        Vector way = body.clone().subtract(eye.toVector());
        double distance = way.length();
        if (distance < 1.0e-3) return hit;
        RayTraceResult wall = plugin.getCombatGate().barriers(player).trace(player.getWorld(), eye, way.normalize(), distance);
        return wall == null || wall.getHitBlock() == null ? hit : null;
    }

    /** The point of a body that is closest to this one, a little inside it. */
    static Vector nearestIn(BoundingBox body, Vector point) {
        double edge = 0.01;
        return new Vector(Math.clamp(point.getX(), body.getMinX() + edge, body.getMaxX() - edge),
                Math.clamp(point.getY(), body.getMinY() + edge, body.getMaxY() - edge),
                Math.clamp(point.getZ(), body.getMinZ() + edge, body.getMaxZ() - edge));
    }

    /** The nearest opponent of a match in reach, where the attacker saw them. */
    private RayTraceResult traceSeenPlayers(Player player, Location eye, Vector dir, double range) {
        RayTraceResult best = null;
        double nearest = range;
        for (Cs2BulletTrace.Target target : matchTargets(player)) {
            BoundingBox body = target.box();
            BoundingBox box = body.clone().expand(MELEE_HIT_BOX);
            RayTraceResult hit = box.contains(eye.toVector())
                    ? new RayTraceResult(eye.toVector(), target.entity(), null)
                    : box.rayTrace(eye.toVector(), dir, nearest);
            if (hit == null || hit.getHitPosition() == null) continue;
            double distance = eye.toVector().distance(hit.getHitPosition());
            if (best != null && distance >= nearest) continue;
            nearest = distance;
            best = new RayTraceResult(nearestIn(body, hit.getHitPosition()), target.entity(), hit.getHitBlockFace());
        }
        return best;
    }

    private RayTraceResult traceMeleeTarget(Player player, Location preferredEye, Vector preferredDir, double range) {
        World world = player.getWorld();
        if (world == null) return null;
        MeleeQuery.ChunkOwner owner = (chunkX, chunkZ) -> Bukkit.isOwnedByCurrentRegion(world, chunkX, chunkZ);
        Location eye = preferredEye;
        Vector dir = preferredDir;
        if (!meleeBoxOwned(world, eye, dir, owner)) {
            eye = player.getEyeLocation();
            dir = eye.getDirection();
        }
        if (eye.getWorld() == null || !sameWorld(world, eye.getWorld()) || dir == null) return null;
        if (plugin.getCombatGate().isManaged(player)) {
            RayTraceResult seen = traceSeenPlayers(player, eye, dir, range);
            if (seen != null) return seen;
        }
        if (meleeBoxOwned(world, eye, dir, owner)) {
            try {
                return world.rayTraceEntities(eye, dir, range, MELEE_HIT_BOX,
                        candidate -> isShootableTarget(candidate, player));
            } catch (IllegalStateException ex) {
                if (plugin.isDebug()) {
                    plugin.getLogger().warning("[TaczBridge] melee ray rejected by region thread for "
                            + player.getName());
                }
            }
        }
        return traceOwnedPlayers(player, eye, dir, range);
    }

    private static boolean meleeBoxOwned(World world, Location eye, Vector dir, MeleeQuery.ChunkOwner owner) {
        if (world == null || eye == null || dir == null || eye.getWorld() == null || !sameWorld(world, eye.getWorld())) {
            return false;
        }
        return MeleeQuery.owned(eye.getX(), eye.getY(), eye.getZ(),
                dir.getX(), dir.getY(), dir.getZ(), MELEE_RANGE, MELEE_HIT_BOX, owner);
    }

    private RayTraceResult traceOwnedPlayers(Player player, Location eye, Vector direction, double range) {
        World world = eye == null ? null : eye.getWorld();
        if (world == null || direction == null || direction.lengthSquared() < 1.0e-8) return null;
        Vector dir = direction.clone().normalize();
        Vector start = eye.toVector();
        RayTraceResult best = null;
        double bestDistance = range;
        for (Player candidate : world.getPlayers()) {
            if (candidate == player || !Bukkit.isOwnedByCurrentRegion(candidate)) continue;
            if (!isShootableTarget(candidate, player)) continue;
            BoundingBox box = candidate.getBoundingBox().expand(MELEE_HIT_BOX);
            RayTraceResult hit = box.rayTrace(start, dir, bestDistance);
            if (hit == null || hit.getHitPosition() == null) continue;
            double distance = start.distance(hit.getHitPosition());
            if (!(distance < bestDistance)) continue;
            bestDistance = distance;
            best = new RayTraceResult(hit.getHitPosition(), candidate, hit.getHitBlockFace());
        }
        return best;
    }

    // ── LR Tactical throwable ────────────────────────────────────────────────

    /**
     * Handles {@code tacz:c2s_lrtactical_throw} — 投掷物抛出。
     * 客户端已在本地生成视觉实体；Bridge 模拟弹道估算落点，fuse 刻后执行伤害/效果。
     */
    private void handleThrow(Player player, byte[] message) {
        if (message.length == 0 || message.length > MAX_LR_PACKET_BYTES) return;

        final String tid;
        final int packetFuse;
        final float packetSpeed;
        final ShotAim aim;
        final boolean crouching;
        final String type;
        final float rad;
        final float dmg;
        final int eff;
        final float grv;
        try {
            ByteBuf buf = Unpooled.wrappedBuffer(message);
            tid = readStringStrict(buf, MAX_PROXY_ID_BYTES);
            packetFuse = readVarIntStrict(buf);
            packetSpeed = buf.readFloat();
            float packetYRot = buf.readFloat();
            float packetXRot = buf.readFloat();
            aim = new ShotAim(packetYRot, packetXRot);
            crouching = buf.readBoolean();
            type = readStringStrict(buf, MAX_EFFECT_TYPE_BYTES);
            rad = buf.readFloat();
            dmg = buf.readFloat();
            eff = readVarIntStrict(buf);
            grv = buf.readFloat();
            if (buf.isReadable() || !isValidIdentifier(tid) || !isKnownThrowableType(type)
                    || packetFuse < 1 || packetFuse > 400 || eff < 0 || eff > 400
                    || !Float.isFinite(packetSpeed) || packetSpeed < .1f || packetSpeed > 5f
                    || !Float.isFinite(packetYRot) || !Float.isFinite(packetXRot)
                    || !Float.isFinite(rad) || rad < .5f || rad > 32f
                    || !Float.isFinite(dmg) || dmg < 0f || dmg > 150f
                    || !Float.isFinite(grv) || grv < 0f || grv > 2f) return;
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) {
            return;
        }

        claimed(player, aim);
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;

            ThrowableProfileStore.Profile profile = throwableProfiles.find(tid);
            if (profile == null) return;
            if (C4Variant.isPlantable(tid)) return;
            int slot = findThrowableSlot(player, tid);
            if (slot < 0) return;
            ItemStack held = slot == player.getInventory().getHeldItemSlot()
                    ? player.getInventory().getItemInMainHand()
                    : player.getInventory().getItem(slot);
            if (held == null || held.getAmount() <= 0) return;
            // The client has already taken the grenade out of the hand: give it back when it was not thrown.
            String canonical = ProxyItemReader.canonicalThrowableId(tid);
            boolean tooEarly = slot == player.getInventory().getHeldItemSlot() ? isDeploying(player, canonical) : !justHeld(player, canonical);
            if (tooEarly && plugin.isDebug()) plugin.getLogger().info("[TaczBridge][throw] " + player.getName() + " " + tid + " too early, slot " + slot + ", held " + player.getInventory().getHeldItemSlot());
            if (isDefusing(player.getUniqueId()) || tooEarly
                    || !plugin.getCombatGate().allows(player, TaczCombatAction.THROWABLE_THROW, tid)) {
                player.updateInventory();
                return;
            }

            long now = System.currentTimeMillis();
            ThrowableCool cool = throwableCooldownUntil.get(player.getUniqueId());
            if (cool != null && ThrowableThrowPolicy.cooldownBlocks(tid, cool.throwableId(), now, cool.untilMs())) {
                player.updateInventory();
                return;
            }

            if (player.getGameMode() != GameMode.CREATIVE) {
                int remaining = held.getAmount() - 1;
                if (remaining <= 0) {
                    player.getInventory().setItem(slot, new ItemStack(Material.AIR));
                } else {
                    // The same stack with one less, so it stays marked as match equipment.
                    ItemStack rest = held.clone();
                    rest.setAmount(remaining);
                    player.getInventory().setItem(slot, rest);
                }
                player.updateInventory();
                if (remaining <= 0) plugin.getCombatGate().handEmptied(player);
            }
            boolean match = plugin.getCombatGate().isManaged(player);
            String thrownIn = matchId(player);
            throwableCooldownUntil.put(player.getUniqueId(), new ThrowableCool(tid,
                    now + (match ? MATCH_THROWABLE_COOLDOWN_MS : THROWABLE_COOLDOWN_MS)));

            var eye = player.getEyeLocation();
            World world = eye.getWorld();
            if (world == null) return;
            if (aimBelieved(player)) aim.turn(eye);

            // Gameplay values are authoritative profile data; legacy packet values are validation-only.
            // In a match a grenade flies and goes off like in CS2, outside like in its pack.
            int fuse = match ? Cs2GrenadeFlight.FUSE_TICKS : profile.fuse();
            // The client has already halved it for a throw out of a crouch. Halved here once more, it flew at a quarter.
            float speed = Math.min(4.0f, Math.max(0.25f, packetSpeed));
            double gravity = match ? Cs2GrenadeFlight.GRAVITY : profile.gravity();
            double drag = match ? 1.0 : 0.98;
            double gap = match ? Cs2GrenadeFlight.RADIUS : 0.2;
            String effectType = profile.type();
            float radius = profile.radius();
            float damage = profile.damage();
            int effectDuration = profile.effectDuration();
            boolean smoke = "lrtactical:smoke".equals(effectType);
            boolean fire = ThrowableProfileStore.FIRE.equals(effectType);
            boolean decoy = ThrowableProfileStore.DECOY_TYPE.equals(effectType);
            if (fire) fuse = profile.fuse();
            DecoyService.Gun decoyGun = decoy ? plugin.getDecoys().gunOf(player) : null;
            Vector velocity = eye.getDirection().multiply(speed);
            Location hand = eye.clone();
            if (match) {
                // An older client halves the speed of a crouched throw; CS2 does not.
                double strength = Cs2GrenadeFlight.strength(crouching ? packetSpeed * 2.0f : packetSpeed);
                velocity = Cs2GrenadeFlight.velocity(eye.getYaw(), eye.getPitch(), strength,
                        plugin.getMovementTracker().velocity(player));
                hand.subtract(0.0, Cs2GrenadeFlight.handDrop(strength), 0.0);
            }
            // Kept for the whole flight: the match may be over before it goes off.
            Barriers barriers = plugin.getCombatGate().barriers(player);
            // Not through a wall right in front of the face.
            RayTraceResult close = barriers.trace(world, hand, eye.getDirection(), 0.6);
            double reach = close == null ? 0.5
                    : Math.max(0.0, close.getHitPosition().distance(hand.toVector()) - 0.15);
            hand.add(eye.getDirection().multiply(reach));
            ArmorStand projectile = (ArmorStand) world.spawnEntity(hand, EntityType.ARMOR_STAND);
            projectile.setInvisible(true);
            projectile.setMarker(true);
            // Never saved: a stand left over by a restart or an unloaded chunk would stay forever.
            projectile.setPersistent(false);
            projectile.setGravity(false);
            projectile.setVelocity(new Vector(0, 0, 0));
            UUID projectileId = projectile.getUniqueId();
            final long[] deadline = {System.currentTimeMillis() + (smoke || decoy ? 15_000L : fuse * 50L)};
            final Location[] authoritativePosition = {projectile.getLocation().clone()};
            final Vector[] authoritativeVelocity = {velocity.clone()};
            final boolean[] settled = {false};
            final boolean[] detonated = {false};
            final boolean[] grounded = {false};
            final int[] lastBlock = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
            final int[] sameBlockTicks = {0};
            final long thrownAt = System.currentTimeMillis();
            GrenadeInFlight flight = new GrenadeInFlight(player.getUniqueId());
            grenadesInFlight.add(flight);
            projectile.getScheduler().runAtFixedRate(plugin, tick -> {
                    try {
                        Entity entity = world.getEntity(projectileId);
                        if (!(entity instanceof ArmorStand stand) || !stand.isValid() || detonated[0]) {
                            detonated[0] = true;
                            tick.cancel();
                            return;
                        }
                        flight.position = authoritativePosition[0];
                        if (flight.cancelled) {
                            detonated[0] = true;
                            stand.remove();
                            tick.cancel();
                            broadcastThrowableState(player, tid, projectile.getEntityId(), authoritativePosition[0],
                                    new Vector(0, 0, 0), false);
                            return;
                        }
                        if (System.currentTimeMillis() >= deadline[0]) {
                            Location at = authoritativePosition[0].clone();
                            detonated[0] = true;
                            stand.remove();
                            tick.cancel();
                            if (fire) ignite(at, tid, player, flight, barriers);
                            else applyThrowableEffect(world, at.getX(), at.getY(), at.getZ(), effectType, radius, damage, effectDuration, player, barriers, thrownIn);
                            if (decoy) plugin.getDecoys().end(projectileId);
                            broadcastThrowableState(player, tid, projectile.getEntityId(), at, new Vector(0, 0, 0), false);
                            return;
                        }
                        if (settled[0]) {
                            if (decoy) plugin.getDecoys().tick(projectileId, stand.getEntityId(), authoritativePosition[0], decoyGun, player.getUniqueId());
                            if (smoke && (!match
                                    || System.currentTimeMillis() - thrownAt >= Cs2GrenadeFlight.SMOKE_MIN_TICKS * 50L)) {
                                Location at = authoritativePosition[0].clone();
                                detonated[0] = true;
                                stand.remove();
                                tick.cancel();
                                applyThrowableEffect(world, at.getX(), at.getY(), at.getZ(), effectType, radius, damage, effectDuration, player, barriers, thrownIn);
                                broadcastThrowableState(player, tid, projectile.getEntityId(), at, new Vector(0, 0, 0), false);
                                return;
                            }
                            stand.teleportAsync(authoritativePosition[0]);
                            return;
                        }
                        Location from = authoritativePosition[0].clone();
                        Vector current = authoritativeVelocity[0].clone();
                        if (!match && current.lengthSquared() < 0.0004) {
                            authoritativeVelocity[0] = new Vector(0, 0, 0);
                            authoritativePosition[0] = from;
                            settled[0] = true;
                            if (smoke) {
                                detonated[0] = true;
                                stand.teleportAsync(from);
                                stand.remove();
                                tick.cancel();
                                applyThrowableEffect(world, from.getX(), from.getY(), from.getZ(), effectType, radius, damage, effectDuration, player, barriers, thrownIn);
                                broadcastThrowableState(player, tid, projectile.getEntityId(), from, new Vector(0, 0, 0), false);
                                return;
                            }
                            stand.teleportAsync(from);
                            return;
                        }

                        // Match LR Tactical's swept three-segment collision step. A single
                        // tick may touch a floor, wall, then another face at grenade speed.
                        Location to = from.clone();
                        Vector remaining = current.clone();
                        Vector next = current.clone().multiply(drag).setY(current.getY() - gravity);
                        boolean collided = false;
                        double hardest = 0.0;
                        BlockFace finalFace = null;
                        for (int bounce = 0; bounce < 3; bounce++) {
                            if (remaining.lengthSquared() < 0.000001) break;
                            Vector direction = remaining.clone().normalize();
                            double distance = remaining.length();
                            RayTraceResult blockHit = barriers.trace(world, to, direction, distance);
                            RayTraceResult entityHit = world.rayTraceEntities(to, direction, distance, 0.18,
                                    candidate -> candidate != stand && candidate != player && stopsGrenade(candidate));
                            boolean entityFirst = entityHit != null && entityHit.getHitPosition() != null
                                    && (blockHit == null || blockHit.getHitPosition() == null
                                    || entityHit.getHitPosition().distanceSquared(to.toVector())
                                    <= blockHit.getHitPosition().distanceSquared(to.toVector()));
                            if (!entityFirst && (blockHit == null || blockHit.getHitPosition() == null)) {
                                to.add(remaining);
                                break;
                            }

                            collided = true;
                            Vector hit = entityFirst ? entityHit.getHitPosition() : blockHit.getHitPosition();
                            Vector segment = hit.clone().subtract(to.toVector());
                            to = hit.toLocation(world);
                            if (entityFirst) {
                                to.subtract(direction.clone().multiply(gap));
                                finalFace = null;
                            } else {
                                finalFace = blockHit.getHitBlockFace();
                                Vector normal = finalFace == null ? new Vector(0, 1, 0)
                                        : finalFace.getDirection().clone().normalize();
                                to.add(normal.multiply(gap));
                            }
                            // What bursts or breaks here does it here, and not where a bounce would have carried it.
                            if (!profile.shouldBounce() || fire && finalFace == BlockFace.UP) break;
                            Vector rest = remaining.clone().subtract(segment);
                            if (match) {
                                Vector normal = entityFirst ? awayFrom(entityHit.getHitEntity(), to, direction)
                                        : finalFace == null ? new Vector(0, 1, 0) : finalFace.getDirection().normalize();
                                double elasticity = entityFirst
                                        ? Cs2GrenadeFlight.PLAYER_ELASTICITY : Cs2GrenadeFlight.ELASTICITY;
                                hardest = Math.max(hardest, Math.abs(next.dot(normal)));
                                next = Cs2GrenadeFlight.bounce(next, normal, elasticity);
                                remaining = Cs2GrenadeFlight.bounce(rest, normal, elasticity);
                                continue;
                            }
                            next = bounceVelocity(next, finalFace, profile.bounceFactor());
                            remaining = bounceVelocity(rest, finalFace, profile.bounceFactor());
                        }
                        if (!match && collided && FlashBounceFuse.isStun(effectType)) {
                            deadline[0] = FlashBounceFuse.afterBounce(System.currentTimeMillis(), deadline[0]);
                        }
                        if (collided && !profile.shouldBounce()) {
                            detonated[0] = true;
                            stand.teleportAsync(to);
                            stand.remove();
                            tick.cancel();
                            applyThrowableEffect(world, to.getX(), to.getY(), to.getZ(), effectType, radius, damage, effectDuration, player, barriers, thrownIn);
                            broadcastThrowableState(player, tid, projectile.getEntityId(), to, new Vector(0, 0, 0), false);
                            return;
                        }
                        // It breaks on anything flatter than 30 degrees (weapon_molotov_maxdetonateslope), and bounces off the rest.
                        if (fire && finalFace == BlockFace.UP) {
                            detonated[0] = true;
                            stand.remove();
                            tick.cancel();
                            ignite(to, tid, player, flight, barriers);
                            broadcastThrowableState(player, tid, projectile.getEntityId(), to, new Vector(0, 0, 0), false);
                            return;
                        }
                        if (match) tellBounce(projectile.getEntityId(), to, Cs2GrenadeFlight.loudness(hardest));
                        if (match && finalFace == BlockFace.UP && Cs2GrenadeFlight.comesToRest(next)) {
                            if (decoy) deadline[0] = System.currentTimeMillis() + DecoyService.LASTS_MILLIS;
                            authoritativePosition[0] = to.clone();
                            authoritativeVelocity[0] = new Vector(0, 0, 0);
                            settled[0] = true;
                            stand.teleportAsync(to);
                            broadcastThrowableState(player, tid, projectile.getEntityId(), to, new Vector(0, 0, 0), true);
                            return;
                        }
                        if (finalFace == BlockFace.UP && next.lengthSquared() < 0.01) {
                            next = new Vector(next.getX() * 0.82, 0, next.getZ() * 0.82);
                        }
                        authoritativePosition[0] = to.clone();
                        authoritativeVelocity[0] = next.clone();
                        if (!match && next.lengthSquared() < 0.0004 && finalFace == BlockFace.UP) {
                            authoritativeVelocity[0] = new Vector(0, 0, 0);
                            settled[0] = true;
                            if (smoke) {
                                detonated[0] = true;
                                stand.teleportAsync(to);
                                stand.remove();
                                tick.cancel();
                                applyThrowableEffect(world, to.getX(), to.getY(), to.getZ(), effectType, radius, damage, effectDuration, player, barriers, thrownIn);
                                broadcastThrowableState(player, tid, projectile.getEntityId(), to, new Vector(0, 0, 0), false);
                                return;
                            }
                        }
                        if (!match && smoke && !detonated[0]) {
                            if (finalFace == BlockFace.UP || settled[0]) grounded[0] = true;
                            int bx = to.getBlockX();
                            int by = to.getBlockY();
                            int bz = to.getBlockZ();
                            if (grounded[0] && bx == lastBlock[0] && by == lastBlock[1] && bz == lastBlock[2]) {
                                sameBlockTicks[0]++;
                            } else {
                                sameBlockTicks[0] = grounded[0] ? 1 : 0;
                                lastBlock[0] = bx;
                                lastBlock[1] = by;
                                lastBlock[2] = bz;
                            }
                            if (grounded[0] && sameBlockTicks[0] >= 2) {
                                detonated[0] = true;
                                stand.teleportAsync(to);
                                stand.remove();
                                tick.cancel();
                                applyThrowableEffect(world, to.getX(), to.getY(), to.getZ(), effectType, radius, damage, effectDuration, player, barriers, thrownIn);
                                broadcastThrowableState(player, tid, projectile.getEntityId(), to, new Vector(0, 0, 0), false);
                                return;
                            }
                        }
                        stand.teleportAsync(to).exceptionally(error -> {
                            if (plugin.isDebug()) {
                                plugin.getLogger().warning("[TaczBridge] throwable teleport failed: " + error.getMessage());
                            }
                            return false;
                        });
                        stand.setVelocity(next);
                        broadcastThrowableState(player, tid, projectile.getEntityId(), to, next, true);
                    } finally {
                        // Every way a grenade can end sets this flag; nothing else would forget the flight.
                        if (detonated[0]) {
                            grenadesInFlight.remove(flight);
                            plugin.getDecoys().end(projectileId);
                        }
                    }
                    }, () -> {
                        grenadesInFlight.remove(flight);
                        plugin.getDecoys().end(projectileId);
                    }, 1L, 1L);
            return;
        }, null);
    }

    /** A grenade on its way; {@link #clearGrenades} takes it out of the air. */
    private static final class GrenadeInFlight {
        final UUID thrower;
        volatile Location position;
        volatile boolean cancelled;

        GrenadeInFlight(UUID thrower) { this.thrower = thrower; }
    }

    /** CS2 starts every round without the smokes and grenades of the one before. */
    public void clearGrenades(java.util.function.Predicate<Location> inside, java.util.Collection<UUID> players) {
        for (GrenadeInFlight flight : grenadesInFlight) {
            Location at = flight.position;
            if (players.contains(flight.thrower) || at != null && inside.test(at)) flight.cancelled = true;
        }
        if (plugin.getSmokeVolumes() != null) plugin.getSmokeVolumes().clear(inside, players);
        plugin.getFires().clear(inside, players);
    }

    private void ignite(Location at, String throwable, Player thrower, GrenadeInFlight flight, Barriers barriers) {
        boolean incendiary = ThrowableProfileStore.INCENDIARY.equals(throwable);
        boolean burns = plugin.getFires().start(at, incendiary, thrower.getUniqueId(), barriers, (target, damage, id, fire) -> burn(target, damage, thrower, fire));
        // The next round has begun in this very moment.
        if (flight.cancelled) plugin.getFires().clear(place -> false, java.util.List.of(thrower.getUniqueId()));
        at.getWorld().playSound(at, incendiary ? Sound.ITEM_FIRECHARGE_USE : Sound.BLOCK_GLASS_BREAK, 2.0f, 1.0f);
        at.getWorld().playSound(at, burns ? Sound.ITEM_FIRECHARGE_USE : Sound.BLOCK_FIRE_EXTINGUISH, 2.0f, 0.8f);
    }

    /** A fifth of a second in the flames. On the thread of the region of the fire. The rules hold also when the thrower has gone. */
    private void burn(LivingEntity target, double damage, Player thrower, boolean incendiary) {
        Player here = plugin.getServer().getPlayer(thrower.getUniqueId());
        if (here != null) thrower = here;
        boolean victimPlays = target instanceof Player victim && plugin.getCombatGate().isManaged(victim);
        double d = victimPlays ? damage : damage * Cs2DamagePipeline.MINECRAFT_HEALTH_SCALE;
        if (!allowsPvpDamage(thrower, target, CombatGate.DamageKind.FIRE)) return;
        if (target instanceof Player victim) {
            d *= Math.clamp(plugin.getCombatGate().damageMultiplier(thrower, victim, CombatGate.DamageKind.FIRE), 0.0, 1.0);
        }
        // m_flArmorRatio 1.8 and 1.475 of weapons.vdata; a vest lets half of it through.
        if (victimPlays) d = Math.floor(CsgoKevlar.absorb(target, d, incendiary ? 0.7375 : 0.9));
        if (d <= 0.01) return;
        target.setNoDamageTicks(0);
        if (target instanceof Player victim) {
            plugin.getCombatGate().noteHit(thrower, victim, incendiary
                    ? CombatGate.HitInfo.of(ThrowableProfileStore.INCENDIARY, "燃烧弹") : CombatGate.HitInfo.of(ThrowableProfileStore.MOLOTOV, "燃烧瓶"));
        }
        cn.yaoguang.taczbridge.listener.FirearmDamageListener.begin();
        try {
            if (here != null) target.damage(d, here);
            else target.damage(d);
        } finally {
            cn.yaoguang.taczbridge.listener.FirearmDamageListener.end();
        }
        if (victimPlays && incendiary) slow(target, HitSlowdown.INCENDIARY);
    }

    /** On the thread of the victim, after a hit in a match. */
    private void slow(LivingEntity target, double kept) {
        if (target instanceof Player victim && !victim.isDead()) hitSlowdown.hit(victim, kept);
    }

    /** Living bodies only: not the dead who watch, nor guns on the ground, nor helper stands. */
    private static boolean stopsGrenade(Entity candidate) {
        if (!(candidate instanceof LivingEntity living) || !living.isValid() || living.isDead()
                || living instanceof ArmorStand) return false;
        return !(living instanceof Player other) || other.getGameMode() != GameMode.SPECTATOR;
    }

    /** From the body's middle axis to the point of contact, flat; straight back when they coincide. */
    private static Vector awayFrom(Entity body, Location contact, Vector direction) {
        Vector away = body == null ? new Vector() : contact.toVector().subtract(body.getLocation().toVector()).setY(0.0);
        return away.lengthSquared() < 1.0e-6 ? direction.clone().multiply(-1.0) : away.normalize();
    }

    // ── C4 objective ──────────────────────────────────────────────────────────

    private static final String C4_ID = ProxyItemReader.C4_ID;
    /** Instead of 0 for the button that shoots. */
    private static final int PLANT_WITH_USE_KEY = 1;

    private void handleBombPlant(Player player, byte[] message) {
        if (message == null) return;
        boolean withUseKey = false;
        try {
            ByteBuf request = Unpooled.wrappedBuffer(message);
            if (request.isReadable()) {
                int how = readVarIntCsgo(request);
                if (how < 0 || how > PLANT_WITH_USE_KEY) {
                    plantDenied(player, "包点无效");
                    return;
                }
                withUseKey = how == PLANT_WITH_USE_KEY;
            }
        } catch (RuntimeException ignored) {
            return;
        }
        UUID key = player.getUniqueId();
        // The use key also takes things up and opens doors, so it does not complain.
        java.util.function.Consumer<String> deny = withUseKey ? reason -> {} : reason -> plantDenied(player, reason);
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            ItemStack held = player.getInventory().getItemInMainHand();
            String id = ProxyItemReader.readThrowableId(held);
            if (!C4Variant.isPlantable(id) || held.getAmount() <= 0) {
                deny.accept("请手持 C4");
                return;
            }
            // The client goes on asking as long as the button is held.
            if (isDeploying(player, id)) return;
            CombatGate.PlantMode plantMode = plugin.getCombatGate().plantMode(player);
            if (plantMode == CombatGate.PlantMode.DENY) {
                deny.accept("现在还不能下包");
                return;
            }
            String destroyDenial = destroyPlantDenial(player, id, plantMode);
            if (destroyDenial != null) {
                deny.accept(destroyDenial);
                return;
            }
            if (plantedBombs.containsKey(key) || plantProgressTasks.containsKey(key)) return;
            boolean inMatch = plantMode == CombatGate.PlantMode.ARENA_SITES;
            // CS2: neither planting nor defusing starts in the air. The client asks again while the key is held.
            if (inMatch && !standsOnGround(player)) {
                deny.accept("必须站在地上");
                return;
            }
            Location startLoc = player.getLocation().clone();
            var arenaBombs = arenaBombs();
            cn.yaoguang.csgoarena.port.ArenaBombPort.PlantDecision decision = null;
            if (plantMode == CombatGate.PlantMode.ARENA_SITES) {
                if (arenaBombs == null) {
                    deny.accept("拆弹模式未就绪");
                    return;
                }
                decision = arenaBombs.preparePlant(key, startLoc.getWorld().getName(),
                        startLoc.getX(), startLoc.getY(), startLoc.getZ());
                if (!decision.allowed()) {
                    deny.accept(PlantDenyTexts.of(decision.reason()));
                    return;
                }
            }
            var prepared = decision;
            // Hold-to-plant: bossbar fills over plant-seconds. Movement is locked
            // (see DefuseLockListener) instead of cancelling. Release sends cancel.
            int totalTicks = Math.max(1, prepared == null ? plugin.getC4PlantTicks()
                    : prepared.rules().value(cn.yaoguang.csgoarena.domain.RoomRule.PLANT_TIME) * 2);
            org.bukkit.boss.BossBar bar = org.bukkit.Bukkit.createBossBar(
                    "§c正在安放 C4 " + secondsText(totalTicks), org.bukkit.boss.BarColor.RED, org.bukkit.boss.BarStyle.SEGMENTED_10);
            bar.setProgress(0.0);
            bar.addPlayer(player);
            progressBars.put(key, bar);
            // Real time like the fuse: a slow server must not make a plant or a defuse longer.
            long startedAt = System.nanoTime();
            double startHealth = player.getHealth();
            playLocalActionSound(startLoc, C4Sounds.PLANT, player);
            var progressTask = player.getScheduler().runAtFixedRate(plugin, t -> {
                if (!player.isOnline() || player.isDead() || plantedBombs.containsKey(key)) {
                    cancelPlantProgress(key, bar); t.cancel(); return;
                }
                // Outside a match a hit still breaks it off; in CS2 it does not.
                if (!inMatch && player.getHealth() < startHealth - 0.001) {
                    cancelPlantProgress(key, bar); t.cancel(); return;
                }
                ItemStack cur = player.getInventory().getItemInMainHand();
            if (!id.equals(ProxyItemReader.readThrowableId(cur)) || cur.getAmount() <= 0) {
                    cancelPlantProgress(key, bar); t.cancel(); return;
                }
                Location now = player.getLocation();
                if (now.getWorld() != startLoc.getWorld()
                        || PlantLockPolicy.movementCancelsPlant(now.distanceSquared(startLoc))) {
                    cancelPlantProgress(key, bar); t.cancel(); return;
                }
                double done = C4Timing.actionProgress(System.nanoTime() - startedAt, totalTicks);
                bar.setProgress(done);
                if (done >= 1.0) {
                    plantProgressTasks.remove(key);
                    bar.removeAll();
                    t.cancel();
                    sendPlantState(player, false);
                    doPlant(player, cur, prepared);
                }
            }, () -> cancelPlantProgress(key, bar), 1L, 1L);
            plantProgressTasks.put(key, progressTask);
            sendPlantState(player, true);
        }, null);
    }

    /**
     * C4-破坏 needs its permission, and is refused anywhere the CSGO arena manages the player
     * (lobby, room or match), in a blocked world, and while Residence cannot protect claims.
     * Returns the player-facing reason, or {@code null} when allowed / not a C4-破坏.
     */
    private String destroyPlantDenial(Player player, String throwableId, CombatGate.PlantMode mode) {
        if (!C4Variant.isDestroy(throwableId)) return null;
        C4TerrainDestruction terrain = plugin.getTerrainDestruction();
        String world = player.getWorld() == null ? "" : player.getWorld().getName();
        boolean inArena = mode != CombatGate.PlantMode.FREE || plugin.getCombatGate().isManaged(player);
        if (terrain == null) return C4Variant.DESTROY_DISPLAY_NAME + " 尚未就绪";
        return C4Variant.plantDenial(true, player.hasPermission(C4Variant.DESTROY_PERMISSION), inArena,
                C4Variant.worldBlocked(world, terrain.blockedWorlds()),
                terrain.requireResidence(), terrain.residenceReady());
    }

    private void cancelPlantProgress(UUID key, org.bukkit.boss.BossBar bar) {
        plantProgressTasks.remove(key);
        progressBars.remove(key, bar);
        if (bar != null) bar.removeAll();
        Player planter = plugin.getServer().getPlayer(key);
        if (planter != null && planter.isOnline()) stopWorldSound(planter.getLocation(), C4Sounds.PLANT);
        sendPlantState(planter, false);
    }

    private void sendPlantState(Player player, boolean planting) {
        if (player == null || !player.isOnline()) return;
        ByteBuf buf = Unpooled.buffer(1);
        buf.writeBoolean(planting);
        byte[] packet = new byte[buf.readableBytes()];
        buf.readBytes(packet);
        TaczMux.send(plugin, player, TaczChannels.S2C_BOMB_PLANT_STATE, packet);
    }

    private void plantDenied(Player player, String reason) {
        if (player == null || reason == null || reason.isBlank()) return;
        player.getScheduler().run(plugin, task -> {
            if (player.isOnline()) player.sendActionBar(net.kyori.adventure.text.Component.text("§c无法安放 C4：" + reason));
        }, null);
    }


    private void doPlant(Player player, ItemStack held,
                         cn.yaoguang.csgoarena.port.ArenaBombPort.PlantDecision decision) {
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            String heldId = ProxyItemReader.readThrowableId(held);
            if (!C4Variant.isPlantable(heldId) || held.getAmount() <= 0) return;
            boolean destroysTerrain = C4Variant.destroysTerrain(heldId);
            // C4-破坏 is re-checked here (permission, arena, world, Residence) in case rules changed during the plant.
            if (destroysTerrain && (decision != null || destroyPlantDenial(
                    player, heldId, plugin.getCombatGate().plantMode(player)) != null)) {
                return;
            }
            Location location = player.getLocation().clone();
            cn.yaoguang.csgoarena.port.ArenaBombPort.ActiveBomb authority = null;
            if (decision != null) {
                var arenaBombs = arenaBombs();
                if (arenaBombs == null) return;
                authority = arenaBombs.completePlant(decision, location.getWorld().getName(),
                        location.getX(), location.getY(), location.getZ());
                if (authority == null) return;
            }
            UUID idKey = authority == null ? player.getUniqueId() : authority.roomId();
            if (plantedBombs.containsKey(idKey)) return;
            if (player.getGameMode() != GameMode.CREATIVE) {
                held.subtract(1);
                player.updateInventory();
                if (decision != null) plugin.getCombatGate().handEmptied(player);
            }
            C4PlantPlacement.Result planted = C4PlantPlacement.resolve(
                    location.getX(), location.getY(), location.getZ(), findPlantSupportTop(location));
            Location center = new Location(location.getWorld(), planted.x(), planted.y(), planted.z());
            long plantedAtMs = System.currentTimeMillis();
            int fuseTicks = authority == null ? plugin.getC4FuseTicks() : authority.fuseTicks();
            long fuseMillis = fuseTicks * 50L;
            PlantedBomb bomb = new PlantedBomb(idKey, authority, center,
                    plantedAtMs, fuseTicks * 50L, Integer.MIN_VALUE, planted.grounded(), destroysTerrain);
            plantedBombs.put(idKey, bomb);
            broadcastBombState(bomb, 1, Math.max(0, fuseTicks));
            stopWorldSound(center, C4Sounds.PLANT);
            if (fuseTicks <= 0) {
                return;
            }
            playFuseSound(bomb, bomb.sound.planted(), fuseMillis);
            notifyPlanted(bomb);
            var bombTask = player.getServer().getRegionScheduler().runAtFixedRate(plugin, center.getWorld(),
                    center.getBlockX() >> 4, center.getBlockZ() >> 4,
                    regionTask -> {
                        if (bomb.cleared() || !plantedBombs.containsKey(idKey)) {
                            regionTask.cancel();
                            return;
                        }
                        long now = System.currentTimeMillis();
                        long elapsedMs = now - bomb.plantedAtMs();
                        playFuseSound(bomb, bomb.sound.at(elapsedMs), fuseMillis - elapsedMs);
                        if (bomb.authority() != null) playFuseSound(bomb, bomb.sound.late(elapsedMs), fuseMillis - elapsedMs, true);
                        if (C4Timing.shouldExplode(elapsedMs, fuseMillis)) {
                            bombTasks.remove(idKey);
                            regionTask.cancel();
                            explodeBomb(player, bomb);
                            return;
                        }
                        long remaining = Math.max(0L, fuseMillis - elapsedMs);
                        if (remaining <= C4BlastWave.LEAD_MILLIS) prepareWave(bomb);
                        int seconds = (int) Math.ceil(remaining / 1000.0);
                        if (seconds != bomb.lastDisplayedSecond()) {
                            bomb.setLastDisplayedSecond(seconds);
                            broadcastBombState(bomb, 1, Math.max(0, (int) Math.ceil(remaining / 50.0)));
                        }
                    }, 1L, 1L);
            bombTasks.put(idKey, bombTask);
        }, null);
    }

    private void handleBombCancelPlant(Player player) {
        player.getScheduler().run(plugin, task -> {
            UUID key = player.getUniqueId();
            var scheduled = plantProgressTasks.remove(key);
            if (scheduled != null) scheduled.cancel();
            var bar = progressBars.remove(key);
            if (bar != null) bar.removeAll();
            stopWorldSound(player.getLocation(), C4Sounds.PLANT);
            sendPlantState(player, false);
        }, null);
    }

    private void handleBombDefuse(Player player) {
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            var arenaBombs = arenaBombs();
            var authoritative = arenaBombs == null ? null : arenaBombs.findDefusable(
                    player.getUniqueId(), player.getWorld().getName(), player.getX(), player.getY(), player.getZ(), 2.0);
            PlantedBomb found = authoritative == null ? null : plantedBombs.get(authoritative.roomId());
            if (found == null && plugin.getCombatGate().plantMode(player) != CombatGate.PlantMode.ARENA_SITES) {
                found = findNearbyStandaloneBomb(player);
            }
            if (found == null) return;
            final PlantedBomb bomb = found;
            if (bomb.authority() != null
                    && !plugin.getCombatGate().allows(player, TaczCombatAction.BOMB_DEFUSE, C4_ID)) {
                return;
            }
            if (isDefuseLocked(bomb)) {
                player.sendActionBar(net.kyori.adventure.text.Component.text("§cC4 即将爆炸，无法拆除"));
                return;
            }
            if (defuseTasks.containsKey(player.getUniqueId())) return;
            boolean inMatch = bomb.authority() != null;
            // The client asks again while the key is held: no bar and sound for a defuse that ends at once.
            if (inMatch && DefuseLookPolicy.lookingAway(player.getEyeLocation(), bomb.center())) return;
            if (inMatch && !standsOnGround(player)) {
                player.sendActionBar(net.kyori.adventure.text.Component.text("§c必须站在地上才能拆除 C4"));
                return;
            }
            if (inMatch && !bomb.claimDefuse(player.getUniqueId(), defuseTasks::containsKey)) {
                player.sendActionBar(net.kyori.adventure.text.Component.text("§c队友正在拆除 C4"));
                return;
            }
            boolean hasKit = hasDefuseKit(player);
            int defuseTicks = C4Timing.defuseTicks(hasKit,
                    inMatch ? bomb.authority().rules().value(cn.yaoguang.csgoarena.domain.RoomRule.DEFUSE_TIME) * 2 : plugin.getC4DefuseTicks(false),
                    inMatch ? bomb.authority().rules().value(cn.yaoguang.csgoarena.domain.RoomRule.DEFUSE_KIT_TIME) * 2 : plugin.getC4DefuseTicks(true));
            if (plugin.isDebug()) plugin.getLogger().info("[C4] " + player.getName()
                    + " defuse started kit=" + hasKit + " ticks=" + defuseTicks);
            UUID key = player.getUniqueId();
            Location startLoc = player.getLocation().clone();
            org.bukkit.boss.BossBar bar = org.bukkit.Bukkit.createBossBar(
                    "§b正在拆除 C4 " + secondsText(defuseTicks), org.bukkit.boss.BarColor.BLUE, org.bukkit.boss.BarStyle.SEGMENTED_10);
            bar.setProgress(0.0);
            bar.addPlayer(player);
            progressBars.put(key, bar);
            long startedAt = System.nanoTime();
            double startHealth = player.getHealth();
            playLocalActionSound(bomb.center(), C4Sounds.DEFUSE, player);
            var scheduled = player.getScheduler().runAtFixedRate(plugin, t -> {
                if (!player.isOnline() || player.isDead() || !plantedBombs.containsValue(bomb)
                        || isDefuseLocked(bomb)) {
                    cancelDefuseProgress(key, bar); t.cancel(); return;
                }
                if (!inMatch && player.getHealth() < startHealth - 0.001) {
                    cancelDefuseProgress(key, bar); t.cancel(); return;
                }
                Location now = player.getLocation();
                if (now.getWorld() != startLoc.getWorld()
                        || now.distanceSquared(bomb.center()) > 4.0) {
                    cancelDefuseProgress(key, bar); t.cancel(); return;
                }
                if (DefuseLookPolicy.lookingAway(player.getEyeLocation(), bomb.center())) {
                    cancelDefuseProgress(key, bar); t.cancel(); return;
                }
                double done = C4Timing.actionProgress(System.nanoTime() - startedAt, defuseTicks);
                bar.setProgress(done);
                if (done >= 1.0) {
                    cancelDefuseProgress(key, bar);
                    t.cancel();
                    if (bomb.authority() != null) {
                        if (arenaBombs == null || authoritative == null
                                || !arenaBombs.completeDefuse(key, bomb.key(), authoritative.roundId())) {
                            return;
                        }
                    }
                    var bombTask = bombTasks.remove(bomb.key());
                    if (bombTask != null) bombTask.cancel();
                    if (!plantedBombs.remove(bomb.key(), bomb)) return;
                    stopFuseSound(bomb);
                    broadcastBombState(bomb, 2, 0);
                }
            }, () -> cancelDefuseProgress(key, bar), 1L, 1L);
            defuseTasks.put(key, scheduled);
        }, null);
    }

    @SuppressWarnings("deprecation") // the client's own answer; only a plant or a defuse depends on it
    private static boolean standsOnGround(Player player) {
        return player.isOnGround();
    }

    /** How long it takes in all. The match HUD counts down from it with the progress of the bar. */
    static String secondsText(int ticks) {
        return ticks % 20 == 0 ? ticks / 20 + "s" : ticks / 20 + "." + ticks % 20 / 2 + "s";
    }

    private boolean hasDefuseKit(Player player) {
        var arenaPlugin = plugin.getServer().getPluginManager().getPlugin("YG-CSGOArena");
        if (!(arenaPlugin instanceof org.bukkit.plugin.Plugin arena)) return false;
        org.bukkit.NamespacedKey key = new org.bukkit.NamespacedKey(arena, "defuse_kit");
        for (ItemStack stack : player.getInventory().getContents()) {
            if (stack == null || stack.getType() != Material.SHEARS || !stack.hasItemMeta()) continue;
            if (stack.getItemMeta().getPersistentDataContainer()
                    .has(key, org.bukkit.persistence.PersistentDataType.BYTE)) return true;
        }
        return false;
    }

    private void handleBombCancelDefuse(Player player) {
        player.getScheduler().run(plugin, task -> {
            UUID key = player.getUniqueId();
            var scheduled = defuseTasks.remove(key);
            if (scheduled != null) {
                scheduled.cancel();
                defuseLeft.put(key, System.currentTimeMillis());
            }
            var bar = progressBars.remove(key);
            if (bar != null) bar.removeAll();
            stopWorldSound(player.getLocation(), C4Sounds.DEFUSE);
        }, null);
    }

    private void cancelDefuseProgress(UUID key, org.bukkit.boss.BossBar bar) {
        if (defuseTasks.remove(key) != null) defuseLeft.put(key, System.currentTimeMillis());
        progressBars.remove(key, bar);
        if (bar != null) bar.removeAll();
        Player defuser = plugin.getServer().getPlayer(key);
        if (defuser != null && defuser.isOnline()) {
            stopWorldSound(defuser.getLocation(), C4Sounds.DEFUSE);
        }
    }

    /**
     * Arena-driven teardown (round end, match end, pause, room close). Removes
     * the fuse timer, planted-bomb record and client visuals for the room's
     * bomb. Idempotent and thread-safe: all touched maps are concurrent.
     */
    public void cancelBomb(UUID roomId, String roundId, String reason) {
        PlantedBomb bomb = plantedBombs.get(roomId);
        if (bomb == null) return;
        boolean force = reason != null && (reason.contains("round") || reason.contains("elim")
                || reason.contains("match") || "paused".equals(reason) || "plugin-disable".equals(reason));
        if (!force && bomb.authority() != null && roundId != null && !roundId.isBlank()
                && !bomb.authority().roundId().equals(roundId)) {
            return; // stale cancel from an older round must not kill a newer bomb
        }
        bomb.markCleared();
        Location center = bomb.center();
        org.bukkit.World world = center.getWorld();
        Runnable teardown = () -> {
            plantedBombs.remove(roomId, bomb);
            var task = bombTasks.remove(roomId);
            if (task != null) task.cancel();
            stopFuseSound(bomb);
            broadcastBombState(bomb, 4, 0);
            if (plugin.isDebug()) plugin.getLogger().info("[C4] bomb cleared for room " + roomId + ": " + reason);
        };
        if (world != null) {
            plugin.getServer().getRegionScheduler().execute(plugin, world,
                    center.getBlockX() >> 4, center.getBlockZ() >> 4, teardown);
        } else {
            teardown.run();
        }
    }

    private cn.yaoguang.csgoarena.port.ArenaBombPort arenaBombs() {
        return plugin.getServer().getServicesManager().load(cn.yaoguang.csgoarena.port.ArenaBombPort.class);
    }

    /** PvP damage rule check; non-player targets are always allowed. */
    private boolean allowsPvpDamage(Player attacker, LivingEntity target, CombatGate.DamageKind kind) {
        if (!(target instanceof Player victim)) return true;
        return plugin.getCombatGate().allowsDamage(attacker, victim, kind);
    }

    // ── Action timeline (tacz:s2c_action_timeline v1, observers only) ─────────

    /** Nominal third-person fire action; matches the legacy client marker. */
    private static final long FIRE_ACTION_MS = 250L;
    /** Nominal gun (bayonet/stock) melee action; matches LocalPlayerMelee on the client. */
    private static final long GUN_MELEE_ACTION_MS = 900L;
    /** Observers' DRAW state; TACZ's default gun draw time (GunData.drawTime = 0.4 s). */
    private static final long DRAW_ACTION_MS = 400L;

    /** Players who would receive the shooter's legacy action packets. Must run on the shooter's region. */
    private java.util.List<Player> actionObservers(Player shooter) {
        java.util.List<Player> observers = new java.util.ArrayList<>();
        for (Entity entity : shooter.getWorld().getNearbyEntities(shooter.getLocation(),
                DEFAULT_GUN_BROADCAST_RANGE, DEFAULT_GUN_BROADCAST_RANGE, DEFAULT_GUN_BROADCAST_RANGE,
                e -> e instanceof Player && e != shooter && canSeeShooterVisual((Player) e, shooter))) {
            observers.add((Player) entity);
        }
        return observers;
    }

    private void sendTimeline(java.util.Collection<Player> observers, byte[] packet) {
        for (Player observer : observers) {
            TaczMux.send(plugin, observer, TaczChannels.S2C_ACTION_TIMELINE, packet);
        }
    }

    /** Removes {@code session} if it is still current and tells observers why the reload ended. */
    private boolean endReloadSession(Player player, UUID playerId, ReloadSession session,
                                     ActionTimeline.EndReason reason) {
        if (session == null || !reloadSessions.remove(playerId, session)) return false;
        broadcastReloadEnd(player, session, reason);
        return true;
    }

    private void broadcastReloadEnd(Player player, ReloadSession session, ActionTimeline.EndReason reason) {
        if (player == null || !player.isOnline() || session == null) return;
        long elapsed = System.currentTimeMillis() - session.startedAtMs();
        sendTimeline(actionObservers(player), ActionTimeline.end(player.getEntityId(), session.timelineSequence(),
                ActionTimeline.Action.RELOAD, elapsed, reason));
        if (reason != ActionTimeline.EndReason.COMPLETED) sendHands(player, session.gunId(), null, HandSound.STOP);
        if (plugin.isDebug()) {
            plugin.getLogger().info("[TaczBridge][timeline] " + player.getName() + " reload#"
                    + session.timelineSequence() + " end=" + reason + " elapsedMs=" + elapsed);
        }
    }

    private boolean canSeeShooterVisual(Player viewer, Player shooter) {
        if (viewer == null || shooter == null || viewer.equals(shooter)) return true;
        var smoke = plugin.getSmokeVolumes();
        return smoke == null || !smoke.hiddenFrom(viewer.getUniqueId(), shooter.getUniqueId());
    }

    /** Everybody who is in the room of the match now, whether they were there at the plant or not. */
    private java.util.Collection<? extends Player> bombAudience(PlantedBomb bomb) {
        if (bomb.authority() != null) {
            return plugin.getCombatGate().membersOf(bomb.authority().roomId()).stream()
                    .map(plugin.getServer()::getPlayer).filter(java.util.Objects::nonNull).toList();
        }
        Location center = bomb.center();
        World world = center == null ? null : center.getWorld();
        if (world == null) return java.util.List.of();
        java.util.List<Player> nearby = new java.util.ArrayList<>();
        for (Player player : world.getPlayers()) {
            if (player == null || !player.isOnline()) continue;
            Location at = player.getLocation();
            if (at.getWorld() == null || !sameWorld(at.getWorld(), world)) continue;
            double distanceSquared;
            try {
                distanceSquared = at.distanceSquared(center);
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            boolean planter = player.getUniqueId().equals(bomb.key());
            boolean listens = StandaloneBombAudiencePolicy.listensToBombState(TaczMux.channelsOf(player));
            if (StandaloneBombAudiencePolicy.include(true, distanceSquared, planter, listens)) {
                nearby.add(player);
            }
        }
        return nearby;
    }

    private void playWorldSound(Location at, String key, float volume) {
        if (at == null || at.getWorld() == null || key == null) return;
        for (Player listener : at.getWorld().getPlayers()) {
            if (!listener.isOnline()) continue;
            listener.getScheduler().run(plugin, task -> {
                if (listener.isOnline()) C4Sounds.play(listener, at, key, volume);
            }, null);
        }
    }

    private void playLocalActionSound(Location at, String key, Player actor) {
        if (at == null || at.getWorld() == null || key == null) return;
        for (Player listener : at.getWorld().getPlayers()) {
            if (!listener.isOnline()) continue;
            listener.getScheduler().run(plugin, task -> {
                if (listener.isOnline()) C4Sounds.playLocalAction(listener, at, key, actor);
            }, null);
        }
    }

    private void stopWorldSound(Location at, String key) {
        if (at == null || at.getWorld() == null || key == null) return;
        for (Player listener : at.getWorld().getPlayers()) {
            C4Sounds.stop(listener, key);
        }
    }

    private void playFuseSound(PlantedBomb bomb, C4FuseSound.Cue cue, long leftMillis) {
        playFuseSound(bomb, cue, leftMillis, false);
    }

    /** @param late only for members of the match who were not there at the plant */
    private void playFuseSound(PlantedBomb bomb, C4FuseSound.Cue cue, long leftMillis, boolean late) {
        if (cue.recorded() == null && cue.vanilla() == null) return;
        if (plugin.isDebug() && cue.recorded() != null && !late) {
            plugin.getLogger().info("[C4] sound start " + cue.recorded() + ", " + leftMillis + " ms left");
        }
        for (Player listener : bombAudience(bomb)) {
            if (late && bomb.authority().participants().containsKey(listener.getUniqueId())) continue;
            boolean recorded = TaczMux.channelsOf(listener).contains(TaczChannels.S2C_C4_SOUNDS);
            String key = recorded ? cue.recorded() : cue.vanilla();
            if (key == null) continue;
            listener.getScheduler().run(plugin, task ->
                    C4Sounds.playFuse(listener, bomb.center(), key, recorded ? 1.0f : cue.vanillaPitch()), null);
        }
    }

    private void stopFuseSound(PlantedBomb bomb) {
        if (plugin.isDebug()) plugin.getLogger().info("[C4] sound stop");
        for (Player listener : bombAudience(bomb)) {
            if (!listener.isOnline()) continue;
            listener.getScheduler().run(plugin, task -> stopFuseSound(listener), null);
        }
    }

    private static void stopFuseSound(Player listener) {
        C4Sounds.stop(listener, C4Sounds.FUSE);
        C4Sounds.stop(listener, C4Sounds.BEEP);
        C4Sounds.stop(listener, C4Sounds.LAST);
        C4Sounds.stop(listener, C4Sounds.EXPLODE);
    }

    /** For clients that do not say it themselves. Where it lies they have to find out. */
    private void notifyPlanted(PlantedBomb bomb) {
        if (bomb.authority() == null) return;
        for (Player listener : bombAudience(bomb)) {
            UUID playerId = listener.getUniqueId();
            if (bomb.authority().participants().get(playerId) != cn.yaoguang.csgoarena.domain.Team.CT) continue;
            // Clients of the same age draw the banner.
            if (TaczMux.channelsOf(listener).contains(TaczChannels.S2C_CSGO_HURT_FROM)) continue;
            listener.getScheduler().run(plugin, task -> {
                if (listener.isOnline()) listener.sendActionBar("§9C4 已安放");
            }, null);
        }
    }

    public void broadcastCarryBombState(UUID roomId, String roundId, int state, UUID carrierId,
                                        double x, double y, double z, long revision,
                                        java.util.Collection<UUID> terroristIds) {
        if (roomId == null || terroristIds == null || terroristIds.isEmpty()) return;
        ByteBuf buf = Unpooled.buffer(160);
        byte[] packet;
        try {
            writeVarInt(buf, 2);
            writeUuid(buf, roomId);
            writeString(buf, roundId == null ? "" : roundId);
            writeVarInt(buf, state);
            writeVarInt(buf, -1);
            buf.writeDouble(x);
            buf.writeDouble(y);
            buf.writeDouble(z);
            writeVarInt(buf, 0);
            buf.writeLong(revision);
            buf.writeBoolean(carrierId != null);
            if (carrierId != null) writeUuid(buf, carrierId);
            packet = new byte[buf.readableBytes()];
            buf.readBytes(packet);
        } finally {
            buf.release();
        }
        for (UUID playerId : terroristIds) {
            Player target = plugin.getServer().getPlayer(playerId);
            if (target == null || !target.isOnline()) continue;
            target.getScheduler().run(plugin, task -> {
                if (target.isOnline()) TaczMux.send(plugin, target, TaczChannels.S2C_BOMB_STATE_V1, packet);
            }, null);
        }
    }

    public void broadcastCorpse(UUID roomId, String roundId, int operation, UUID victimId,
                                double x, double y, double z, float yaw,
                                java.util.Collection<UUID> recipients) {
        if (roomId == null || recipients == null || recipients.isEmpty()) return;
        ByteBuf buf = Unpooled.buffer(96);
        byte[] packet;
        try {
            writeVarInt(buf, 1);
            writeVarInt(buf, operation);
            writeUuid(buf, roomId);
            writeString(buf, roundId == null ? "" : roundId);
            writeUuid(buf, victimId == null ? new UUID(0, 0) : victimId);
            buf.writeDouble(x);
            buf.writeDouble(y);
            buf.writeDouble(z);
            buf.writeFloat(yaw);
            packet = new byte[buf.readableBytes()];
            buf.readBytes(packet);
        } finally {
            buf.release();
        }
        for (UUID playerId : recipients) {
            Player target = plugin.getServer().getPlayer(playerId);
            if (target == null || !target.isOnline()) continue;
            target.getScheduler().run(plugin, task -> {
                if (target.isOnline()) TaczMux.send(plugin, target, TaczChannels.S2C_CORPSE_V1, packet);
            }, null);
        }
    }

    private void broadcastBombState(PlantedBomb bomb, int state, int remainingTicks) {
        byte[] packet = bombState(bomb, state, remainingTicks);
        java.util.Set<UUID> told = new java.util.HashSet<>();
        for (Player target : bombAudience(bomb)) {
            if (target == null || !target.isOnline()) continue;
            told.add(target.getUniqueId());
            target.getScheduler().run(plugin, task -> {
                if (target.isOnline()) TaczMux.send(plugin, target, TaczChannels.S2C_BOMB_STATE_V1, packet);
            }, null);
        }
        if (bomb.authority() == null) return;
        // Who has left the match is told once that it is over: no marker and no sound of it goes with him.
        for (UUID playerId : bomb.listeners.leftSince(told)) {
            Player gone = plugin.getServer().getPlayer(playerId);
            if (gone == null) continue;
            byte[] cleared = bombState(bomb, 4, 0);
            gone.getScheduler().run(plugin, task -> {
                if (!gone.isOnline()) return;
                stopFuseSound(gone);
                TaczMux.send(plugin, gone, TaczChannels.S2C_BOMB_STATE_V1, cleared);
            }, null);
        }
    }

    private static byte[] bombState(PlantedBomb bomb, int state, int remainingTicks) {
        ByteBuf buf = Unpooled.buffer(128);
        int protocol = StandaloneBombAudiencePolicy.protocol(bomb.authority() != null);
        try {
            writeVarInt(buf, protocol);
            writeUuid(buf, bomb.authority() == null ? bomb.key() : bomb.authority().roomId());
            writeString(buf, bomb.authority() == null ? StandaloneBombAudiencePolicy.round(bomb.key(), bomb.plantedAtMs) : bomb.authority().roundId());
            writeVarInt(buf, state);
            writeVarInt(buf, bomb.authority() == null ? -1 : bomb.authority().site().ordinal());
            buf.writeDouble(bomb.center().getX());
            buf.writeDouble(bomb.center().getY());
            buf.writeDouble(bomb.center().getZ());
            writeVarInt(buf, Math.max(0, remainingTicks));
            buf.writeLong(bomb.authority() == null ? bomb.revision() : bomb.authority().revision());
            if (protocol >= 2) {
                buf.writeBoolean(false);
            }
            if (protocol >= 3) {
                buf.writeBoolean(bomb.grounded());
            }
            byte[] packet = new byte[buf.readableBytes()];
            buf.readBytes(packet);
            return packet;
        } finally {
            buf.release();
        }
    }

    private static void writeUuid(ByteBuf buf, UUID value) {
        buf.writeLong(value.getMostSignificantBits());
        buf.writeLong(value.getLeastSignificantBits());
    }

    private boolean isDefuseLocked(PlantedBomb bomb) {
        return C4Timing.defuseLocked(System.currentTimeMillis() - bomb.plantedAtMs(), fuseMillisOf(bomb));
    }

    private long fuseMillisOf(PlantedBomb bomb) {
        int ticks = bomb.authority() == null ? plugin.getC4FuseTicks() : bomb.authority().fuseTicks();
        return Math.max(1, ticks) * 50L;
    }

    private static double findPlantSupportTop(Location feet) {
        World world = feet == null ? null : feet.getWorld();
        if (world == null) return Double.NaN;
        int minY = feet.getBlockY() - 2;
        for (int y = feet.getBlockY(); y >= minY; y--) {
            org.bukkit.block.Block block = world.getBlockAt(feet.getBlockX(), y, feet.getBlockZ());
            if (block == null || block.getType().isAir()) continue;
            String name = block.getType().name();
            if (!block.getType().isSolid() && !name.contains("MUSHROOM") && !name.contains("SLAB")) continue;
            double top = block.getBoundingBox().getMaxY();
            if (feet.getY() - top <= C4PlantPlacement.SEARCH_DOWN + 0.05) return top;
        }
        return Double.NaN;
    }

    private static boolean sameWorld(World a, World b) {
        return a != null && b != null && (a == b || a.getUID().equals(b.getUID())
                || a.getName().equalsIgnoreCase(b.getName()));
    }

    private PlantedBomb findNearbyStandaloneBomb(Player player) {
        Location here = player.getLocation();
        PlantedBomb best = null;
        double bestDist = 4.0;
        for (PlantedBomb bomb : plantedBombs.values()) {
            if (bomb == null || bomb.cleared() || bomb.authority() != null) continue;
            if (!sameWorld(bomb.center().getWorld(), here.getWorld())) continue;
            double dist;
            try {
                dist = bomb.center().distanceSquared(here);
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            if (dist <= bestDist) {
                best = bomb;
                bestDist = dist;
            }
        }
        return best;
    }

    /** Follows the way of the blast in advance, so that the explosion itself has nothing to compute. */
    private void prepareWave(PlantedBomb bomb) {
        if (bomb.wave != null || bomb.authority() == null
                || bomb.authority().rules().on(cn.yaoguang.csgoarena.domain.RoomRule.C4_BLAST)) return;
        Location center = bomb.center();
        bomb.wave = center.getWorld() == null ? null
                : C4BlastWave.prepare(plugin, center.getWorld(), center, blastRadius(bomb),
                        cn.yaoguang.taczbridge.integration.ArenaCombatGate.barriers(bomb.authority().rules()));
    }

    private static double blastRadius(PlantedBomb bomb) {
        return bomb.authority() == null ? C4ExplosionDamage.RADIUS : C4ExplosionDamage.radiusForLethal(
                bomb.authority().rules().value(cn.yaoguang.csgoarena.domain.RoomRule.C4_RANGE));
    }

    /** The lethal range counts for the health players start with in this room. */
    private static double blastStrength(PlantedBomb bomb) {
        return bomb.authority() == null ? 1.0
                : bomb.authority().rules().value(cn.yaoguang.csgoarena.domain.RoomRule.START_HEALTH) / 100.0;
    }

    /** Every player looks up his own way on his own thread. */
    private void hitWithWave(PlantedBomb bomb, World world, java.util.Collection<Player> victims, BlastField wave) {
        double radius = blastRadius(bomb);
        double strength = blastStrength(bomb);
        for (Player target : victims) {
            target.getScheduler().run(plugin, task -> {
                if (!target.isOnline() || !plugin.getCombatGate().isManaged(target) || !sameWorld(target.getWorld(), world)) return;
                Location at = target.getLocation();
                double way = Math.min(wave.distanceTo(at.getX(), at.getY() + 0.1, at.getZ()),
                        wave.distanceTo(at.getX(), at.getY() + target.getHeight() * 0.6, at.getZ()));
                double amount = C4ExplosionDamage.raw(way, radius) * strength;
                if (plugin.isDebug()) {
                    plugin.getLogger().info(String.format(java.util.Locale.ROOT, "[C4] blast %s way=%.1f line=%.1f damage=%.0f",
                            target.getName(), way, at.distance(bomb.center()), amount));
                }
                if (amount <= 0.0) return;
                tellHit(target, null, null, bomb.center(), amount);
                C4TrueDamage.apply(target, amount);
            }, null);
        }
    }

    private void explodeBomb(Player owner, PlantedBomb bomb) {
        if (bomb.cleared()) return;
        bombTasks.remove(bomb.key());
        if (!plantedBombs.remove(bomb.key(), bomb)) return;
        Location center = bomb.center();
        if (bomb.authority() != null) {
            var arenaBombs = arenaBombs();
            if (arenaBombs != null) {
                arenaBombs.explode(bomb.authority().roomId(), bomb.authority().roundId());
            }
        }
        broadcastBombState(bomb, 3, 0);
        World world = center.getWorld();
        if (world == null) return;
        C4ExplosionVisual.play(plugin, center);
        playFuseSound(bomb, bomb.sound.exploded(), 0L);
        // CS2 (July 2026): it also drives smokes apart and puts out fires; those of its own match, like its damage.
        java.util.function.Predicate<UUID> whose = bomb.authority() != null ? thrower -> thrower != null && bomb.authority().participants().containsKey(thrower)
                : thrower -> thrower == null || !(plugin.getServer().getPlayer(thrower) instanceof Player player && plugin.getCombatGate().isManaged(player));
        if (plugin.getSmokeVolumes() != null) plugin.getSmokeVolumes().disperse(center, C4ExplosionDamage.RADIUS,
                (int) Math.round(20.0 * plugin.getConfig().getDouble("smoke.c4-disperse-seconds", 3.0)), whose);
        plugin.getFires().blowOut(center, C4ExplosionDamage.RADIUS, whose);
        // C4-破坏: the same blast as C4 (range follows C4ExplosionDamage.RADIUS) that also digs a
        // crater. Residence claims are skipped inside C4TerrainDestruction.
        if (bomb.destroysTerrain()) {
            plugin.getTerrainDestruction().detonate(world, center);
        }
        // Players only — animals and other mobs never take C4 blast HP, including outside the arena.
        // Do not use getNearbyEntities: Folia forbids scanning chunks this region does not own.
        java.util.LinkedHashSet<Player> victims = new java.util.LinkedHashSet<>();
        double radiusSq = C4ExplosionDamage.RADIUS * C4ExplosionDamage.RADIUS;
        // A match bomb hits its own match, any other bomb only players outside matches.
        for (Player player : bomb.authority() != null ? java.util.List.<Player>of() : world.getPlayers()) {
            if (player == null || !player.isOnline() || plugin.getCombatGate().isManaged(player)) continue;
            try {
                if (player.getLocation().distanceSquared(center) <= radiusSq) {
                    victims.add(player);
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (bomb.authority() != null) {
            for (UUID targetId : bomb.authority().participants().keySet()) {
                Player target = plugin.getServer().getPlayer(targetId);
                // Who has left the match since the plant is back in the survival world.
                if (target != null && target.isOnline() && plugin.getCombatGate().isManaged(target)) victims.add(target);
            }
        }
        prepareWave(bomb); // only for a fuse so short that no tick came before the end
        if (bomb.wave != null) {
            bomb.wave.whenComplete((wave, failed) -> {
                if (failed == null) {
                    hitWithWave(bomb, world, victims, wave);
                    return;
                }
                plugin.getLogger().log(java.util.logging.Level.WARNING,
                        "[C4] The way of the blast could not be followed; using the straight line", failed);
                plugin.getServer().getRegionScheduler().execute(plugin, center, () -> hitInLine(bomb, world, victims));
            });
            return;
        }
        hitInLine(bomb, world, victims);
    }

    /** The straight line, weakened by the walls it crosses. */
    private void hitInLine(PlantedBomb bomb, World world, java.util.Collection<Player> victims) {
        Location center = bomb.center();
        double radius = blastRadius(bomb);
        for (Player target : victims) {
            if (!target.isOnline() || !sameWorld(target.getWorld(), world)) continue;
            double distance;
            try {
                distance = target.getLocation().distance(center);
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            double walls = 1.0;
            try {
                walls = C4ExplosionRay.best(world, center, target, bomb.authority() == null ? Barriers.BLOCK
                        : cn.yaoguang.taczbridge.integration.ArenaCombatGate.barriers(bomb.authority().rules()));
            } catch (RuntimeException ignored) {
                walls = 1.0;
            }
            double amount = C4ExplosionDamage.toScene(
                    C4ExplosionDamage.afterWalls(C4ExplosionDamage.raw(distance, radius) * blastStrength(bomb), walls),
                    plugin.getCombatGate().isManaged(target));
            if (amount <= 0.0) continue;
            target.getScheduler().run(plugin, task -> {
                if (!target.isOnline()) return;
                if (bomb.authority() == null) {
                    C4OutsideDamage.apply(plugin, target, bomb.key(), amount);
                    return;
                }
                if (!plugin.getCombatGate().isManaged(target)) return;
                tellHit(target, null, null, center, amount);
                C4TrueDamage.apply(target, amount);
            }, null);
        }
    }

    public void close() {
        bombTasks.values().forEach(io.papermc.paper.threadedregions.scheduler.ScheduledTask::cancel);
        defuseTasks.values().forEach(io.papermc.paper.threadedregions.scheduler.ScheduledTask::cancel);
        plantProgressTasks.values().forEach(io.papermc.paper.threadedregions.scheduler.ScheduledTask::cancel);
        progressBars.values().forEach(org.bukkit.boss.BossBar::removeAll);
        // A disabled plugin can neither schedule nor send; the clients forget the bomb when they leave.
        if (plugin.isEnabled()) {
            for (PlantedBomb bomb : java.util.List.copyOf(plantedBombs.values())) broadcastBombState(bomb, 4, 0);
        }
        grenadesInFlight.clear();
        bombTasks.clear();
        defuseTasks.clear();
        plantProgressTasks.clear();
        progressBars.clear();
        plantedBombs.clear();
        boltInProgress.clear();
        warnedNoArena.clear();
    }

    private static final class PlantedBomb {
        private final UUID key;
        private final cn.yaoguang.csgoarena.port.ArenaBombPort.ActiveBomb authority;
        private final Location center;
        private final boolean grounded;
        private final boolean destroysTerrain;
        private final long plantedAtMs;
        private final C4FuseSound sound;
        private final BombListeners listeners = new BombListeners();
        private int lastDisplayedSecond;
        private long revision;
        private final java.util.concurrent.atomic.AtomicBoolean cleared = new java.util.concurrent.atomic.AtomicBoolean();
        private UUID defuser;
        /** Set shortly before the end of a match bomb whose blast follows open paths. */
        private volatile java.util.concurrent.CompletableFuture<BlastField> wave;

        private PlantedBomb(UUID key, cn.yaoguang.csgoarena.port.ArenaBombPort.ActiveBomb authority,
                            Location center, long plantedAtMs,
                            long fuseMillis, int lastDisplayedSecond, boolean grounded,
                            boolean destroysTerrain) {
            this.key = key;
            this.destroysTerrain = destroysTerrain;
            this.authority = authority;
            this.center = center.clone();
            this.plantedAtMs = plantedAtMs;
            this.sound = new C4FuseSound(fuseMillis);
            this.lastDisplayedSecond = lastDisplayedSecond;
            this.grounded = grounded;
        }

        private UUID key() { return key; }
        private cn.yaoguang.csgoarena.port.ArenaBombPort.ActiveBomb authority() { return authority; }
        private Location center() { return center.clone(); }
        private boolean grounded() { return grounded; }
        private boolean destroysTerrain() { return destroysTerrain; }
        private long plantedAtMs() { return plantedAtMs; }
        private int lastDisplayedSecond() { return lastDisplayedSecond; }
        private void setLastDisplayedSecond(int second) { this.lastDisplayedSecond = second; }
        private long revision() { return ++revision; }
        /** CS2: one player defuses at a time. The place is free again once that player's task is gone. */
        private synchronized boolean claimDefuse(UUID playerId, java.util.function.Predicate<UUID> stillDefusing) {
            if (defuser != null && !defuser.equals(playerId) && stillDefusing.test(defuser)) return false;
            defuser = playerId;
            return true;
        }

        private void markCleared() { cleared.set(true); }
        private boolean cleared() { return cleared.get(); }
    }


    /**
     * Handles {@code c2s_player_fire_select}.
     *
     * <p>Sends {@code s2c_gunfire_select} confirmation.
     *
     * <p>Payload (ServerMessageGunFireSelect):
     * <pre>VarInt entityId | ItemStack gunItem</pre>
     */
    // MOD FireMode 枚举顺序（com.tacz.guns.api.item.gun.FireMode）：AUTO=0, SEMI=1, BURST=2, UNKNOWN=3。
    // 客户端 writeEnum 写 ordinal 的 VarInt；此处按序号映射回 ProxyState 使用的字符串名。
    private static final String[] FIRE_MODE_NAMES = { "AUTO", "SEMI", "BURST", "UNKNOWN" };

    /**
     * 问题2：写回权威代理的 GunFireMode NBT。客户端已按枪械 fireModeSet 本地轮换并把结果随
     * C2S_FIRE_SELECT 上报；服务端信任该模式并写回手中代理，使后续每次开火 rewriteHeldProxy
     * 保留正确模式（否则全自动第一发后被服务端旧模式覆盖回半自动）。仅接受合法枚举名，
     * 非法/UNKNOWN 时不改动，只回发 S2C 供原生动画同步。
     */
    private void handleFireSelect(Player player, byte[] message) {
        if (plugin.isDebug())
            plugin.getLogger().info("[TaczBridge] " + player.getName() + " TACZ action: fire_select");

        String requested = null;
        if (message != null && message.length > 0) {
            try {
                ByteBuf buf = Unpooled.wrappedBuffer(message);
                int ordinal = readVarIntStrict(buf);
                if (ordinal >= 0 && ordinal < FIRE_MODE_NAMES.length) {
                    String name = FIRE_MODE_NAMES[ordinal];
                    if (!"UNKNOWN".equals(name)) requested = name;
                }
            } catch (RuntimeException ignored) {
                // 载荷异常：退化为仅回发 S2C（不改 NBT）。
            }
        }
        final String newMode = requested;

        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            if (newMode != null) {
                int slot = player.getInventory().getHeldItemSlot();
                ProxyItemReader.ProxyState state = ProxyItemReader.readState(
                        player.getInventory().getItem(slot));
                if (state != null) {
                    GunAmmoStore.Profile profile = plugin.getAmmoStore().get(state.gunId());
                    Cs2WeaponDefinition cs2 = cs2For(player, state.gunId());
                    String safeMode = cs2 != null ? cs2.matchFireMode(isMatchClient(player) ? newMode : "") : profile.sanitizeFireMode(newMode);
                    if (!safeMode.equals(state.fireMode())) {
                        ProxyItemReader.ProxyState updated = withFireMode(state, safeMode);
                        rewriteProxyAtSlot(player, slot, updated, updated.ammo(), updated.bulletInBarrel());
                    }
                }
            }
            byte[] pkt = buildEntityItemPacket(player.getEntityId());
            TaczMux.send(plugin, player, TaczChannels.S2C_GUN_FIRE_SELECT, pkt);
        }, null);
    }

    /** 返回替换了 fireMode 的新 ProxyState（其余字段不变）。 */
    private ProxyItemReader.ProxyState withFireMode(
            ProxyItemReader.ProxyState state, String fireMode) {
        return new ProxyItemReader.ProxyState(state.gunId(), state.instanceId(), state.ammo(),
                fireMode, state.bulletInBarrel(), state.displayId(), state.attachmentLock(), state.attachments(),
                state.enchantments(), state.durability(), state.maxDurability());
    }

    // ── Manual-action bolt ────────────────────────────────────────────────────

    /**
     * 把手动枪机弹匣中的一发转移到膛内，并同步新的代理枪状态。
     *
     * <p>问题1/6：拉栓循环从 C2S_BOLT 到达这一刻（= 客户端拉栓动画开始）计时，整段
     * bolt_action_time 走完才置弹。之前从"开火时刻"计时，而客户端要等开火冷却过后才发 C2S_BOLT，
     * 导致到点时剩余时长≤0 → 立即置弹 → 动画没走完就能再开火（甚至完全无冷却）。改为从拉栓开始
     * 计时后，整段拉栓动作走完膛内才重新有弹，期间开火被 handleShoot 的
     * (isManualAction && !bulletInBarrel) 拦截。用 {@link #boltInProgress} 防止同一循环重复扣弹。</p>
     */
    private void handleBolt(Player player) {
        UUID playerId = player.getUniqueId();
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline() || isReloading(player)) return;

            ItemStack held = player.getInventory().getItemInMainHand();
            ProxyItemReader.ProxyState state = ProxyItemReader.readState(held);
            if (state == null || state.bulletInBarrel()) return;
            if (!plugin.getCombatGate().allows(player, TaczCombatAction.GUN_BOLT, state.gunId())) return;

            GunAmmoStore.Profile profile = plugin.getAmmoStore().get(state.gunId());
            if (!profile.isManualAction() || state.ammo() <= 0) return;

            // 拉栓循环时长从这一刻（= 客户端拉栓动画开始）计时。为 0 表示 MOD 未设拉栓时长
            // （原版即瞬发上膛），立即完成。否则整段 bolt_action_time 走完才置弹——期间膛内为空，
            // 手动枪机开火被 handleShoot 的 (isManualAction && !bulletInBarrel) 拦截，
            // 因此在整段拉栓动作结束前无法再开火（问题1）。
            long boltMillis = profile.boltActionMillis();
            if (boltMillis <= 0L) {
                completeBolt(player, state);
                return;
            }
            // 防重入：同一拉栓循环内重复的 C2S_BOLT 不重置计时，直接忽略。
            if (!boltInProgress.add(playerId)) return;
            long delayTicks = Math.max(1L, (boltMillis + 49L) / 50L);
            player.getScheduler().runDelayed(plugin, delayed -> {
                boltInProgress.remove(playerId);
                if (!player.isOnline() || isReloading(player)) return;
                ItemStack nowHeld = player.getInventory().getItemInMainHand();
                ProxyItemReader.ProxyState nowState = ProxyItemReader.readState(nowHeld);
                if (nowState == null || nowState.bulletInBarrel()) return;
                if (!nowState.gunId().equals(state.gunId()) || nowState.ammo() <= 0) return;
                completeBolt(player, nowState);
            }, () -> boltInProgress.remove(playerId), delayTicks);
        }, null);
    }

    /** 把手动枪机弹匣中的一发转移到膛内并同步；调用方已确认可拉栓且拉栓循环时长已满足。 */
    private void completeBolt(Player player, ProxyItemReader.ProxyState state) {
        rewriteHeldProxy(player, state, state.ammo() - 1, true);
        if (plugin.isDebug()) {
            plugin.getLogger().info("[TaczBridge] " + player.getName()
                    + " bolt chambered " + state.gunId()
                    + " [magazine=" + (state.ammo() - 1) + "]");
        }
    }

    // ── Timestamp sync ────────────────────────────────────────────────────────

    /**
     * Handles {@code c2s_sync_base_timestamp}.
     *
     * <p>This is the CLIENT's confirmation that it received our
     * {@code s2c_sync_base_timestamp} (sent on join in {@link
     * cn.yaoguang.taczbridge.listener.PlayerJoinListener}).  The handshake is
     * already complete by this point — do NOT send another S2C here or we
     * create an infinite ping-pong loop.
     */
    private void handleSyncTimestamp(Player player) {
        if (plugin.isDebug())
            plugin.getLogger().info("[TaczBridge] " + player.getName() + " timestamp handshake confirmed");
    }

    // ── Aim ──────────────────────────────────────────────────────────────────

    private void handleAim(Player player, byte[] message) {
        if (message.length != 1) return;
        boolean isAim = message[0] != 0;
        // The held item and the movement-speed attribute belong to the player's region thread;
        // this method runs on the netty thread. The entity scheduler keeps packet order, so a
        // shot queued after this aim change still sees it.
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            ItemStack held = player.getInventory().getItemInMainHand();
            ProxyItemReader.ProxyState state = ProxyItemReader.readState(held);
            if (state == null) {
                aiming.remove(player.getUniqueId());
                broadcastAimEnd(player, ActionTimeline.EndReason.CANCELLED);
                return;
            }
            aiming.put(player.getUniqueId(), new AimState(isAim, state.instanceId(), System.currentTimeMillis()));
            // Observers learn about aim changes only (the client sends changes only).
            if (isAim) {
                broadcastAimStart(player);
                Cs2WeaponDefinition weapon = cs2For(player, state.gunId());
                if (weapon != null && weapon.zoomLevels > 0) sendHands(player, state.gunId(), state.displayId(), HandSound.ZOOM);
            }
            else broadcastAimEnd(player, ActionTimeline.EndReason.COMPLETED);
            if (plugin.getMoveSpeed() != null) plugin.getMoveSpeed().apply(player);
            if (plugin.isDebug()) {
                plugin.getLogger().info("[TaczBridge] " + player.getName() + " aim=" + isAim);
            }
        }, null);
    }

    private void broadcastAimStart(Player player) {
        long sequence = ActionTimeline.nextSequence();
        if (aimTimeline.putIfAbsent(player.getUniqueId(), sequence) != null) return;
        sendTimeline(actionObservers(player), ActionTimeline.start(player.getEntityId(), sequence,
                ActionTimeline.Action.AIM, 0L, 0L, 0));
    }

    private void broadcastAimEnd(Player player, ActionTimeline.EndReason reason) {
        Long sequence = aimTimeline.remove(player.getUniqueId());
        if (sequence == null) return;
        sendTimeline(actionObservers(player), ActionTimeline.end(player.getEntityId(), sequence,
                ActionTimeline.Action.AIM, 0L, reason));
    }

    private void handleZoom(Player player) {
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            int slot = player.getInventory().getHeldItemSlot();
            ItemStack held = player.getInventory().getItem(slot);
            ProxyItemReader.ProxyState state = ProxyItemReader.readState(held);
            if (state == null) return;
            ProxyItemReader.AttachmentState scope = state.attachment(AttachmentMetadataStore.Type.SCOPE);
            if (scope == null) return;
            String zoomed = ProxyGunFactory.attachmentItemSnbt(scope.id(), scope.zoomNumber() + 1);
            int laser = ProxyGunFactory.laserColor(scope.itemStackSnbt());
            ProxyItemReader.AttachmentState updatedScope = new ProxyItemReader.AttachmentState(scope.id(),
                    laser < 0 ? zoomed : ProxyGunFactory.withLaserColor(zoomed, laser), scope.zoomNumber() + 1);
            ProxyItemReader.ProxyState updatedState = state.withAttachment(AttachmentMetadataStore.Type.SCOPE,
                    updatedScope, state.ammo());
            rewriteProxyAtSlot(player, slot, updatedState, updatedState.ammo(), updatedState.bulletInBarrel());
            // The step after the last one is the way out of the scope.
            Cs2WeaponDefinition weapon = cs2For(player, state.gunId());
            if (weapon != null && weapon.zoomLevels > 0 && Math.floorMod(scope.zoomNumber() + 1, weapon.zoomLevels) != 0) {
                sendHands(player, state.gunId(), state.displayId(), HandSound.ZOOM);
            }
        }, null);
    }

    private double selectedInaccuracy(Player player, GunDamageResolver.Profile profile, String gunId) {
        ProxyItemReader.ProxyState held = ProxyItemReader.readState(player.getInventory().getItemInMainHand());
        AimState state = aiming.get(player.getUniqueId());
        boolean isAiming = held != null && state != null && state.aiming()
                && java.util.Objects.equals(state.instanceId(), held.instanceId());
        if (!isAiming) {
            if (state != null && (!state.aiming() || !java.util.Objects.equals(state.instanceId(), held == null ? null : held.instanceId()))) {
                aiming.remove(player.getUniqueId(), state);
            }
            return selectHipFireInaccuracy(player, profile, gunId);
        }
        return profile.aimInaccuracy;
    }

    /** The CS2 inaccuracy of this shot: stance, movement, jump, landing and the shots before it. */
    private ShotPatternGenerator.Result cs2Pattern(Player player, Cs2WeaponDefinition cs2, boolean secondary,
                                                   ProxyItemReader.ProxyState gun, String gunId,
                                                   BallisticSessionStore.Shot shot, long shotTimeNanos,
                                                   boolean recoilInAim) {
        Cs2Accuracy.Motion motion = plugin.getMovementTracker() == null
                ? Cs2Accuracy.Motion.still(player.isSneaking())
                : plugin.getMovementTracker().motion(player, !plugin.getCombatGate().isManaged(player)
                        ? WeaponMoveSpeed.survivalRunBlocksPerTick(cs2.maxSpeedCs(secondary), "rifle".equalsIgnoreCase(cs2.category))
                        : WeaponMoveSpeed.runBlocksPerTick(
                        cs2.maxSpeedCs(secondary), plugin.getCombatGate().runSpeedShare(player)),
                plugin.walkState() != null && plugin.walkState().isWalking(player.getUniqueId()));
        double firePenalty = ballisticSessions.chargeFirePenalty(player.getUniqueId(), gun.instanceId(), gunId,
                shotTimeNanos, cs2.fire(secondary), shots -> cs2.recoverySeconds(motion.crouching(), shots));
        return ShotPatternGenerator.generateCs2(gunId, Math.min(cs2.pellets, MAX_AUTHORITY_PELLETS),
                Cs2Accuracy.inaccuracy(cs2, secondary, motion, firePenalty), cs2.spread(secondary), shot, recoilInAim);
    }

    /**
     * Whether this client plays matches with the CS2 recoil and bursts. Older ones turn the player's view
     * with the recoil of the gun pack, so their bullets must not get the pattern on top, and send one
     * packet for a whole burst.
     */
    public static boolean isMatchClient(Player player) {
        // The kill feed is older than the recoil: a client of the time between waits for a packet nobody sends any more.
        return TaczMux.channelsOf(player).contains(TaczChannels.S2C_CSGO_MATCH_DETAILS);
    }

    private Double hipFireConeOverride(Player player, GunDamageResolver.Profile profile,
                                       String gunId, int pellets) {
        ShotPatternGenerator.WeaponClass weaponClass = ShotPatternGenerator.inferWeaponClass(gunId, pellets);
        double movementScale = packMovementScale(player);
        if (isAiming(player)) {
            if (weaponClass != ShotPatternGenerator.WeaponClass.SNIPER
                    || movementScale <= STILL_MOVEMENT_SCALE) return null;
            double standCone = ShotPatternGenerator.normalizedConeDegrees(0.0, weaponClass, 1);
            return standCone + SNIPER_ADS_MOVE_CONE * movementScale;
        }
        if (weaponClass == ShotPatternGenerator.WeaponClass.SNIPER
                || weaponClass == ShotPatternGenerator.WeaponClass.SHOTGUN) {
            return null;
        }
        double cone = ShotPatternGenerator.normalizedConeDegrees(
                selectedInaccuracy(player, profile, gunId), weaponClass, pellets);
        return movementScale <= STILL_MOVEMENT_SCALE ? cone
                : ShotPatternGenerator.applyHipFireFloor(cone, weaponClass);
    }

    private double selectHipFireInaccuracy(Player player, GunDamageResolver.Profile profile, String gunId) {
        Vector velocity = player.getVelocity();
        double speed = Math.hypot(velocity.getX(), velocity.getZ());
        double[] window = recentHorizontalSpeed.computeIfAbsent(player.getUniqueId(), ignored -> new double[3]);
        window[2] = window[1];
        window[1] = window[0];
        window[0] = speed;
        double peak = HipFireInaccuracy.peak(window);

        boolean sniper = cn.yaoguang.taczbridge.ballistics.ShotPatternGenerator
                .inferWeaponClass(gunId, profile.pellets)
                == cn.yaoguang.taczbridge.ballistics.ShotPatternGenerator.WeaponClass.SNIPER;
        if (sniper) {
            return Math.max(profile.standInaccuracy, profile.aimInaccuracy * 20.0 + 0.5) + 0.25;
        }
        if (player.isGliding() || player.isSwimming()) return profile.lieInaccuracy + 0.05;
        if (player.isSneaking()) return profile.sneakInaccuracy + 0.05;
        return HipFireInaccuracy.lerp(profile.standInaccuracy, profile.moveInaccuracy, peak) + 0.05;
    }

    /** Movement share for guns that only have the data of their pack. */
    private double packMovementScale(Player player) {
        var tracker = plugin.getMovementTracker();
        if (tracker != null ? !tracker.onGround(player) : !player.isOnGround()) return 1.0;
        double speed = tracker != null ? tracker.horizontalSpeed(player) : 0.0;
        return Cs2Accuracy.movementScale(speed / Cs2Accuracy.maxSpeedBlocksPerTick(215.0), false);
    }

    /** Aim flag from the client packet only. Does not read the held item. */
    public boolean hasAimSignal(Player player) {
        if (player == null) return false;
        AimState state = aiming.get(player.getUniqueId());
        return state != null && state.aiming();
    }

    public boolean isAiming(Player player) {
        if (player == null) return false;
        ProxyItemReader.ProxyState held = ProxyItemReader.readState(player.getInventory().getItemInMainHand());
        AimState state = aiming.get(player.getUniqueId());
        return held != null && state != null && state.aiming()
                && java.util.Objects.equals(state.instanceId(), held.instanceId());
    }

    /**
     * CS2 "scoped": aiming through a scope that is actually installed on the held gun.
     * A sniper without a scope can still raise the gun, but gets no scoped accuracy or
     * scoped movement speed.
     */
    public boolean isScoped(Player player) {
        if (!isAiming(player)) return false;
        return hasScope(ProxyItemReader.readState(player.getInventory().getItemInMainHand()));
    }

    private static boolean hasScope(ProxyItemReader.ProxyState state) {
        if (state == null) return false;
        ProxyItemReader.AttachmentState scope = state.attachment(AttachmentMetadataStore.Type.SCOPE);
        return scope != null && scope.id() != null && !scope.id().isBlank();
    }

    /**
     * CS2 schema (damage, spread, cycle time, range) is arena-only.
     * Survival players keep the pre-CS2 YAML profile so CS2 numbers cannot leak off-arena.
     */
    private Cs2WeaponDefinition cs2For(Player player, String gunId) {
        if (player == null || !plugin.getCombatGate().isManaged(player)) {
            return null;
        }
        return plugin.getCs2Weapons().resolveGun(gunId);
    }

    public boolean isSecondaryFireMode(Player player, Cs2WeaponDefinition definition) {
        if (definition == null || player == null) return false;
        if (definition.usesSecondaryWhenScoped()) return isScoped(player);
        if (definition.burstShots > 0) {
            ProxyItemReader.ProxyState held = ProxyItemReader.readState(player.getInventory().getItemInMainHand());
            return held != null && "BURST".equals(held.fireMode());
        }
        return definition.usesSecondaryWhenSilenced() && Silencer.on(definition, ProxyItemReader.readState(player.getInventory().getItemInMainHand()));
    }

    private static int hitZoneRank(GunDamageResolver.HitZone zone) {
        if (zone == null) return -1;
        return switch (zone) {
            case HEAD -> 3;
            case STOMACH -> 2;
            case CHEST -> 1;
            case LIMB -> 0;
        };
    }

    public void cancelReload(UUID playerId) {
        nextReloadEpoch(playerId);
        ReloadSession removed = reloadSessions.remove(playerId);
        Player player = plugin.getServer().getPlayer(playerId);
        // A gun keeps the time of its next shot, however often it is put away and drawn again.
        ballisticSessions.putAway(playerId);
        if (removed != null) {
            // Called from item-held/drop listeners; broadcast on the player's own region thread.
            if (player != null) {
                player.getScheduler().run(plugin, task -> broadcastReloadEnd(player, removed,
                        ActionTimeline.EndReason.ABORTED), null);
            }
        }
    }

    /** Nobody goes on hearing the reload or the bolt of a player who has died or left. Before {@link #clearPlayerState}, on the player's own thread. */
    public void silenceHands(Player player) {
        ReloadSession session = reloadSessions.get(player.getUniqueId());
        var held = session == null ? ProxyItemReader.readState(player.getInventory().getItemInMainHand()) : null;
        String gun = session != null ? session.gunId() : held == null ? null : held.gunId();
        if (gun != null) sendHands(player, gun, null, HandSound.STOP);
    }

    public void clearPlayerState(UUID playerId) {
        reloadEpochs.remove(playerId);
        reloadSessions.remove(playerId);
        knifeRate.clear(playerId);
        throwableCooldownUntil.remove(playerId);
        gunMeleeCooldownUntil.remove(playerId);
        aiming.remove(playerId);
        aimTimeline.remove(playerId);
        pinTimeline.remove(playerId);
        shotSequence.remove(playerId);
        boltInProgress.remove(playerId);
        deploying.remove(playerId);
        CsgoKevlar.forget(playerId);
        silencing.remove(playerId);
        lastLaserColor.remove(playerId);
        defuseLeft.remove(playerId);
        blindUntil.remove(playerId);
        recoils.remove(playerId);
        shotClocks.remove(playerId);
        shotAims.remove(playerId);
        hands.remove(playerId);
        aimWitnesses.remove(playerId);
        recentHorizontalSpeed.remove(playerId);
        ballisticSessions.removePlayer(playerId);
        warnedNoArena.remove(playerId);
        if (craftHandler instanceof WorkbenchCraftHandler crafting) crafting.forget(playerId);
        plugin.getSmokeVolumes().clearPlayer(playerId);
        if (plugin.getGsitHook() != null) plugin.getGsitHook().forget(playerId);
    }

    private record ReloadSession(String instanceId, String gunId, int preferredSlot,
                                 long generation, int baseCapacity, boolean shellReload,
                                 long shellMillis, Cs2WeaponDefinition cs2,
                                 long timelineSequence, long startedAtMs) {}

    private record AimState(boolean aiming, String instanceId, long updatedAtMs) {}

    /** A gun that is still being drawn. */
    private record Deploy(String item, long readyNanos) {}

    private record ThrowableCool(String throwableId, long untilMs) {}

    private int findThrowableSlot(Player player, String throwableId) {
        if (player == null || throwableId == null || throwableId.isBlank()) return -1;
        var inventory = player.getInventory();
        int held = inventory.getHeldItemSlot();
        ItemStack main = inventory.getItemInMainHand();
        if (ThrowableThrowPolicy.heldMatches(throwableId, ProxyItemReader.readThrowableId(main),
                main == null ? 0 : main.getAmount())) {
            return held;
        }
        ItemStack[] contents = inventory.getContents();
        if (contents == null) return -1;
        for (int i = 0; i < contents.length; i++) {
            ItemStack stack = contents[i];
            if (stack == null || stack.getAmount() <= 0) continue;
            if (throwableId.equals(ProxyItemReader.readThrowableId(stack))) return i;
        }
        return -1;
    }

    /** One pellet of a gun without attachments, as in the shot loop; for the limit on what attachments may add. */
    private double bareDamage(String gunId, FireModes.Mode mode, Cs2WeaponDefinition cs2, double distance, GunDamageResolver.HitZone zone, int pellets) {
        if (cs2 != null) {
            return Cs2DamagePipeline.toMinecraft20Hp(Cs2DamagePipeline.rangeDamage(cs2, distance)) * Cs2DamagePipeline.hitboxMultiplier(cs2, zone);
        }
        GunDamageResolver resolver = plugin.getDamageResolver();
        GunDamageResolver.Profile bare = resolver.get(gunId).inMode(mode);
        double whole = resolver.normalizeDamage(bare.damageAtDistance(distance));
        if (isMachineGun(gunId)) whole = Math.max(0.0, whole - 0.5);
        double point = resolver.zoneMultiplier(bare, zone);
        if (pellets >= SHOTGUN_MIN_PELLETS && zone == GunDamageResolver.HitZone.HEAD) point = Math.min(point, SHOTGUN_HEAD_MULT_CAP);
        return whole / pellets * point;
    }

    private static final class HitAggregate {
        double rawDamage;
        /** What the explosion of the same round adds, outside of matches only. */
        double blast;
        /** The same hits without attachments; only outside of matches. */
        double bareDamage;
        double damage;
        double armorIgnore;
        double feedbackMultiplier;
        double hitDistance = Double.POSITIVE_INFINITY;
        double rawCs;
        double rangeModifier;
        String mappedWeaponId;
        boolean headShot;
        boolean limbShot;
        boolean throughWall;
        /** A sniper rifle fired without looking through its scope. */
        boolean noScope;
        boolean execute;
        /** Incendiary ammo mod: a hit that deals damage also sets the target on fire. */
        boolean ignite;
        int pellets;
        int shieldHits;
        GunDamageResolver.HitZone zone;
        Map<String, Integer> enchantments = Map.of();
        /** Every CS2 bullet or pellet on its own: armour and rounding work per pellet. */
        final List<Cs2BulletTrace.Hit> bullets = new ArrayList<>();

        void addCs2(Cs2WeaponDefinition cs2, Cs2BulletTrace.Hit hit) {
            bullets.add(hit);
            rawDamage += hit.damage();
            rawCs = rawDamage;
            headShot |= hit.zone() == GunDamageResolver.HitZone.HEAD;
            limbShot |= hit.zone() == GunDamageResolver.HitZone.LIMB;
            if (hitZoneRank(hit.zone()) >= hitZoneRank(zone)) zone = hit.zone();
            feedbackMultiplier = Math.max(feedbackMultiplier, Cs2DamagePipeline.hitboxMultiplier(cs2, hit.zone()));
            hitDistance = Math.min(hitDistance, hit.distance());
            mappedWeaponId = cs2.id;
            rangeModifier = cs2.rangeModifier;
            throughWall |= hit.throughWall();
            pellets++;
        }

        int enchantmentLevel(String key) {
            return enchantments.getOrDefault(key, 0);
        }
    }

    // ── Packet builders ───────────────────────────────────────────────────────

    /**
     * Builds a payload containing a VarInt entity ID followed by a single
     * empty (air) ItemStack.
     *
     * <p>Used for: {@code s2c_gun_reload}, {@code s2c_gun_melee},
     * {@code s2c_gunfire_select}.
     *
     * <p>Empty ItemStack encoding: single byte {@code 0x00}
     * ({@code ItemStack.OPTIONAL_STREAM_CODEC} with present=false).
     */
    private static byte[] buildEntityItemPacket(int entityId) {
        ByteBuf buf = Unpooled.buffer(6);
        try {
            writeVarInt(buf, entityId);
            buf.writeByte(0); // empty ItemStack — OPTIONAL_STREAM_CODEC present=false
            byte[] out = new byte[buf.readableBytes()];
            buf.readBytes(out);
            return out;
        } finally {
            buf.release();
        }
    }

    /**
     * Builds a payload containing a VarInt entity ID followed by two
     * empty (air) ItemStacks.
     *
     * <p>Used for: {@code s2c_gundraw} (previousGun + currentGun fields).
     */
    private static byte[] buildEntityDualItemPacket(int entityId) {
        ByteBuf buf = Unpooled.buffer(7);
        try {
            writeVarInt(buf, entityId);
            buf.writeByte(0); // previousGunItem — empty ItemStack
            buf.writeByte(0); // currentGunItem  — empty ItemStack
            byte[] out = new byte[buf.readableBytes()];
            buf.readBytes(out);
            return out;
        } finally {
            buf.release();
        }
    }


    private static byte[] buildBlockImpactsPacket(int sequence, String gunId, List<BlockImpact> impacts) {
        if (impacts.isEmpty() || impacts.size() > MAX_AUTHORITY_PELLETS) return null;
        String encodedGunId = normalizedGunId(gunId);
        byte[] gunIdBytes = encodedGunId.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (gunIdBytes.length > MAX_PROXY_ID_BYTES) return null;

        ByteBuf buf = Unpooled.buffer(8 + gunIdBytes.length + impacts.size() * 37);
        try {
            buf.writeByte(BLOCK_IMPACT_VERSION);
            buf.writeInt(sequence);
            writeString(buf, encodedGunId);
            buf.writeByte(impacts.size());
            for (BlockImpact impact : impacts) {
                buf.writeDouble(impact.x);
                buf.writeDouble(impact.y);
                buf.writeDouble(impact.z);
                buf.writeInt(impact.blockX);
                buf.writeInt(impact.blockY);
                buf.writeInt(impact.blockZ);
                buf.writeByte(impact.face);
            }
            byte[] out = new byte[buf.readableBytes()];
            buf.readBytes(out);
            return out;
        } finally {
            buf.release();
        }
    }

    private static String normalizedGunId(String gunId) {
        if (gunId == null || gunId.isEmpty()) return "tacz:generic_gun";
        int colon = gunId.indexOf(':');
        return colon <= 0 || colon == gunId.length() - 1 ? "tacz:" + gunId : gunId;
    }

    public static byte[] buildGunSoundPacket(int entityId, String gunId, String gunDisplayId,
                                               String soundName, float volume, float pitch, int distance) {
        ByteBuf buf = Unpooled.buffer(96);
        try {
            writeVarInt(buf, entityId);
            writeGunIdentifier(buf, gunId);
            writeGunIdentifier(buf, gunDisplayId == null || gunDisplayId.isBlank() ? gunId : gunDisplayId);
            writeString(buf, soundName);
            buf.writeFloat(volume);
            buf.writeFloat(pitch);
            buf.writeInt(distance);
            byte[] out = new byte[buf.readableBytes()];
            buf.readBytes(out);
            return out;
        } finally {
            buf.release();
        }
    }
    /**
     * Builds a minimal {@code tacz:s2c_gun_shoot} payload.
     *
     * <p>Format: VarInt shooterEntityId, empty ItemStack.
     */
    private static byte[] buildGunShootPacket(int shooterEntityId) {
        ByteBuf buf = Unpooled.buffer(6);
        try {
            writeVarInt(buf, shooterEntityId);
            buf.writeByte(0); // empty ItemStack — Optional<ItemStack> present=false in 1.21.x
            byte[] out = new byte[buf.readableBytes()];
            buf.readBytes(out);
            return out;
        } finally {
            buf.release();
        }
    }

    /**
     * Builds a minimal {@code tacz:s2c_gunhurt} payload.
     *
     * <p>Format: int bulletId, int hurtEntityId, int attackerId,
     *            Identifier gunId, Identifier gunDisplayId,
     *            float amount, boolean isHeadShot, float headshotMultiplier.
     */
    private static byte[] buildGunHurtPacket(int attackerId, int hurtEntityId, int bulletId,
                                              String gunId, double amount, boolean isHeadShot,
                                              float headshotMultiplier) {
        ByteBuf buf = Unpooled.buffer(64);
        try {
            buf.writeInt(bulletId);
            buf.writeInt(hurtEntityId);
            buf.writeInt(attackerId);
            writeGunIdentifier(buf, gunId);                // real GunId (falls back to placeholder)
            writeGunIdentifier(buf, gunId);                // gunDisplayId — same source
            buf.writeFloat((float) amount);
            buf.writeBoolean(isHeadShot);
            buf.writeFloat(headshotMultiplier > 0 ? headshotMultiplier : 1.0f);
            byte[] out = new byte[buf.readableBytes()];
            buf.readBytes(out);
            return out;
        } finally {
            buf.release();
        }
    }

    /**
     * Writes a {@code namespace:path} GunId as a Minecraft Identifier. Falls back to
     * {@code tacz:generic_gun} when the id is null/blank or lacks a namespace.
     */
    private static void writeGunIdentifier(ByteBuf buf, String gunId) {
        if (gunId == null || gunId.isEmpty()) {
            writeIdentifier(buf, "tacz", "generic_gun");
            return;
        }
        int colon = gunId.indexOf(':');
        if (colon <= 0 || colon == gunId.length() - 1) {
            writeIdentifier(buf, "tacz", gunId);
        } else {
            writeIdentifier(buf, gunId.substring(0, colon), gunId.substring(colon + 1));
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    /**
     * Resolves which body zone was hit from the ray-trace impact height, as a
     * fraction of the entity's total height. Thresholds (for a ~1.8m player):
     * <pre>
     *   head    ≥ 0.83   (top ~17%)  → ×4.0
     *   chest   0.60–0.83            → ×1.0  (reference)
     *   stomach 0.45–0.60            → ×1.25
     *   legs    &lt; 0.45              → ×0.75
     * </pre>
     * Falls back to CHEST when the hit position is unknown.
     */
    /** Traces one pellet once per segment and preserves the final blocking hit. */
    private static BlockTrace traceBlockingBlock(World world, Location eyeLoc, Vector dir, double maxRange, Barriers barriers) {
        double travelled = 0.0;
        Location from = eyeLoc.clone();
        for (int i = 0; i < 32 && travelled < maxRange; i++) {
            double remaining = maxRange - travelled;
            RayTraceResult hit = barriers.trace(world, from, dir, remaining);
            if (hit == null || hit.getHitBlock() == null || hit.getHitPosition() == null) {
                return new BlockTrace(maxRange, null);
            }
            var block = hit.getHitBlock();
            double segDist = from.toVector().distance(hit.getHitPosition());
            if (!isPenetrable(block.getType())) {
                double distance = Math.min(maxRange, travelled + segDist);
                BlockFace face = hit.getHitBlockFace();
                int faceId = directionId(face);
                BlockImpact impact = faceId < 0 ? null : new BlockImpact(
                        hit.getHitPosition().getX(), hit.getHitPosition().getY(), hit.getHitPosition().getZ(),
                        block.getX(), block.getY(), block.getZ(), faceId);
                return new BlockTrace(distance, impact);
            }
            travelled += segDist + 0.05;
            from = hit.getHitPosition().toLocation(world).add(dir.clone().multiply(0.05));
        }
        return new BlockTrace(maxRange, null);
    }

    private static int directionId(BlockFace face) {
        if (face == null) return -1;
        return switch (face) {
            case DOWN -> 0;
            case UP -> 1;
            case NORTH -> 2;
            case SOUTH -> 3;
            case WEST -> 4;
            case EAST -> 5;
            default -> -1;
        };
    }

    private void sendBallisticTrail(Player player, Location start, Location end, boolean rocket,
                                     String gunId, String gunDisplayId, String ammoId, Vector initialVelocity,
                                     double projectileGravity, double projectileFriction,
                                     Integer durationOverride) {
        World world = start.getWorld();
        if (world == null || end.getWorld() != world) return;
        double distance = start.distance(end);
        if (!Double.isFinite(distance) || distance <= 0.1
                || !isFinite(initialVelocity) || initialVelocity.lengthSquared() < 1.0e-8) return;
        float speed = (float) Math.max(0.01, initialVelocity.length());
        int duration = durationOverride == null
                ? Math.max(1, Math.min(600, (int) Math.ceil(distance / speed)))
                : Math.max(1, Math.min(600, durationOverride));
        ByteBuf buf = Unpooled.buffer(128);
        try {
            buf.writeByte(6);
            buf.writeDouble(start.getX());
            buf.writeDouble(start.getY());
            buf.writeDouble(start.getZ());
            buf.writeDouble(end.getX());
            buf.writeDouble(end.getY());
            buf.writeDouble(end.getZ());
            buf.writeFloat(speed);
            buf.writeShort(duration);
            writeString(buf, normalizedGunId(gunId));
            writeString(buf, normalizedGunId(gunDisplayId == null ? gunId : gunDisplayId));
            writeString(buf, normalizedGunId(ammoId));
            buf.writeDouble(initialVelocity.getX());
            buf.writeDouble(initialVelocity.getY());
            buf.writeDouble(initialVelocity.getZ());
            buf.writeInt(player.getEntityId());
            buf.writeBoolean(rocket);
            buf.writeFloat((float) projectileGravity);
            buf.writeFloat((float) projectileFriction);
            byte[] packet = new byte[buf.readableBytes()];
            buf.readBytes(packet);
            long sent = ballisticTrailSent.incrementAndGet();
            if (plugin.isDebug() && shouldLogBallisticTrail()) {
                plugin.getLogger().info("[TaczBridge][Ballistic][server-sent] total=" + sent
                        + " player=" + player.getName()
                        + " v=6 S=" + formatLocation(start) + " E=" + formatLocation(end)
                        + " v0=" + formatVector(initialVelocity)
                        + " distance=" + String.format(java.util.Locale.ROOT, "%.2f", distance)
                        + " speed=" + speed + " duration=" + duration
                        + " gun=" + gunId + " ammo=" + ammoId + " rocket=" + rocket);
            }
            TaczMux.send(plugin, player, TaczChannels.S2C_BRIDGE_BALLISTIC_TRAIL, packet);
            Collection<Entity> nearby = world.getNearbyEntities(start, DEFAULT_GUN_BROADCAST_RANGE,
                    DEFAULT_GUN_BROADCAST_RANGE, DEFAULT_GUN_BROADCAST_RANGE,
                    entity -> entity instanceof Player && entity != player);
            for (Entity entity : nearby) {
                TaczMux.send(plugin, (Player) entity, TaczChannels.S2C_BRIDGE_BALLISTIC_TRAIL, packet);
            }
        } finally {
            buf.release();
        }
    }

    private boolean shouldLogBallisticTrail() {
        long now = System.currentTimeMillis();
        long previous = ballisticTrailLastLog.get();
        return now - previous >= 3000L && ballisticTrailLastLog.compareAndSet(previous, now);
    }

    private static String formatLocation(Location location) {
        return String.format(java.util.Locale.ROOT, "(%.2f,%.2f,%.2f)",
                location.getX(), location.getY(), location.getZ());
    }

    private static String formatVector(Vector vector) {
        return String.format(java.util.Locale.ROOT, "(%.3f,%.3f,%.3f)",
                vector.getX(), vector.getY(), vector.getZ());
    }

    private static boolean isFinite(Vector vector) {
        return vector != null && Double.isFinite(vector.getX())
                && Double.isFinite(vector.getY()) && Double.isFinite(vector.getZ());
    }
    private void broadcastThrowableState(Player owner, String throwableId, int entityId,
                                          Location position, Vector velocity, boolean alive) {
        World world = position.getWorld();
        if (world == null) return;
        ByteBuf buf = Unpooled.buffer(80);
        try {
            writeVarInt(buf, entityId);
            writeThrowableIdentifier(buf, throwableId);
            buf.writeDouble(position.getX()); buf.writeDouble(position.getY()); buf.writeDouble(position.getZ());
            buf.writeDouble(velocity.getX()); buf.writeDouble(velocity.getY()); buf.writeDouble(velocity.getZ());
            buf.writeBoolean(alive);
            byte[] packet = new byte[buf.readableBytes()];
            buf.readBytes(packet);
            if (ThrowableThrowPolicy.showsThrower(alive, owner.getWorld().equals(world))) {
                TaczMux.send(plugin, owner, TaczChannels.S2C_BRIDGE_THROWABLE_STATE, packet);
            }
            for (Entity entity : world.getNearbyEntities(position, DEFAULT_GUN_BROADCAST_RANGE,
                    DEFAULT_GUN_BROADCAST_RANGE, DEFAULT_GUN_BROADCAST_RANGE,
                    // Not filtered by the thrower: a grenade coming over a wall is seen, its owner is not.
                    candidate -> candidate instanceof Player && candidate != owner)) {
                TaczMux.send(plugin, (Player) entity, TaczChannels.S2C_BRIDGE_THROWABLE_STATE, packet);
            }
        } finally {
            buf.release();
        }
    }

    private static void writeThrowableIdentifier(ByteBuf buf, String id) {
        int colon = id.indexOf(':');
        writeIdentifier(buf, colon > 0 ? id.substring(0, colon) : "lrtactical",
                colon > 0 ? id.substring(colon + 1) : id);
    }
    private Vector bounceVelocity(Vector velocity, BlockFace face, float bounceFactor) {
        double factor = Math.max(0.0, Math.min(1.0, bounceFactor));
        if (face == null) return velocity.multiply(-factor * 0.5);
        Vector normal = face.getDirection().clone().normalize();
        double normalSpeed = velocity.dot(normal);
        if (normalSpeed >= 0.0) return velocity;
        Vector reflected = velocity.clone().subtract(normal.multiply(2.0 * normalSpeed));
        if (face == BlockFace.UP || face == BlockFace.DOWN) {
            reflected.setY(reflected.getY() * 0.45);
        }
        return reflected.multiply(factor);
    }

    public static boolean isMachineGun(String gunId) {
        if (gunId == null) return false;
        String id = gunId.toLowerCase(java.util.Locale.ROOT);
        return id.endsWith(":m249") || id.endsWith(":minigun") || id.endsWith(":rpk")
                || id.endsWith(":mg42") || id.endsWith(":m60") || id.endsWith(":negev")
                || id.contains("/machinegun") || id.contains("_lmg") || id.contains(":lmg_");
    }

    private static void spawnTracer(Player player, Location start, Location end, boolean rocket) {
        World world = start.getWorld();
        if (world == null || end.getWorld() != world) return;
        Vector delta = end.toVector().subtract(start.toVector());
        double length = delta.length();
        if (length <= 0.1) return;
        Vector step = delta.normalize();
        Particle particle = rocket ? Particle.FLAME : Particle.END_ROD;
        int count = Math.min(48, Math.max(4, (int) (length * (rocket ? 0.7 : 0.35))));
        for (int i = 1; i <= count; i++) {
            Location point = start.clone().add(delta.clone().multiply(i / (double) count));
            world.spawnParticle(particle, point, 1, 0, 0, 0, rocket ? 0.02 : 0.0);
        }
    }
    private record BallisticTrail(Location end, Vector initialVelocity) {}

    private void scheduleRocketExplosion(Player shooter, Location impact, double damage,
                                          double radius, int delayTicks) {
        scheduleExplosion(shooter, impact, damage, radius, delayTicks, java.util.Set.of(), Particle.EXPLOSION_EMITTER);
    }

    /** @param struck hit by the round itself: the blast is already in that damage */
    private void scheduleExplosion(Player shooter, Location impact, double damage, double radius, int delayTicks,
                                   java.util.Set<UUID> struck, Particle particle) {
        boolean rocket = particle == Particle.EXPLOSION_EMITTER;
        World world = impact.getWorld();
        if (world == null) return;
        plugin.getServer().getRegionScheduler().runDelayed(plugin, world,
                impact.getBlockX() >> 4, impact.getBlockZ() >> 4, task -> {
                    Location center = impact.clone();
                    world.createExplosion(center, 0.0f, false, true);
                    if (!rocket && !shooter.isOnline()) return;
                    world.spawnParticle(particle, center, 1);
                    for (Entity entity : world.getNearbyEntities(center, radius, radius, radius)) {
                        if (!(entity instanceof LivingEntity target) || struck.contains(target.getUniqueId())) continue;
                        // Bullets leave armour stands alone, and so do explosive ones.
                        if (!rocket && target instanceof org.bukkit.entity.ArmorStand) continue;
                        double distance = target.getLocation().distance(center);
                        if (distance > radius) continue;
                        RayTraceResult sight = world.rayTraceBlocks(center, target.getEyeLocation().toVector().subtract(center.toVector()).normalize(), radius,
                                org.bukkit.FluidCollisionMode.NEVER, true);
                        if (sight != null && sight.getHitPosition() != null
                                && sight.getHitPosition().distanceSquared(center.toVector()) < target.getEyeLocation().distanceSquared(center)) continue;
                        double amount = damage * Math.max(0.0, 1.0 - distance / radius);
                        // An explosive round takes no more from a creature than from a player, for whom the listener sees to it.
                        if (!rocket && !(target instanceof Player) && plugin.getGunBalance().otherWeapons()) {
                            amount = plugin.getGunBalance().other(amount, cn.yaoguang.taczbridge.damage.FirearmProtection.Worn.NOTHING);
                        }
                        if (amount <= 0.0) continue;
                        if (!allowsPvpDamage(shooter, target, CombatGate.DamageKind.EXPLOSION)) continue;
                        // A hit a moment ago must not swallow the blast. Matches keep their old way.
                        if (!plugin.getCombatGate().isManaged(target instanceof Player victim ? victim : shooter)) {
                            target.setNoDamageTicks(0);
                        }
                        cn.yaoguang.taczbridge.listener.FirearmDamageListener.begin();
                        try { target.damage(amount, shooter); }
                        finally { cn.yaoguang.taczbridge.listener.FirearmDamageListener.end(); }
                    }
                }, Math.max(1, delayTicks));
    }

    private record BlockTrace(double range, BlockImpact impact) {}

    private record BlockImpact(double x, double y, double z,
                               int blockX, int blockY, int blockZ, int face) {}

    /**
     * 问题3：判断方块是否"可被子弹穿透"。仅树叶与玻璃类（含玻璃板）可穿透，
     * 其余实体方块一律阻挡。空气 / 不阻挡移动的植被等也视为可穿透（不算墙）。
     */
    private static boolean isPenetrable(org.bukkit.Material type) {
        if (type.isAir()) return true;
        // 不阻挡移动的方块（草、花、火把、按钮等）本就不算墙
        if (!type.isSolid()) return true;
        String name = type.name();
        if (name.endsWith("_LEAVES")) return true;                 // 各种树叶
        if (name.contains("GLASS")) return true;                    // 玻璃块 / 玻璃板 / 染色玻璃
        return false;
    }

    static boolean isFrontal(Vector targetFacing, Vector incomingDirection, double frontHalfAngle) {
        Vector horizontalFacing = targetFacing.clone().setY(0.0);
        Vector towardShooter = incomingDirection.clone().multiply(-1.0).setY(0.0);
        if (horizontalFacing.lengthSquared() < 1.0E-8 || towardShooter.lengthSquared() < 1.0E-8) return false;
        double threshold = Math.cos(Math.toRadians(Math.max(0.0, Math.min(180.0, frontHalfAngle))));
        return horizontalFacing.normalize().dot(towardShooter.normalize()) >= threshold;
    }

    private static boolean isFrontShieldBlock(Player target, Vector incomingDirection, double frontHalfAngle) {
        GameMode mode = target.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR || !target.isBlocking()) return false;
        ItemStack active = target.getActiveItem();
        if (active == null || active.getType() != Material.SHIELD) return false;
        return isFrontal(target.getEyeLocation().getDirection(), incomingDirection, frontHalfAngle);
    }

    private void dispatchGunHit(Player shooter, LivingEntity target, String gunId,
                                GunDamageResolver.Profile profile, HitAggregate hit) {
        if (shooter == null || target == null) return;
        Runnable apply = () -> {
            if (!shooter.isOnline()) return;
            applyGunHit(shooter, target, gunId, profile, hit);
        };
        try {
            target.getScheduler().run(plugin, task -> apply.run(), () -> {
                if (!(target instanceof Player) && target.isValid() && !target.isDead()) apply.run();
            });
        } catch (RuntimeException ignored) {
            apply.run();
        }
    }

    static boolean cannotAttack(Player player) {
        return player.getGameMode() == GameMode.SPECTATOR
                || player.isDead()
                || player.getHealth() <= 0.0f;
    }

    static boolean isShootableTarget(Entity candidate, Player shooter) {
        if (candidate == null || candidate == shooter) return false;
        if (!(candidate instanceof LivingEntity living)) return false;
        if (living instanceof ArmorStand) return false;
        if (!living.isValid() || living.isDead()) return false;
        if (living instanceof Player victim) {
            GameMode mode = victim.getGameMode();
            return mode != GameMode.SPECTATOR && mode != GameMode.CREATIVE;
        }
        return true;
    }

    private void applyGunHit(Player shooter, LivingEntity target, String gunId,
                             GunDamageResolver.Profile profile, HitAggregate hit) {
        if (!target.isValid() || target.isDead()) return;
        // Before anything else: a hit that may not hurt must not cost armour either.
        if (!allowsPvpDamage(shooter, target, CombatGate.DamageKind.GUN)) return;
        Cs2WeaponDefinition cs2 = hit.bullets.isEmpty() ? null
                : plugin.getCombatGate().isManaged(shooter) ? plugin.getCs2Weapons().resolveGun(gunId)
                : plugin.getCs2Weapons().outsideMatch(gunId);
        int power = hit.enchantmentLevel("minecraft:power");
        boolean helmet = false;
        boolean vest = false;
        if (hit.execute) {
            hit.damage = target.getHealth() + target.getAbsorptionAmount() + 1.0;
        } else if (!(target instanceof Player)) {
            hit.damage = plugin.getGunBalance().creature(plugin.getCombatGate().isManaged(shooter), gunId, hit.rawDamage,
                    GunBalance.gain(hit.rawDamage, hit.bareDamage), hit.blast, hit.headShot, power, nonPlayerShotDamageCap(gunId, profile));
        } else {
            double cap = plugin.getCombatGate().isManaged(shooter)
                    ? ARENA_PLAYER_SHOT_DAMAGE_CAP : PLAYER_SHOT_DAMAGE_CAP;
            double cappedDamage = Math.min(cap, hit.rawDamage);
            if (cs2 != null) {
                double factor = plugin.getCombatGate().damageMultiplier(
                        shooter, (Player) target, CombatGate.DamageKind.GUN);
                helmet = CsgoKevlar.hasHelmet(target);
                vest = CsgoKevlar.hasVest(target) && !hit.limbShot;
                double armorBefore = CsgoKevlar.armorValue(target);
                Cs2DamagePipeline.ArmorResult result = Cs2DamagePipeline.applyBullets(hit.bullets, factor,
                        CsgoKevlar.hasVest(target), CsgoKevlar.hasHelmet(target), cs2, armorBefore);
                hit.damage = result.healthDamage();
                // The vest wears down with every hit it absorbs and is gone at zero.
                if (result.remainingArmor() < armorBefore) {
                    CsgoKevlar.setArmorValue(target, result.remainingArmor());
                }
            } else if (plugin.getGunBalance().enabled() && !plugin.getCombatGate().isManaged(shooter)
                    && !plugin.getCombatGate().isManaged((Player) target)) {
                // Outside of a match: the gun's factor, then every level of armour, then the cap.
                hit.damage = plugin.getGunBalance().bullet(gunId, hit.rawDamage, GunBalance.gain(hit.rawDamage, hit.bareDamage), hit.blast, hit.headShot, hit.armorIgnore, power,
                        cn.yaoguang.taczbridge.damage.FirearmProtection.Worn.of(target),
                        CsgoKevlar.reduction(target, hit.headShot));
            } else {
                double kevlar = CsgoKevlar.reduction(target, hit.headShot);
                double enchant = playerFirearmProtectionReduction(target);
                double reduction = Math.max(kevlar, enchant) * (1.0 - hit.armorIgnore);
                double powerCancel = Math.min(1.0, Math.max(0, power) * POWER_PROTECTION_CANCEL_PER_LEVEL);
                hit.damage = Math.max(0.0, cappedDamage * (1.0 - reduction * (1.0 - powerCancel)));
            }
        }

        boolean bypassShield = false;
        if (target instanceof Player targetPlayer && hit.shieldHits > 0) {
            int durability = profile.shieldDurabilityDamage * hit.shieldHits;
            damageActiveShield(targetPlayer, durability);
            switch (profile.shieldPolicy) {
                case BLOCK -> hit.damage = 0.0;
                case PENETRATE_HALF -> { hit.damage *= 0.5; bypassShield = true; }
                case EXECUTE -> {
                    // Outside of a match the shield is no help, but no bullet beats the armour behind it either.
                    if (!plugin.getGunBalance().enabled() || plugin.getCombatGate().isManaged(shooter)
                            || plugin.getCombatGate().isManaged(targetPlayer)) {
                        hit.damage = Math.max(hit.damage, targetPlayer.getHealth() + targetPlayer.getAbsorptionAmount() + 1.0);
                    }
                    bypassShield = true;
                }
                case NORMAL -> { }
            }
        }

        if (hit.damage > 0.0) {
            target.setNoDamageTicks(0);
            if (target instanceof Player victim) {
                UUID by = shooter.getUniqueId();
                plugin.getCombatGate().noteHit(shooter, victim, new CombatGate.HitInfo(gunId, gunId,
                        plugin.getGunRegistry().getDisplayName(gunId), hit.headShot, hit.throughWall,
                        plugin.getSmokeVolumes().smokeBetween(by, victim.getUniqueId()), hit.noScope,
                        blindUntil.getOrDefault(by, 0L) > System.currentTimeMillis()));
                tellHit(victim, shooter, HitNews.sound(hit.headShot, helmet, vest), shooter.getLocation(), hit.damage);
            }
            boolean landed;
            cn.yaoguang.taczbridge.listener.FirearmDamageListener.begin(bypassShield, hit.execute);
            try { target.damage(hit.damage, shooter); }
            finally { landed = cn.yaoguang.taczbridge.listener.FirearmDamageListener.end(); }
            if (cs2 != null && target instanceof Player victim && !victim.isDead()) {
                hitSlowdown.hit(victim, HitSlowdown.ofGun(cs2.flinchLarge));
            }
            if (hit.ignite && target.isValid() && !target.isDead()) {
                if (plugin.getCombatGate().isManaged(shooter)) {
                    target.setFireTicks(Math.max(target.getFireTicks(), IGNITE_ENTITY_TICKS));
                } else if (landed) {
                    setOnFire(shooter, target);
                }
            }
        }
        if (plugin.isDebug()) {
            plugin.getLogger().info("[TaczBridge] " + shooter.getName() + " shot " + target.getType()
                    + " with " + gunId + " mapped=" + hit.mappedWeaponId
                    + " dist=" + String.format("%.2f", hit.hitDistance)
                    + " rangeMod=" + String.format("%.3f", hit.rangeModifier)
                    + " rawCs=" + String.format("%.2f", hit.rawCs)
                    + " finalMc=" + String.format("%.2f", hit.damage)
                    + " [pellets=" + hit.pellets + ", shieldHits=" + hit.shieldHits + "]");
        }
        if (shooter.isOnline()) {
            TaczMux.send(plugin, shooter, TaczChannels.S2C_GUN_HURT,
                    buildGunHurtPacket(shooter.getEntityId(), target.getEntityId(), 0, gunId,
                            hit.damage, hit.headShot, (float) hit.feedbackMultiplier));
            // Same body as the hurt packet; the client shows its kill mark from it.
            if (target.isDead()) {
                TaczMux.send(plugin, shooter, TaczChannels.S2C_GUN_KILL,
                        buildGunHurtPacket(shooter.getEntityId(), target.getEntityId(), 0, gunId,
                                hit.damage, hit.headShot, (float) hit.feedbackMultiplier));
            }
        }
    }

    /** Outside of a match other plugins (land protection) have their say about the fire as well. */
    private static void setOnFire(Player shooter, LivingEntity target) {
        var event = new org.bukkit.event.entity.EntityCombustByEntityEvent(shooter, target, IGNITE_ENTITY_TICKS / 20.0f);
        if (!event.callEvent()) return;
        target.setFireTicks(Math.max(target.getFireTicks(), Math.round(event.getDuration() * 20.0f)));
    }

    private static void damageActiveShield(Player target, int amount) {
        if (amount <= 0) return;
        EquipmentSlot slot = target.getActiveItemHand();
        if (slot != EquipmentSlot.HAND && slot != EquipmentSlot.OFF_HAND) return;
        ItemStack shield = slot == EquipmentSlot.HAND
                ? target.getInventory().getItemInMainHand() : target.getInventory().getItemInOffHand();
        if (shield.getType() != Material.SHIELD || !(shield.getItemMeta() instanceof Damageable meta)) return;
        int maxDamage = meta.hasMaxDamage() ? meta.getMaxDamage() : shield.getType().getMaxDurability();
        int nextDamage = meta.getDamage() + amount;
        if (nextDamage < maxDamage) {
            meta.setDamage(nextDamage);
            shield.setItemMeta(meta);
        } else {
            if (slot == EquipmentSlot.HAND) target.getInventory().setItemInMainHand(new ItemStack(Material.AIR));
            else target.getInventory().setItemInOffHand(new ItemStack(Material.AIR));
            target.clearActiveItem();
            target.getWorld().playSound(target.getLocation(), Sound.ITEM_SHIELD_BREAK, 1.0f, 1.0f);
            target.broadcastSlotBreak(slot);
        }
        target.updateInventory();
    }

    private static GunDamageResolver.HitZone resolveHitZone(RayTraceResult result, Location eye, Vector direction) {
        Entity entity = result.getHitEntity();
        if (entity == null || result.getHitPosition() == null) {
            return GunDamageResolver.HitZone.CHEST;
        }
        Location feet = entity.getLocation();
        return cn.yaoguang.taczbridge.damage.HitZones.resolve(
                eye.getX(), eye.getY(), eye.getZ(),
                direction.getX(), direction.getY(), direction.getZ(),
                feet.getX(), feet.getY(), feet.getZ(),
                entity.getHeight(), result.getHitPosition().getY());
    }

    private static double nonPlayerShotDamageCap(String gunId, GunDamageResolver.Profile profile) {
        return isSniperGun(gunId, profile) ? SNIPER_MOB_SHOT_DAMAGE_CAP : MOB_SHOT_DAMAGE_CAP;
    }

    private static boolean isSniperGun(String gunId, GunDamageResolver.Profile profile) {
        return cn.yaoguang.taczbridge.ballistics.ShotPatternGenerator
                .inferWeaponClass(gunId, profile.pellets)
                == cn.yaoguang.taczbridge.ballistics.ShotPatternGenerator.WeaponClass.SNIPER;
    }

    private static double playerFirearmProtectionReduction(LivingEntity target) {
        var equipment = target.getEquipment();
        if (equipment == null) return 0.0;
        boolean hasProtection = false;
        boolean hasProjectileProtection = false;
        for (org.bukkit.inventory.ItemStack armor : List.of(
                equipment.getHelmet(), equipment.getChestplate(),
                equipment.getLeggings(), equipment.getBoots())) {
            hasProtection |= hasEnchantment(armor, "protection");
            hasProjectileProtection |= hasEnchantment(armor, "projectile_protection");
        }
        double reduction = 0.0;
        if (hasProtection) reduction += PROTECTION_REDUCTION;
        if (hasProjectileProtection) reduction += PROJECTILE_PROTECTION_REDUCTION;
        return Math.min(0.95, reduction);
    }

    private static boolean hasEnchantment(org.bukkit.inventory.ItemStack armor, String key) {
        if (armor == null || armor.getType().isAir() || !armor.hasItemMeta()) return false;
        var meta = armor.getItemMeta();
        if (meta == null) return false;
        for (var e : meta.getEnchants().entrySet()) {
            if (key.equals(e.getKey().getKey().getKey()) && e.getValue() > 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * 按客户端投掷实体的阻力、重力和反弹系数估算引爆点。
     * 每 tick 用方块射线截住位移，避免无碰撞积分把手雷算到地下数百格。
     */
    private static Vector simulateThrowableLanding(World world, Location start,
                                                    Vector initialVelocity, int fuse,
                                                    float gravity, float bounceFactor) {
        Vector position = start.toVector();
        Vector velocity = initialVelocity.clone();
        for (int tick = 0; tick < fuse; tick++) {
            double distance = velocity.length();
            if (distance > 1.0E-6) {
                Location from = new Location(world, position.getX(), position.getY(), position.getZ());
                RayTraceResult hit = world.rayTraceBlocks(from, velocity.clone().normalize(), distance,
                        org.bukkit.FluidCollisionMode.NEVER, true);
                if (hit != null && hit.getHitPosition() != null && hit.getHitBlockFace() != null) {
                    position = hit.getHitPosition().clone();
                    switch (hit.getHitBlockFace()) {
                        case EAST, WEST -> velocity = new Vector(
                                -velocity.getX() * bounceFactor / 1.5,
                                velocity.getY() * bounceFactor,
                                velocity.getZ() * bounceFactor);
                        case UP, DOWN -> velocity = new Vector(
                                velocity.getX() * bounceFactor,
                                -velocity.getY() * bounceFactor / 2.5,
                                velocity.getZ() * bounceFactor);
                        case NORTH, SOUTH -> velocity = new Vector(
                                velocity.getX() * bounceFactor,
                                velocity.getY() * bounceFactor,
                                -velocity.getZ() * bounceFactor / 1.5);
                        default -> velocity.multiply(-bounceFactor * 0.5);
                    }
                    position.add(hit.getHitBlockFace().getDirection().multiply(0.01));
                } else {
                    position.add(velocity);
                }
            }
            velocity.setX(velocity.getX() * .99);
            velocity.setZ(velocity.getZ() * .99);
            velocity.setY(velocity.getY() - gravity);
        }
        return position;
    }

    /** 在落点执行投掷物伤害/效果。必须在持有该 chunk 的 region 线程上调用。 */
    private void applyThrowableEffect(World world, double x, double y, double z,
                                      String type, float radius, float damage,
                                      int effectDuration, Player shooter, Barriers barriers, String thrownIn) {
        var center = new Location(world, x, y, z);
        switch (type) {
            case "lrtactical:explode" -> {
                world.createExplosion(center, 0.0f, false, false);
                world.spawnParticle(Particle.EXPLOSION_EMITTER, center, 1);
                world.spawnParticle(Particle.EXPLOSION, center, 24,
                        radius * 0.35, radius * 0.25, radius * 0.35, 0.02);
                world.spawnParticle(Particle.LARGE_SMOKE, center, 36,
                        radius * 0.45, radius * 0.35, radius * 0.45, 0.01);
                world.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 4.0f, 1.0f);
            }
            case "lrtactical:stun" -> {
                world.spawnParticle(Particle.FLASH, center.clone().add(0, 0.8, 0), 1, Color.WHITE);
                world.playSound(center, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 4.0f, 1.35f);
                applyCs2Flash(world, center, barriers.forSight(), shooter, thrownIn);
            }
            case "lrtactical:smoke" -> startSmokeEffect(center, shooter, barriers);
            // Whether its bang hurts is a matter of ff_damage_decoy_explosion, how much is in none of the files: it does not.
            case ThrowableProfileStore.DECOY_TYPE -> {
                world.spawnParticle(Particle.EXPLOSION, center, 1);
                world.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 1.4f);
            }
            default -> { }
        }

        if ("lrtactical:stun".equals(type)) return;

        // Explosive grenades follow the CS2 curve, which reaches further than the pack's radius.
        double reach = "lrtactical:explode".equals(type)
                ? Math.max(radius, Cs2HeGrenade.RADIUS_BLOCKS) : radius;
        if ("lrtactical:explode".equals(type) && plugin.getSmokeVolumes() != null) {
            // CS2: an HE grenade going off in a smoke blows it apart for a moment.
            plugin.getSmokeVolumes().disperse(center, 1.0,
                    (int) Math.round(20.0 * plugin.getConfig().getDouble("smoke.he-disperse-seconds", 1.5)), thrower -> true);
        }
        Location blast = FlashLineOfSight.explosionPoint(center, barriers);
        for (Entity e : world.getNearbyEntities(center, reach, reach, reach)) {
            if (!(e instanceof LivingEntity target)) continue;
            if (target instanceof Player dead && (dead.isDead() || dead.getGameMode() == GameMode.SPECTATOR)) continue;
            boolean arenaVictim = target instanceof Player victim && plugin.getCombatGate().isManaged(victim);
            double dist;
            try {
                // CS measures to the body centre, not the feet.
                dist = e.getLocation().add(0, target.getHeight() / 2.0, 0).distance(center);
            } catch (IllegalArgumentException ex) { continue; }
            if (dist > Cs2HeGrenade.RADIUS_BLOCKS) continue;
            if ("lrtactical:explode".equals(type)) {
                // A wall between the grenade and the target stops the blast.
                if (!FlashLineOfSight.hasLineOfSight(world, blast, target.getEyeLocation(), barriers)
                        && !FlashLineOfSight.hasLineOfSight(world, blast,
                        e.getLocation().add(0, 0.4, 0), barriers)) continue;
                // Same CS2 curve everywhere: on the 100-HP scale in a match, a fifth of it
                // on the 20-HP scale outside one.
                double d = Cs2HeGrenade.damage(dist, false);
                if (!arenaVictim) d *= Cs2DamagePipeline.MINECRAFT_HEALTH_SCALE;
                if (d > 0.01 && (shooter == null
                        || allowsPvpDamage(shooter, target, CombatGate.DamageKind.GRENADE))) {
                    if (shooter != null && target instanceof Player victim) {
                        d *= Math.max(0.0, Math.min(1.0,
                                plugin.getCombatGate().damageMultiplier(
                                        shooter, victim, CombatGate.DamageKind.GRENADE)));
                    }
                    if (arenaVictim) d = Math.floor(CsgoKevlar.absorb(target, d, Cs2HeGrenade.ARMOR_FACTOR));
                    if (d <= 0.01) continue;
                    if (plugin.isDebug()) {
                        plugin.getLogger().info("[TaczBridge] " + (shooter == null ? "?" : shooter.getName())
                                + " grenade hit " + target.getType() + " " + target.getName()
                                + " for " + String.format("%.1f", d) + " dmg dist=" + String.format("%.2f", dist)
                                + " cs2=" + String.format("%.0f", Cs2HeGrenade.damage(dist, false))
                                + (arenaVictim ? " [match]" : " [20hp]"));
                    }
                    target.setNoDamageTicks(0);
                    if (shooter != null && target instanceof Player victim) {
                        plugin.getCombatGate().noteHit(shooter, victim, CombatGate.HitInfo.of("lrtactical:m67", "高爆手雷"));
                    }
                    if (target instanceof Player victim) tellHit(victim, null, HitNews.sound(false, false, CsgoKevlar.hasVest(victim)), blast, d);
                    cn.yaoguang.taczbridge.listener.FirearmDamageListener.begin();
                    try {
                        if (shooter != null) target.damage(d, shooter);
                        else                 target.damage(d);
                    } finally {
                        cn.yaoguang.taczbridge.listener.FirearmDamageListener.end();
                    }
                    if (arenaVictim) slow(target, HitSlowdown.HE_GRENADE);
                }
            }
        }
    }

    /** The match this player is in, or null. */
    private String matchId(Player player) {
        CombatGate.MatchRef match = plugin.getCombatGate().matchOf(player);
        return match == null ? null : match.id();
    }

    /** @param thrownIn the match it was thrown in, or null: it blinds nobody of another one and nobody who only walks by */
    private void applyCs2Flash(World world, Location center, Barriers barriers, Player thrower, String thrownIn) {
        Location flash = FlashLineOfSight.explosionPoint(center, barriers);
        double radius = Cs2Flashbang.MAX_RADIUS;
        for (Entity entity : world.getNearbyEntities(flash, radius, radius, radius)) {
            if (!(entity instanceof Player player)) continue;
            if (player.getGameMode() == GameMode.SPECTATOR || player.isDead() || player.getHealth() <= 0.0) continue;
            if (!java.util.Objects.equals(thrownIn, matchId(player))) continue;
            Location eye = player.getEyeLocation();
            double distance;
            try {
                distance = flash.distance(eye);
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            if (!FlashProximityPolicy.shouldApply(distance, FlashLineOfSight.hasLineOfSight(world, flash, eye, barriers),
                    eye.getX(), eye.getY(), eye.getZ(),
                    flash.getX(), flash.getY(), flash.getZ())) {
                continue;
            }
            Vector look = eye.getDirection();
            double lookDot = FlashProximityPolicy.lookDot(
                    eye.getX(), eye.getY(), eye.getZ(),
                    look.getX(), look.getY(), look.getZ(),
                    flash.getX(), flash.getY(), flash.getZ());
            Cs2Flashbang.Result flashResult = Cs2Flashbang.evaluate(distance, lookDot);
            if (!flashResult.active()) continue;
            // CS2 calls a killer blind while the screen is still mostly white.
            if (flashResult.visual()) {
                double blind = flashResult.holdSeconds() + flashResult.fadeSeconds() * 0.5;
                blindUntil.put(player.getUniqueId(), System.currentTimeMillis() + Math.round(blind * 1000.0));
                if (thrower != null) plugin.getCombatGate().noteFlash(thrower.getUniqueId(), player.getUniqueId(),
                        System.nanoTime() + Math.round(blind * 1.0e9));
            }
            byte[] told = Cs2FlashProtocol.encode(flashResult);
            TaczMux.send(plugin, player, TaczChannels.S2C_CS2_FLASH_V1, told);
            if (flashResult.visual() && plugin.getMates() != null) plugin.getMates().blinded(player.getUniqueId(), told);
        }
    }

    private void startSmokeEffect(Location center, Player thrower, Barriers barriers) {
        // 4 stands for the size of CS2, see SmokeCells.
        double radius = Math.max(2.5, Math.min(plugin.getConfig().getDouble("smoke.radius", 4.0), 13.0));
        int lifetimeTicks = (int) Math.round(20.0 * Math.max(5.0, Math.min(60.0,
                plugin.getConfig().getDouble("smoke.duration-seconds", 18.0))));
        plugin.getSmokeVolumes().start(center, radius, lifetimeTicks, thrower == null ? null : thrower.getUniqueId(),
                thrower == null ? 0 : plugin.getCombatGate().side(thrower), barriers);
    }

    /** Reads a bounded MC-protocol UTF-8 string. */
    private static String readStringStrict(ByteBuf buf, int maxBytes) {
        int len = readVarIntStrict(buf);
        if (len <= 0 || len > maxBytes || !buf.isReadable(len)) {
            throw new IllegalArgumentException("invalid string length");
        }
        byte[] bytes = new byte[len];
        buf.readBytes(bytes);
        String value = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        if (value.getBytes(java.nio.charset.StandardCharsets.UTF_8).length != len) {
            throw new IllegalArgumentException("invalid UTF-8");
        }
        return value;
    }

    private static int readVarIntStrict(ByteBuf buf) {
        int value = 0;
        for (int i = 0; i < 5; i++) {
            if (!buf.isReadable()) throw new IllegalArgumentException("truncated VarInt");
            int b = buf.readUnsignedByte();
            if (i == 4 && (b & 0xF0) != 0) {
                throw new IllegalArgumentException("VarInt exceeds 32 bits");
            }
            value |= (b & 0x7F) << (i * 7);
            if ((b & 0x80) == 0) return value;
        }
        throw new IllegalArgumentException("VarInt too long");
    }

    private static boolean isValidIdentifier(String id) {
        if (id.length() > MAX_PROXY_ID_BYTES) return false;
        return id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+");
    }

    private static boolean isKnownThrowableType(String type) {
        return "lrtactical:explode".equals(type)
                || "lrtactical:smoke".equals(type)
                || "lrtactical:stun".equals(type)
                || ThrowableProfileStore.FIRE.equals(type)
                || ThrowableProfileStore.DECOY_TYPE.equals(type);
    }

    /** Reads a MC-protocol UTF-8 string (VarInt byte-length + raw UTF-8 bytes). */
    static String readString(ByteBuf buf) {
        if (!buf.isReadable()) return "";
        int len = readVarInt(buf);
        if (len <= 0 || !buf.isReadable(len)) return "";
        byte[] bytes = new byte[len];
        buf.readBytes(bytes);
        return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Reads a Minecraft VarInt from the buffer (up to 5 bytes). */
    static int readVarInt(ByteBuf buf) {
        int value = 0;
        int shift = 0;
        byte b;
        do {
            if (!buf.isReadable()) break;
            b = buf.readByte();
            value |= (b & 0x7F) << shift;
            shift += 7;
        } while ((b & 0x80) != 0 && shift < 35);
        return value;
    }

    /** Writes a Minecraft VarInt to the buffer. */
    static void writeVarInt(ByteBuf buf, int value) {
        while ((value & -128) != 0) {
            buf.writeByte(value & 127 | 128);
            value >>>= 7;
        }
        buf.writeByte(value);
    }

    /**
     * Writes a Minecraft Identifier (ResourceLocation) as two length-prefixed UTF-8
     * strings (namespace then path), matching the FriendlyByteBuf encoding in 1.21.x.
     */
    static void writeIdentifier(ByteBuf buf, String namespace, String path) {
        writeString(buf, namespace + ":" + path);
    }

    /** Writes a Minecraft-protocol UTF-8 string (VarInt length + bytes). */
    static void writeString(ByteBuf buf, String value) {
        byte[] bytes = value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        writeVarInt(buf, bytes.length);
        buf.writeBytes(bytes);
    }
}
