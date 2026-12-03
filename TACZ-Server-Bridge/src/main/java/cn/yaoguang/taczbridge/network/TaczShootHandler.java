package cn.yaoguang.taczbridge.network;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.ballistics.BallisticSessionStore;
import cn.yaoguang.taczbridge.ballistics.HipFireInaccuracy;
import cn.yaoguang.taczbridge.ballistics.RocketFlight;
import cn.yaoguang.taczbridge.ballistics.ShotPatternGenerator;
import cn.yaoguang.taczbridge.bomb.DefuseLookPolicy;
import cn.yaoguang.taczbridge.integration.CombatGate;
import cn.yaoguang.taczbridge.integration.TaczCombatAction;
import cn.yaoguang.taczbridge.cs2data.Cs2Accuracy;
import cn.yaoguang.taczbridge.cs2data.Cs2DamagePipeline;
import cn.yaoguang.taczbridge.cs2data.Cs2WeaponDefinition;
import cn.yaoguang.taczbridge.damage.CsgoKevlar;
import cn.yaoguang.taczbridge.damage.KnifeDamage;
import cn.yaoguang.taczbridge.throwables.Cs2HeGrenade;
import cn.yaoguang.taczbridge.damage.GunDamageResolver;
import cn.yaoguang.taczbridge.damage.ZeusDamageRule;
import cn.yaoguang.taczbridge.item.AttachmentEffects;
import cn.yaoguang.taczbridge.item.AttachmentMetadataStore;
import cn.yaoguang.taczbridge.item.GunAmmoStore;
import cn.yaoguang.taczbridge.item.ProxyGunFactory;
import cn.yaoguang.taczbridge.item.ProxyItemReader;
import cn.yaoguang.taczbridge.movement.WalkState;
import cn.yaoguang.taczbridge.objective.C4PlantPlacement;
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
    private static final double DEFAULT_HIT_BOX     = 0.5;    // expansion radius
    private static final double DEFAULT_GUN_BROADCAST_RANGE = 128.0;
    /** 3P gunshot hear radius. 128 made A-site hear house shots as if close. */
    private static final double GUN_SOUND_RANGE = 64.0;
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
    private static final double SNIPER_HIP_RAW = 25.0;
    private static final double SNIPER_HIP_CONE_MIN = 12.0;
    private static final double SNIPER_HIP_CONE_MAX = 20.0;
    private static final double SNIPER_ADS_MOVE_CONE = 7.0;
    private static final double ARENA_SNIPER_ADS_MOVE_CONE = 1.2;
    private static final double STILL_MOVEMENT_SCALE = 0.05;
    private static final double PROTECTION_REDUCTION = 0.20;
    private static final double PROJECTILE_PROTECTION_REDUCTION = 0.50;
    // 射手每级“力量”附魔抵消的护甲/弹射保护减伤比例。达到 10 级时保护近乎失效，
    // 伤害重新顶回上限（=满血）恢复一枪死；armor-ignore 先天削弱保护，再与力量叠乘。
    private static final double POWER_PROTECTION_CANCEL_PER_LEVEL = 0.10;
    private static final int BLOCK_IMPACT_VERSION   = 1;

    private static final double MELEE_RANGE         = 3.5;    // blocks — LR knife reach
    private static final double MELEE_HIT_BOX       = 0.4;    // expansion radius
    /** CS2 stab reach is two thirds of the slash reach (32 vs 48 units). */
    private static final double ARENA_HEAVY_KNIFE_RANGE = MELEE_RANGE * 2.0 / 3.0;
    private static final long   LIGHT_MELEE_COOLDOWN_MS = 500L;
    private static final long   THROWABLE_COOLDOWN_MS   = 2000L;
    private static final int    MAX_LR_PACKET_BYTES     = 512;
    private static final int    MAX_PROXY_ID_BYTES      = 128;
    private static final int    MAX_EFFECT_TYPE_BYTES   = 64;
    private static final double HEAVY_MELEE_DAMAGE  = 18.0;   // 18 health points = 9 hearts

    private final TaczBridgePlugin plugin;
    private volatile PluginMessageListener craftHandler;

    /** 服务端权威换弹会话，绑定玩家和稳定枪实例。 */
    private final Map<UUID, ReloadSession> reloadSessions = new ConcurrentHashMap<>();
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
    private final Map<UUID, PlantedBomb> plantedBombs = new ConcurrentHashMap<>();
    private final Map<UUID, io.papermc.paper.threadedregions.scheduler.ScheduledTask> bombTasks = new ConcurrentHashMap<>();
    private final Map<UUID, io.papermc.paper.threadedregions.scheduler.ScheduledTask> defuseTasks = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> notifiedCtSites = ConcurrentHashMap.newKeySet();
    /** In-flight plant/defuse progress loops (WarZ-style, cancelled on move/item-switch). */
    private final Map<UUID, io.papermc.paper.threadedregions.scheduler.ScheduledTask> plantProgressTasks = new ConcurrentHashMap<>();
    private final Map<UUID, org.bukkit.boss.BossBar> progressBars = new ConcurrentHashMap<>();
    private final Map<UUID, double[]> recentHorizontalSpeed = new ConcurrentHashMap<>();
    private static final long AIM_STATE_TTL_MS = 2_000L;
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
    private final java.util.Set<UUID> warnedNoArena = ConcurrentHashMap.newKeySet();

    public TaczShootHandler(TaczBridgePlugin plugin) {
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
        switch (channel) {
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
            default -> {} // ignore unknown TACZ channels
        }
    }

    // ── Crawl ──────────────────────────────────────────────────────────────────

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
            if (ProxyItemReader.readState(player.getInventory().getItemInMainHand()) == null) return;
            plugin.getGsitHook().setCrawling(player, true);
        }, null);
    }

    private void handleCsgoAction(Player player, byte[] message) {
        final CsgoRequest request;
        try {
            ByteBuf buffer = Unpooled.wrappedBuffer(message);
            request = new CsgoRequest(readString(buffer, 32), readString(buffer, 256), readUuid(buffer));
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
        plugin.getServer().getGlobalRegionScheduler().run(plugin, task -> {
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
        });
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

    private void handleShoot(Player player, byte[] message) {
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
        player.getScheduler().run(plugin, task -> {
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
            String safeFireMode = ammoProfile.sanitizeFireMode(state.fireMode());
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
            if (!plugin.getCombatGate().allows(player, TaczCombatAction.GUN_FIRE, gunId)) {
                logShootReject(player, state, "combat-gate");
                return;
            }
            if (ammoProfile.isManualAction() && !bulletInBarrel) {
                logShootReject(player, state, "manual-empty-chamber");
                return;
            }
            GunDamageResolver resolver = plugin.getDamageResolver();
            Cs2WeaponDefinition cs2 = cs2For(player, gunId);
            // 比赛外的 CS2 枪照样按 CS2 的伤害模型算（距离衰减、部位倍率、穿甲比例），只是把
            // 100 血的数值折算到生存玩家的 20 血。射速、散布、移速在比赛外仍按枪包自己的数据。
            Cs2WeaponDefinition cs2Damage = cs2 != null ? cs2 : plugin.getCs2Weapons().resolveGun(gunId);
            // 配件属性修正（伤害/爆头/穿甲/散布/射速/射程，与 MOD 的 AttachmentCacheProperty 同义）。
            // 比赛里的 CS2 武器用冻结的 CS2 数值，不吃配件修正；消音与弹速是表现层，两边都生效。
            AttachmentEffects effects = attachmentEffects(state);
            GunDamageResolver.Profile profile = cs2 == null
                    ? resolver.get(gunId).withAttachments(effects)
                    : resolver.get(gunId);
            UUID uuid = player.getUniqueId();
            long shotTimeNanos = Math.min(timestamp, Long.MAX_VALUE / 1_000_000L) * 1_000_000L;
            // 客户端按配件修正后的射速开火；服务端限速不跟着改，装了提速配件的枪会被判成超速丢弹。
            long minimumInterval = ammoProfile.minimumShotIntervalMillis(effects.rpm(ammoProfile.rpm()));
            double projectileSpeed = effects.ammoSpeed(ammoProfile.projectileSpeed());
            if (cs2 != null) {
                long cycle = Math.max(1L, cs2.cycleTimeMillis() - 50L);
                minimumInterval = ammoProfile.isManualAction()
                        ? Math.max(cycle, ammoProfile.boltActionMillis())
                        : cycle;
            }
            BallisticSessionStore.Shot authoritativeShot = ballisticSessions.accept(
                    uuid, state.instanceId(), gunId, shotTimeNanos, minimumInterval, receivedNanos);
            if (authoritativeShot == null) {
                logShootReject(player, state, "rate-or-duplicate");
                return;
            }

            int pelletCount = Math.min(cs2Damage != null ? cs2Damage.pellets : profile.pellets, MAX_AUTHORITY_PELLETS);
            boolean secondary = cs2 != null && isSecondaryFireMode(player, cs2);
            double fireSpreadsheet = cs2 == null ? 0.0 : cs2.fire(secondary);
            double movementScale = arenaMovementScale(player, cs2, secondary);
            boolean dampRecoil = cs2 != null && !isSniperStyle(gunId, cs2, pelletCount);
            ShotPatternGenerator.Result pattern = ShotPatternGenerator.generate(
                    gunId, pelletCount, selectedInaccuracy(player, profile, gunId),
                    authoritativeShot, hipFireConeOverride(player, profile, gunId, cs2, pelletCount),
                    fireSpreadsheet, movementScale, dampRecoil);
            if (ShotPatternGenerator.isCfStyle(gunId)) {
                ballisticSessions.updateHorizontalDrift(uuid, state.instanceId(), gunId,
                        ShotPatternGenerator.nextCfDrift(authoritativeShot.horizontalDrift(),
                                authoritativeShot.seed(), authoritativeShot.shotIndex()));
            }
            Location eyeLoc = player.getEyeLocation();
            Vector forward = eyeLoc.getDirection().normalize();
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

            if (!rocket) {
                for (int pellet = 0; pellet < pelletCount; pellet++) {
                ShotPatternGenerator.Offset offset = pattern.pellets()[pellet];
                Vector pelletDirection = forward.clone()
                        .add(right.clone().multiply(offset.x()))
                        .add(up.clone().multiply(offset.y()))
                        .normalize();
                BlockTrace blockTrace = traceBlockingBlock(
                        player.getWorld(), eyeLoc, pelletDirection, gunRange);
                if (blockTrace.range <= 0.0) continue;

                RayTraceResult result = player.getWorld().rayTraceEntities(
                        eyeLoc, pelletDirection, blockTrace.range, DEFAULT_HIT_BOX,
                        candidate -> isShootableTarget(candidate, player));
                LivingEntity target = result != null && result.getHitEntity() instanceof LivingEntity living
                        ? living : null;
                double hitDistance = result == null || result.getHitPosition() == null
                        ? Double.POSITIVE_INFINITY
                        : eyeLoc.toVector().distance(result.getHitPosition());
                Location tracerEnd = blockTrace.impact == null
                        ? eyeLoc.clone().add(pelletDirection.clone().multiply(blockTrace.range))
                        : new Location(player.getWorld(), blockTrace.impact.x(), blockTrace.impact.y(), blockTrace.impact.z());
                Vector pelletInitialVelocity = pelletDirection.clone()
                        .multiply(Math.max(0.1, projectileSpeed));
                ballisticTrails.add(new BallisticTrail(tracerEnd, pelletInitialVelocity));
                if (target == null || hitDistance > blockTrace.range) {
                    if (blockTrace.impact != null) blockImpacts.add(blockTrace.impact);
                    continue;
                }

                GunDamageResolver.HitZone zone = resolveHitZone(result, eyeLoc, pelletDirection);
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
                if (cs2 != null) {
                    shotBudget = Cs2DamagePipeline.rangeDamage(cs2, hitDistance);
                    zoneMult = Cs2DamagePipeline.hitboxMultiplier(cs2, zone);
                } else if (cs2Damage != null) {
                    shotBudget = Cs2DamagePipeline.toMinecraft20Hp(
                            effects.damage(Cs2DamagePipeline.rangeDamage(cs2Damage, hitDistance)));
                    zoneMult = Cs2DamagePipeline.hitboxMultiplier(cs2Damage, zone);
                } else {
                    shotBudget = resolver.normalizeDamage(profile.damageAtDistance(hitDistance));
                    if (plugin.getCombatGate().isManaged(player)) {
                        shotBudget *= 5.0;
                    }
                    zoneMult = resolver.zoneMultiplier(profile, zone);
                }
                if (isMachineGun(gunId) && cs2Damage == null) shotBudget = Math.max(0.0, shotBudget - 0.5);
                // The pellet head cap is a balance rule for pack shotguns; a CS2 shotgun pellet to the head is x4.
                if (cs2Damage == null && pelletCount >= SHOTGUN_MIN_PELLETS && zone == GunDamageResolver.HitZone.HEAD) {
                    zoneMult = Math.min(zoneMult, SHOTGUN_HEAD_MULT_CAP);
                }
                // CS2 damage is per pellet; pack damage is for the whole trigger pull.
                double damage = cs2Damage != null
                        ? shotBudget * zoneMult
                        : shotBudget / pelletCount * zoneMult;
                HitAggregate aggregate = hits.computeIfAbsent(target, ignored -> new HitAggregate());
                aggregate.enchantments = state.enchantments();
                aggregate.rawDamage += damage;
                aggregate.armorIgnore = Math.max(aggregate.armorIgnore, cs2 == null && cs2Damage != null
                        ? Math.min(1.0, effects.armorIgnore(Cs2DamagePipeline.armorFactor(cs2Damage)))
                        : profile.armorIgnore);
                aggregate.ignite |= cs2 == null && effects.igniteEntity();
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
                    aggregate.rawCs = cs2 != null ? aggregate.rawDamage
                            : aggregate.rawDamage / Cs2DamagePipeline.MINECRAFT_HEALTH_SCALE;
                }
                aggregate.pellets++;
                if (target instanceof Player shieldTarget
                        && isFrontShieldBlock(shieldTarget, pelletDirection, profile.frontHalfAngle)) {
                    aggregate.shieldHits++;
                }
                }
            }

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
            int newDurability = state.durability() + 1;
            boolean exhausted = newDurability >= state.maxDurability();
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
            } else if (!rewriteHeldProxy(player, state.withDurability(newDurability), newAmmo, newBullet)) {
                plugin.getLogger().warning("[TaczBridge] rewriteHeldProxy failed after authorized shot gun="
                        + gunId + " player=" + player.getName());
            }
            if (ZeusDamageRule.isZeus(gunId)) {
                player.getInventory().setItemInMainHand(new ItemStack(Material.AIR));
                player.updateInventory();
            }

            for (Map.Entry<LivingEntity, HitAggregate> entry : hits.entrySet()) {
                dispatchGunHit(player, entry.getKey(), gunId, profile, entry.getValue());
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
                                entity -> entity instanceof Player && entity != player
                                        && canSeeShooterVisual((Player) entity, player));
                        for (Entity viewer : impactViewers) {
                            if (impactRecipients.add(viewer.getUniqueId())) {
                                TaczMux.send(plugin, (Player) viewer, TaczChannels.S2C_BRIDGE_BLOCK_IMPACTS, impactPacket);
                            }
                        }
                    }
                }
            }

            Location visualStart = muzzleLoc;
            if (!ballisticTrails.isEmpty()) {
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
            double soundRange = effects.soundDistance(GUN_SOUND_RANGE);
            byte[] soundPacket = buildGunSoundPacket(player.getEntityId(), gunId, state.displayId(),
                    effects.useSilenceSound() ? "silence_3p" : "shoot_3p", 1.0f, 1.0f, (int) Math.ceil(soundRange));
            Collection<Entity> soundNearby = soundRange <= 0.0 ? List.of() : player.getWorld().getNearbyEntities(
                    player.getLocation(), soundRange, soundRange,
                    soundRange,
                    e -> e instanceof Player && e != player);
            for (Entity listener : soundNearby) {
                TaczMux.send(plugin, (Player) listener, TaczChannels.S2C_SOUND, soundPacket);
            }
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
        }, null);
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
        if (plugin.isDebug())
            plugin.getLogger().info("[TaczBridge] " + player.getName() + " TACZ action: draw_gun");

        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            byte[] pkt = buildEntityDualItemPacket(player.getEntityId());
            TaczMux.send(plugin, player, TaczChannels.S2C_GUN_DRAW, pkt);
            // Observers: a weapon switch ends any aim, and a drawn gun gets a DRAW state.
            broadcastAimEnd(player, ActionTimeline.EndReason.CANCELLED);
            if (ProxyItemReader.readState(player.getInventory().getItemInMainHand()) != null) {
                sendTimeline(actionObservers(player), ActionTimeline.start(player.getEntityId(),
                        ActionTimeline.nextSequence(), ActionTimeline.Action.DRAW, 0L, DRAW_ACTION_MS, 0));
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

            GunAmmoStore.Profile profile = plugin.getAmmoStore().get(state.gunId());
            // 比赛里的 CS2 枪按 CS2 的弹匣容量换弹（AWP 5 发、M4A1-S 20 发），比赛外是枪包容量。
            int baseCapacity = cn.yaoguang.taczbridge.integration.ArenaReserveAmmo.magazine(
                    cs2For(player, state.gunId()), profile.capacity());
            int capacity = effectiveCapacity(state, baseCapacity);
            if (state.ammo() >= capacity
                    && (profile.isOpenBolt() || state.bulletInBarrel())) return; // 已满

            int slot = player.getInventory().getHeldItemSlot();
            String instanceId = state.instanceId();
            if (instanceId == null) {
                instanceId = UUID.randomUUID().toString();
                state = withInstanceId(state, instanceId);
                if (!rewriteProxyAtSlot(player, slot, state, state.ammo(), state.bulletInBarrel())) return;
            }

            boolean wasEmpty = state.ammo() <= 0 && !state.bulletInBarrel();
            boolean shellReload = profile.shellReload() && plugin.getCombatGate().isManaged(player);
            long reloadMillis = shellReload ? profile.reloadFeedMillis(wasEmpty) : profile.reloadMillis(wasEmpty);
            long delayTicks = Math.max(1L, (reloadMillis + 49L) / 50L);
            long timelineSequence = ActionTimeline.nextSequence();
            // Shell reloads feed one round per tick; the nominal length covers every missing round. The END
            // packet still reports the real finish, so this is only the observer's initial estimate.
            long nominalReloadMillis = shellReload
                    ? reloadMillis + Math.max(0, capacity - state.ammo() - 1) * profile.reloadFeedMillis(false)
                    : reloadMillis;
            ReloadSession session = new ReloadSession(instanceId, state.gunId(), slot,
                    requestedEpoch, baseCapacity, shellReload, timelineSequence, System.currentTimeMillis());
            if (reloadSessions.putIfAbsent(playerId, session) != null) return;
            ballisticSessions.clearPlayer(playerId);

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
            long nextTicks = Math.max(1L, (plugin.getAmmoStore().get(current.gunId()).reloadFeedMillis(false) + 49L) / 50L);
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

    private int consumeAmmoProxies(Player player, int needed, String gunId) {
        if (needed <= 0) return 0;
        int loaded = 0;
        String expected = plugin.getAmmoStore().getAmmoId(gunId);
        if (expected == null) return 0;
        for (int slot = 0; slot < 36 && loaded < needed; slot++) {
            ItemStack item = player.getInventory().getItem(slot);
            String ammoId = ProxyItemReader.readAmmoId(item);
            if (!expected.equals(ammoId)) continue;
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
        ballisticSessions.clearPlayer(playerId);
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
        player.updateInventory();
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
        player.getScheduler().run(plugin, task -> installAttachment(player, attachmentSlot, gunSlot, packetType), null);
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
        player.getScheduler().run(plugin, task -> unloadAttachment(player, gunSlot, packetType), null);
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
            ballisticSessions.clearPlayer(playerId);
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
        if (message.length > 5) return;
        final boolean heavy;
        try {
            heavy = message.length > 0 && readVarIntStrict(Unpooled.wrappedBuffer(message)) == 1;
        } catch (IllegalArgumentException e) {
            return;
        }
        if (plugin.isDebug())
            plugin.getLogger().info("[TaczBridge] " + player.getName() + " TACZ action: melee"
                    + (heavy ? " (heavy)" : ""));

        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline() || cannotAttack(player)) return;
            ProxyItemReader.ProxyState state = ProxyItemReader.readState(
                    player.getInventory().getItemInMainHand());
            if (state == null || !plugin.getCombatGate().allows(
                    player, TaczCombatAction.GUN_MELEE, state.gunId())) return;
            long now = System.currentTimeMillis();
            if (KnifeDamage.isKnifeGun(state.gunId(), plugin.getAmmoStore().get(state.gunId()).ammoId())) {
                swingKnifeGun(player, state.gunId(), !heavy, now);
                return;
            }
            Long coolUntil = gunMeleeCooldownUntil.get(player.getUniqueId());
            if (coolUntil != null && now < coolUntil) return;
            gunMeleeCooldownUntil.put(player.getUniqueId(), now + LIGHT_MELEE_COOLDOWN_MS);

            Location eyeLoc = player.getEyeLocation();
            RayTraceResult result = traceMelee(player, eyeLoc, eyeLoc.getDirection());
            if (result != null && result.getHitEntity() instanceof LivingEntity target
                    && allowsPvpDamage(player, target, CombatGate.DamageKind.MELEE)) {
                GunDamageResolver.Profile profile = plugin.getDamageResolver().get(state.gunId());
                double damage = plugin.getDamageResolver().normalizeDamage(profile.damageAtDistance(0.0));
                if (plugin.getCombatGate().isManaged(player)) damage *= 5.0;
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
        }, null);
    }

    /** One swing of a gun-pack knife. Runs on the player's region thread. */
    private void swingKnifeGun(Player player, String gunId, boolean isLeft, long now) {
        if (isDefusing(player.getUniqueId())) return;
        MeleeRateLimiter.Swing swing = knifeRate.tryAcquire(
                player.getUniqueId(), now, KnifeDamage.knifeGunIntervalMillis(isLeft));
        if (!swing.accepted()) return;
        boolean firstSwing = KnifeDamage.firstSwing(now, swing.previousReadyAt());
        // Observers animate a knife gun like an LR knife: light and heavy are separate actions.
        sendTimeline(actionObservers(player), ActionTimeline.start(player.getEntityId(),
                ActionTimeline.nextSequence(),
                isLeft ? ActionTimeline.Action.MELEE_LEFT : ActionTimeline.Action.MELEE_RIGHT,
                0L, Math.max(250L, KnifeDamage.knifeGunIntervalMillis(isLeft)), 0));

        Location swingEye = player.getEyeLocation().clone();
        Vector swingDir = swingEye.getDirection().clone();
        player.getScheduler().runDelayed(plugin,
                delayed -> applyKnifeDamage(player, gunId, true, isLeft, firstSwing, swingEye, swingDir),
                null, KnifeDamage.strikeDelayTicks(gunId));

        byte[] pkt = buildEntityItemPacket(player.getEntityId());
        TaczMux.send(plugin, player, TaczChannels.S2C_GUN_MELEE, pkt);
        Collection<Entity> nearby = player.getWorld().getNearbyEntities(player.getLocation(),
                DEFAULT_GUN_BROADCAST_RANGE, DEFAULT_GUN_BROADCAST_RANGE, DEFAULT_GUN_BROADCAST_RANGE,
                e -> e instanceof Player && e != player && canSeeShooterVisual((Player) e, player));
        for (Entity spectator : nearby) {
            TaczMux.send(plugin, (Player) spectator, TaczChannels.S2C_GUN_MELEE, pkt);
        }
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

        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline() || cannotAttack(player)) return;

            ItemStack held = player.getInventory().getItemInMainHand();
            String meleeId = ProxyItemReader.readMeleeId(held);
            if (meleeId == null || held.getAmount() <= 0) return;
            if (isDefusing(player.getUniqueId())) return;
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
            Location swingEye = player.getEyeLocation().clone();
            Vector swingDir = swingEye.getDirection().clone();
            long damageDelay = Math.max(0L, delayTicks > 0 ? delayTicks : (!isLeft ? 8L : 0L));
            player.getScheduler().runDelayed(plugin,
                    delayed -> applyKnifeDamage(player, meleeId, false, isLeft, firstSwing, swingEye, swingDir),
                    null, Math.max(1L, damageDelay));
        }, null);
    }

    /**
     * Lands one knife swing. {@code knifeGun} tells a gun-pack knife (a TACZ gun
     * item) from an LR Tactical melee item; both share the CS2 rules in a match.
     */
    private void applyKnifeDamage(Player player, String knifeId, boolean knifeGun, boolean isLeft,
                                  boolean firstSwing, Location eyeLoc, Vector dir) {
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
        if (knifeGun) {
            // The blade lands half a second after the click: hit what the player faces now,
            // not what was in front of them when the swing started.
            eyeLoc = player.getEyeLocation();
            dir = eyeLoc.getDirection();
        }
        boolean arenaMelee = plugin.getCombatGate().isManaged(player);
        RayTraceResult result = traceMelee(player, eyeLoc, dir,
                arenaMelee && !isLeft ? ARENA_HEAVY_KNIFE_RANGE : MELEE_RANGE);
        if (result == null || !(result.getHitEntity() instanceof LivingEntity target)) return;

        if (!allowsPvpDamage(player, target, CombatGate.DamageKind.MELEE)) return;
        GunDamageResolver.Profile profile = plugin.getDamageResolver().get(knifeId);
        var facing = target.getLocation().getDirection();
        var toAttacker = player.getLocation().toVector().subtract(target.getLocation().toVector());
        boolean backstab = KnifeDamage.backstab(
                facing.getX(), facing.getY(), facing.getZ(),
                toAttacker.getX(), toAttacker.getY(), toAttacker.getZ());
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
        target.setNoDamageTicks(0);
        cn.yaoguang.taczbridge.listener.FirearmDamageListener.begin();
        try {
            target.damage(damage, player);
        } finally {
            cn.yaoguang.taczbridge.listener.FirearmDamageListener.end();
        }

        if (plugin.isDebug()) {
            plugin.getLogger().info("[TaczBridge] " + player.getName()
                    + " knife (" + (isLeft ? "light" : "heavy") + (backstab ? ", back" : "")
                    + (isLeft && !firstSwing ? ", chained" : "") + ") hit "
                    + target.getType() + " for " + String.format("%.1f", damage) + " dmg"
                    + " [knife=" + knifeId + "]");
        }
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
            if (isDefusing(player.getUniqueId())) return;
            if (!plugin.getCombatGate().allows(player, TaczCombatAction.THROWABLE_THROW, tid)) return;

            long now = System.currentTimeMillis();
            ThrowableCool cool = throwableCooldownUntil.get(player.getUniqueId());
            if (cool != null && ThrowableThrowPolicy.cooldownBlocks(tid, cool.throwableId(), now, cool.untilMs())) {
                return;
            }

            if (player.getGameMode() != GameMode.CREATIVE) {
                int remaining = held.getAmount() - 1;
                if (remaining <= 0) {
                    player.getInventory().setItem(slot, new ItemStack(Material.AIR));
                } else {
                    ItemStack replacement = ProxyGunFactory.createThrowable(tid, remaining);
                    if (replacement == null) return;
                    player.getInventory().setItem(slot, replacement);
                }
                player.updateInventory();
            }
            throwableCooldownUntil.put(player.getUniqueId(), new ThrowableCool(tid, now + THROWABLE_COOLDOWN_MS));

            var eye = player.getEyeLocation();
            World world = eye.getWorld();
            if (world == null) return;

            // Gameplay values are authoritative profile data; legacy packet values are validation-only.
            int fuse = profile.fuse();
            float speed = Math.min(4.0f, Math.max(0.5f, packetSpeed));
            if (Boolean.TRUE.equals(crouching)) speed *= 0.5f;
            float gravity = profile.gravity();
            String effectType = profile.type();
            float radius = profile.radius();
            float damage = profile.damage();
            int effectDuration = profile.effectDuration();
            boolean smoke = "lrtactical:smoke".equals(effectType);
            Vector velocity = eye.getDirection().multiply(speed);
            ArmorStand projectile = (ArmorStand) world.spawnEntity(eye.clone().add(eye.getDirection().multiply(0.5)), EntityType.ARMOR_STAND);
            projectile.setInvisible(true);
            projectile.setMarker(true);
            // Never saved: a stand left over by a restart or an unloaded chunk would stay forever.
            projectile.setPersistent(false);
            projectile.setGravity(false);
            projectile.setVelocity(new Vector(0, 0, 0));
            UUID projectileId = projectile.getUniqueId();
            final long[] deadline = {System.currentTimeMillis() + (smoke ? 15_000L : fuse * 50L)};
            final Location[] authoritativePosition = {projectile.getLocation().clone()};
            final Vector[] authoritativeVelocity = {velocity.clone()};
            final boolean[] settled = {false};
            final boolean[] detonated = {false};
            final boolean[] grounded = {false};
            final int[] lastBlock = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
            final int[] sameBlockTicks = {0};
            projectile.getScheduler().runAtFixedRate(plugin, tick -> {
                        Entity entity = world.getEntity(projectileId);
                        if (!(entity instanceof ArmorStand stand) || !stand.isValid()) {
                            tick.cancel();
                            return;
                        }
                        if (detonated[0]) {
                            tick.cancel();
                            return;
                        }
                        if (System.currentTimeMillis() >= deadline[0]) {
                            Location at = authoritativePosition[0].clone();
                            detonated[0] = true;
                            stand.remove();
                            tick.cancel();
                            applyThrowableEffect(world, at.getX(), at.getY(), at.getZ(), effectType, radius, damage, effectDuration, player);
                            broadcastThrowableState(player, tid, projectile.getEntityId(), at, new Vector(0, 0, 0), false);
                            return;
                        }
                        if (settled[0]) {
                            if (smoke) {
                                Location at = authoritativePosition[0].clone();
                                detonated[0] = true;
                                stand.remove();
                                tick.cancel();
                                applyThrowableEffect(world, at.getX(), at.getY(), at.getZ(), effectType, radius, damage, effectDuration, player);
                                broadcastThrowableState(player, tid, projectile.getEntityId(), at, new Vector(0, 0, 0), false);
                                return;
                            }
                            stand.teleportAsync(authoritativePosition[0]);
                            return;
                        }
                        Location from = authoritativePosition[0].clone();
                        Vector current = authoritativeVelocity[0].clone();
                        if (current.lengthSquared() < 0.0004) {
                            authoritativeVelocity[0] = new Vector(0, 0, 0);
                            authoritativePosition[0] = from;
                            settled[0] = true;
                            if (smoke) {
                                detonated[0] = true;
                                stand.teleportAsync(from);
                                stand.remove();
                                tick.cancel();
                                applyThrowableEffect(world, from.getX(), from.getY(), from.getZ(), effectType, radius, damage, effectDuration, player);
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
                        Vector next = current.clone().multiply(0.98).setY(current.getY() - gravity);
                        boolean collided = false;
                        BlockFace finalFace = null;
                        for (int bounce = 0; bounce < 3; bounce++) {
                            if (remaining.lengthSquared() < 0.000001) break;
                            Vector direction = remaining.clone().normalize();
                            double distance = remaining.length();
                            RayTraceResult blockHit = world.rayTraceBlocks(to, direction, distance,
                                    org.bukkit.FluidCollisionMode.NEVER, true);
                            RayTraceResult entityHit = world.rayTraceEntities(to, direction, distance, 0.18,
                                    candidate -> candidate != stand && candidate != player && candidate.isValid());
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
                                to.subtract(direction.clone().multiply(0.2));
                                finalFace = null;
                            } else {
                                finalFace = blockHit.getHitBlockFace();
                                Vector normal = finalFace == null ? new Vector(0, 1, 0)
                                        : finalFace.getDirection().clone().normalize();
                                to.add(normal.multiply(0.2));
                            }
                            Vector rest = remaining.clone().subtract(segment);
                            Vector bounced = bounceVelocity(next, finalFace, profile.bounceFactor());
                            next = bounced;
                            remaining = bounceVelocity(rest, finalFace, profile.bounceFactor());
                        }
                        if (collided && FlashBounceFuse.isStun(effectType)) {
                            deadline[0] = FlashBounceFuse.afterBounce(System.currentTimeMillis(), deadline[0]);
                        }
                        if (collided && !profile.shouldBounce()) {
                            detonated[0] = true;
                            stand.teleportAsync(to);
                            stand.remove();
                            tick.cancel();
                            applyThrowableEffect(world, to.getX(), to.getY(), to.getZ(), effectType, radius, damage, effectDuration, player);
                            broadcastThrowableState(player, tid, projectile.getEntityId(), to, new Vector(0, 0, 0), false);
                            return;
                        }
                        if (finalFace == BlockFace.UP && next.lengthSquared() < 0.01) {
                            next = new Vector(next.getX() * 0.82, 0, next.getZ() * 0.82);
                        }
                        authoritativePosition[0] = to.clone();
                        authoritativeVelocity[0] = next.clone();
                        if (next.lengthSquared() < 0.0004 && finalFace == BlockFace.UP) {
                            authoritativeVelocity[0] = new Vector(0, 0, 0);
                            settled[0] = true;
                            if (smoke) {
                                detonated[0] = true;
                                stand.teleportAsync(to);
                                stand.remove();
                                tick.cancel();
                                applyThrowableEffect(world, to.getX(), to.getY(), to.getZ(), effectType, radius, damage, effectDuration, player);
                                broadcastThrowableState(player, tid, projectile.getEntityId(), to, new Vector(0, 0, 0), false);
                                return;
                            }
                        }
                        if (smoke && !detonated[0]) {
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
                                applyThrowableEffect(world, to.getX(), to.getY(), to.getZ(), effectType, radius, damage, effectDuration, player);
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
                    }, () -> {}, 1L, 1L);
            return;
        }, null);
    }

    // ── C4 objective ──────────────────────────────────────────────────────────

    private static final String C4_ID = ProxyItemReader.C4_ID;

    private void handleBombPlant(Player player, byte[] message) {
        if (message == null) return;
        try {
            ByteBuf request = Unpooled.wrappedBuffer(message);
            if (request.isReadable()) {
                int ignoredClientSite = readVarIntCsgo(request);
                if (ignoredClientSite < 0 || ignoredClientSite > 1) {
                    plantDenied(player, "包点无效");
                    return;
                }
            }
        } catch (RuntimeException ignored) {
            return;
        }
        UUID key = player.getUniqueId();
        player.getScheduler().run(plugin, task -> {
            if (!player.isOnline()) return;
            ItemStack held = player.getInventory().getItemInMainHand();
            String id = ProxyItemReader.readThrowableId(held);
            if (!C4Variant.isPlantable(id) || held.getAmount() <= 0) {
                plantDenied(player, "请手持 C4");
                return;
            }
            CombatGate.PlantMode plantMode = plugin.getCombatGate().plantMode(player);
            if (plantMode == CombatGate.PlantMode.DENY) {
                plantDenied(player, "现在还不能下包");
                return;
            }
            String destroyDenial = destroyPlantDenial(player, id, plantMode);
            if (destroyDenial != null) {
                plantDenied(player, destroyDenial);
                return;
            }
            if (plantedBombs.containsKey(key) || plantProgressTasks.containsKey(key)) return;
            Location startLoc = player.getLocation().clone();
            var arenaBombs = arenaBombs();
            cn.yaoguang.csgoarena.port.ArenaBombPort.PlantDecision decision = null;
            if (plantMode == CombatGate.PlantMode.ARENA_SITES) {
                if (arenaBombs == null) {
                    plantDenied(player, "拆弹模式未就绪");
                    return;
                }
                decision = arenaBombs.preparePlant(key, startLoc.getWorld().getName(),
                        startLoc.getX(), startLoc.getY(), startLoc.getZ());
                if (!decision.allowed()) {
                    plantDenied(player, PlantDenyTexts.of(decision.reason()));
                    return;
                }
            }
            var prepared = decision;
            // Hold-to-plant: bossbar fills over plant-seconds. Movement is locked
            // (see DefuseLockListener) instead of cancelling. Release sends cancel.
            int totalTicks = Math.max(1, plugin.getC4PlantTicks());
            org.bukkit.boss.BossBar bar = org.bukkit.Bukkit.createBossBar(
                    "§c正在安放 C4", org.bukkit.boss.BarColor.RED, org.bukkit.boss.BarStyle.SEGMENTED_10);
            bar.setProgress(0.0);
            bar.addPlayer(player);
            progressBars.put(key, bar);
            int[] elapsed = {0};
            double startHealth = player.getHealth();
            playLocalActionSound(startLoc, C4Sounds.PLANT, player);
            var progressTask = player.getScheduler().runAtFixedRate(plugin, t -> {
                if (!player.isOnline() || player.isDead() || plantedBombs.containsKey(key)) {
                    cancelPlantProgress(key, bar); t.cancel(); return;
                }
                // Taking any damage interrupts the plant.
                if (player.getHealth() < startHealth - 0.001) {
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
                elapsed[0]++;
                bar.setProgress(Math.min(1.0, (double) elapsed[0] / totalTicks));
                if (elapsed[0] >= totalTicks) {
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
            }
            C4PlantPlacement.Result planted = C4PlantPlacement.resolve(
                    location.getX(), location.getY(), location.getZ(), findPlantSupportTop(location));
            Location center = new Location(location.getWorld(), planted.x(), planted.y(), planted.z());
            long plantedAtMs = System.currentTimeMillis();
            int fuseTicks = authority == null ? plugin.getC4FuseTicks() : authority.fuseTicks();
            long fuseMillis = fuseTicks * 50L;
            PlantedBomb bomb = new PlantedBomb(idKey, authority, center,
                    plantedAtMs, plantedAtMs, Integer.MIN_VALUE, planted.grounded(), destroysTerrain);
            plantedBombs.put(idKey, bomb);
            broadcastBombState(bomb, 1, Math.max(0, fuseTicks));
            stopWorldSound(center, C4Sounds.PLANT);
            if (fuseTicks <= 0) {
                return;
            }
            playNamedBombSound(bomb, C4Sounds.FUSE, C4Sounds.FUSE_VOLUME);
            notifyCtSite(bomb);
            var bombTask = player.getServer().getRegionScheduler().runAtFixedRate(plugin, center.getWorld(),
                    center.getBlockX() >> 4, center.getBlockZ() >> 4,
                    regionTask -> {
                        if (bomb.cleared() || !plantedBombs.containsKey(idKey)) {
                            regionTask.cancel();
                            return;
                        }
                        long now = System.currentTimeMillis();
                        long elapsedMs = now - bomb.plantedAtMs();
                        if (C4Timing.shouldExplode(elapsedMs, fuseMillis)) {
                            bombTasks.remove(idKey);
                            regionTask.cancel();
                            explodeBomb(player, bomb);
                            return;
                        }
                        long remaining = Math.max(0L, fuseMillis - elapsedMs);
                        int seconds = (int) Math.ceil(remaining / 1000.0);
                        if (seconds != bomb.lastDisplayedSecond()) {
                            bomb.setLastDisplayedSecond(seconds);
                            broadcastBombState(bomb, 1, Math.max(0, (int) Math.ceil(remaining / 50.0)));
                        }
                    }, 1L, 2L);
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
            boolean hasKit = hasDefuseKit(player);
            int defuseTicks = (int) Math.max(1, plugin.getC4DefuseTicks(hasKit));
            if (plugin.isDebug()) plugin.getLogger().info("[C4] " + player.getName()
                    + " defuse started kit=" + hasKit + " ticks=" + defuseTicks);
            UUID key = player.getUniqueId();
            Location startLoc = player.getLocation().clone();
            org.bukkit.boss.BossBar bar = org.bukkit.Bukkit.createBossBar(
                    "§b正在拆除 C4", org.bukkit.boss.BarColor.BLUE, org.bukkit.boss.BarStyle.SEGMENTED_10);
            bar.setProgress(0.0);
            bar.addPlayer(player);
            progressBars.put(key, bar);
            int[] elapsed = {0};
            double startHealth = player.getHealth();
            playLocalActionSound(bomb.center(), C4Sounds.DEFUSE, player);
            var scheduled = player.getScheduler().runAtFixedRate(plugin, t -> {
                if (!player.isOnline() || player.isDead() || !plantedBombs.containsValue(bomb)
                        || isDefuseLocked(bomb)) {
                    cancelDefuseProgress(key, bar); t.cancel(); return;
                }
                // Taking any damage interrupts the defuse.
                if (player.getHealth() < startHealth - 0.001) {
                    cancelDefuseProgress(key, bar); t.cancel(); return;
                }
                Location now = player.getLocation();
                if (now.getWorld() != startLoc.getWorld()
                        || now.distanceSquared(bomb.center()) > 4.0) {
                    cancelDefuseProgress(key, bar); t.cancel(); return;
                }
                if (DefuseLookPolicy.lookingAway(now, bomb.center())) {
                    cancelDefuseProgress(key, bar); t.cancel(); return;
                }
                elapsed[0]++;
                bar.setProgress(Math.min(1.0, (double) elapsed[0] / defuseTicks));
                if (elapsed[0] >= defuseTicks) {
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
                    stopNamedBombSound(bomb, C4Sounds.FUSE);
                    broadcastBombState(bomb, 2, 0);
                }
            }, () -> cancelDefuseProgress(key, bar), 1L, 1L);
            defuseTasks.put(key, scheduled);
        }, null);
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
            if (scheduled != null) scheduled.cancel();
            var bar = progressBars.remove(key);
            if (bar != null) bar.removeAll();
            stopWorldSound(player.getLocation(), C4Sounds.DEFUSE);
        }, null);
    }

    private void cancelDefuseProgress(UUID key, org.bukkit.boss.BossBar bar) {
        defuseTasks.remove(key);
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
            stopNamedBombSound(bomb, C4Sounds.FUSE);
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

    private java.util.Collection<? extends Player> bombAudience(PlantedBomb bomb) {
        if (bomb.authority() != null) {
            return bomb.authority().participants().keySet().stream()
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
            boolean listens = StandaloneBombAudiencePolicy.listensToBombState(player.getListeningPluginChannels());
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

    private void playNamedBombSound(PlantedBomb bomb, String key, float volume) {
        for (Player listener : bombAudience(bomb)) {
            if (!listener.isOnline()) continue;
            listener.getScheduler().run(plugin, task -> {
                if (!listener.isOnline()) return;
                if (C4Sounds.FUSE.equals(key)) {
                    C4Sounds.playFuse(listener, bomb.center());
                } else {
                    C4Sounds.play(listener, bomb.center(), key, volume);
                }
            }, null);
        }
    }

    private void stopNamedBombSound(PlantedBomb bomb, String key) {
        for (Player listener : bombAudience(bomb)) {
            if (!listener.isOnline()) continue;
            listener.getScheduler().run(plugin, task -> C4Sounds.stop(listener, key), null);
        }
    }

    private void notifyCtSite(PlantedBomb bomb) {
        if (bomb.authority() == null) return;
        String site = bomb.authority().site().name();
        for (Player listener : bombAudience(bomb)) {
            UUID playerId = listener.getUniqueId();
            if (bomb.authority().participants().get(playerId) != cn.yaoguang.csgoarena.domain.Team.CT) continue;
            if (!notifiedCtSites.add(playerId)) continue;
            listener.getScheduler().run(plugin, task -> {
                if (listener.isOnline()) listener.sendActionBar("§9C4 已确认在 " + site + " 点");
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
        ByteBuf buf = Unpooled.buffer(128);
        byte[] packet;
        int protocol = StandaloneBombAudiencePolicy.protocol(bomb.authority() != null);
        try {
            writeVarInt(buf, protocol);
            writeUuid(buf, bomb.authority() == null ? bomb.key() : bomb.authority().roomId());
            writeString(buf, bomb.authority() == null ? "standalone-" + bomb.key() : bomb.authority().roundId());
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
            packet = new byte[buf.readableBytes()];
            buf.readBytes(packet);
        } finally {
            buf.release();
        }
        for (Player target : bombAudience(bomb)) {
            if (target == null || !target.isOnline()) continue;
            target.getScheduler().run(plugin, task -> {
                if (target.isOnline()) TaczMux.send(plugin, target, TaczChannels.S2C_BOMB_STATE_V1, packet);
            }, null);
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
        // C4-破坏: the same blast as C4 (range follows C4ExplosionDamage.RADIUS) that also digs a
        // crater. Residence claims are skipped inside C4TerrainDestruction.
        if (bomb.destroysTerrain()) {
            plugin.getTerrainDestruction().detonate(world, center);
        }
        // Players only — animals and other mobs never take C4 blast HP, including outside the arena.
        // Do not use getNearbyEntities: Folia forbids scanning chunks this region does not own.
        java.util.LinkedHashSet<Player> victims = new java.util.LinkedHashSet<>();
        double radiusSq = C4ExplosionDamage.RADIUS * C4ExplosionDamage.RADIUS;
        for (Player player : world.getPlayers()) {
            if (player == null || !player.isOnline()) continue;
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
                if (target != null && target.isOnline()) victims.add(target);
            }
        }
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
                walls = C4ExplosionRay.best(world, center, target);
            } catch (RuntimeException ignored) {
                walls = 1.0;
            }
            double amount = C4ExplosionDamage.toScene(
                    C4ExplosionDamage.afterWalls(C4ExplosionDamage.raw(distance), walls),
                    plugin.getCombatGate().isManaged(target));
            if (amount <= 0.0) continue;
            target.getScheduler().run(plugin, task -> {
                if (target.isOnline()) C4TrueDamage.apply(target, amount);
            }, null);
        }
    }

    public void close() {
        bombTasks.values().forEach(io.papermc.paper.threadedregions.scheduler.ScheduledTask::cancel);
        defuseTasks.values().forEach(io.papermc.paper.threadedregions.scheduler.ScheduledTask::cancel);
        plantProgressTasks.values().forEach(io.papermc.paper.threadedregions.scheduler.ScheduledTask::cancel);
        progressBars.values().forEach(org.bukkit.boss.BossBar::removeAll);
        for (PlantedBomb bomb : java.util.List.copyOf(plantedBombs.values())) {
            broadcastBombState(bomb, 4, 0);
        }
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
        private long nextBeepAtMs;
        private int lastDisplayedSecond;
        private long revision;
        private final java.util.concurrent.atomic.AtomicBoolean cleared = new java.util.concurrent.atomic.AtomicBoolean();

        private PlantedBomb(UUID key, cn.yaoguang.csgoarena.port.ArenaBombPort.ActiveBomb authority,
                            Location center, long plantedAtMs,
                            long nextBeepAtMs, int lastDisplayedSecond, boolean grounded,
                            boolean destroysTerrain) {
            this.key = key;
            this.destroysTerrain = destroysTerrain;
            this.authority = authority;
            this.center = center.clone();
            this.plantedAtMs = plantedAtMs;
            this.nextBeepAtMs = nextBeepAtMs;
            this.lastDisplayedSecond = lastDisplayedSecond;
            this.grounded = grounded;
        }

        private UUID key() { return key; }
        private cn.yaoguang.csgoarena.port.ArenaBombPort.ActiveBomb authority() { return authority; }
        private Location center() { return center.clone(); }
        private boolean grounded() { return grounded; }
        private boolean destroysTerrain() { return destroysTerrain; }
        private long plantedAtMs() { return plantedAtMs; }
        private long nextBeepAtMs() { return nextBeepAtMs; }
        private void setNextBeepAtMs(long nextBeepAtMs) { this.nextBeepAtMs = nextBeepAtMs; }
        private int lastDisplayedSecond() { return lastDisplayedSecond; }
        private void setLastDisplayedSecond(int second) { this.lastDisplayedSecond = second; }
        private long revision() { return ++revision; }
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
                    String safeMode = profile.sanitizeFireMode(newMode);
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
            if (isAim) broadcastAimStart(player);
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
            ProxyItemReader.AttachmentState updatedScope = new ProxyItemReader.AttachmentState(scope.id(),
                    ProxyGunFactory.attachmentItemSnbt(scope.id(), scope.zoomNumber() + 1), scope.zoomNumber() + 1);
            ProxyItemReader.ProxyState updatedState = state.withAttachment(AttachmentMetadataStore.Type.SCOPE,
                    updatedScope, state.ammo());
            rewriteProxyAtSlot(player, slot, updatedState, updatedState.ammo(), updatedState.bulletInBarrel());
        }, null);
    }

    private double selectedInaccuracy(Player player, GunDamageResolver.Profile profile, String gunId) {
        ProxyItemReader.ProxyState held = ProxyItemReader.readState(player.getInventory().getItemInMainHand());
        AimState state = aiming.get(player.getUniqueId());
        boolean isAiming = held != null && state != null && state.aiming()
                && java.util.Objects.equals(state.instanceId(), held.instanceId())
                && System.currentTimeMillis() - state.updatedAtMs() <= AIM_STATE_TTL_MS;
        if (!isAiming) {
            if (state != null && (!state.aiming() || !java.util.Objects.equals(state.instanceId(), held == null ? null : held.instanceId()))) {
                aiming.remove(player.getUniqueId(), state);
            }
            return selectHipFireInaccuracy(player, profile, gunId);
        }
        Cs2WeaponDefinition cs2 = cs2For(player, gunId);
        if (cs2 != null) {
            if (cs2.usesSecondaryWhenScoped() && !hasScope(held)) {
                // 狙击枪没装镜：举枪也没有镜可看，精度按不开镜算。
                return selectHipFireInaccuracy(player, profile, gunId);
            }
            boolean secondary = cs2.usesSecondaryWhenScoped();
            return Cs2Accuracy.toTaczRaw(cs2.stand(secondary));
        }
        return profile.aimInaccuracy;
    }

    private Double hipFireConeOverride(Player player, GunDamageResolver.Profile profile,
                                       String gunId, Cs2WeaponDefinition cs2, int pellets) {
        Double sniperAds = sniperAdsConeOverride(player, gunId, cs2, pellets);
        if (sniperAds != null) return sniperAds;
        Double sniper = sniperHipConeOverride(player, cs2);
        if (sniper != null) return sniper;
        if (isAiming(player)) return null;
        ShotPatternGenerator.WeaponClass weaponClass = ShotPatternGenerator.inferWeaponClass(gunId, pellets);
        if (weaponClass == ShotPatternGenerator.WeaponClass.SNIPER
                || weaponClass == ShotPatternGenerator.WeaponClass.SHOTGUN) {
            return null;
        }
        if (cs2 != null) {
            return arenaHipFireDegrees(player, cs2, weaponClass);
        }
        double raw = selectedInaccuracy(player, profile, gunId);
        double cone = ShotPatternGenerator.normalizedConeDegrees(raw, weaponClass, pellets);
        double movementScale = arenaMovementScale(player, null, false);
        if (movementScale <= STILL_MOVEMENT_SCALE) {
            return cone;
        }
        return ShotPatternGenerator.applyHipFireFloor(cone, weaponClass);
    }

    private double arenaHipFireDegrees(Player player, Cs2WeaponDefinition cs2,
                                       ShotPatternGenerator.WeaponClass weaponClass) {
        var tracker = plugin.getMovementTracker();
        boolean secondary = isSecondaryFireMode(player, cs2);
        boolean crouch = player.isSneaking();
        boolean airborne = tracker != null ? !tracker.onGround(player) : !player.isOnGround();
        double tracked = tracker != null ? tracker.peakHorizontal(player) : 0.0;
        double degrees = Cs2Accuracy.hipFireDegrees(cs2, crouch, secondary, tracked, airborne);
        return ShotPatternGenerator.clampArenaHipFireDegrees(degrees, weaponClass);
    }

    private Double sniperAdsConeOverride(Player player, String gunId, Cs2WeaponDefinition cs2, int pellets) {
        if (!isAiming(player) || !isSniperStyle(gunId, cs2, pellets)) {
            return null;
        }
        if (cs2 != null && cs2.usesSecondaryWhenScoped() && !isScoped(player)) {
            return null;
        }
        double movementScale = arenaMovementScale(player, cs2, true);
        if (movementScale <= STILL_MOVEMENT_SCALE) {
            return null;
        }
        double standRaw = cs2 != null
                ? Cs2Accuracy.toTaczRaw(cs2.stand(true))
                : 0.0;
        double standCone = ShotPatternGenerator.normalizedConeDegrees(
                standRaw, ShotPatternGenerator.WeaponClass.SNIPER, 1);
        double moveExtra = cs2 != null ? ARENA_SNIPER_ADS_MOVE_CONE : SNIPER_ADS_MOVE_CONE;
        return standCone + moveExtra * Cs2Accuracy.clamp01(movementScale);
    }

    private Double sniperHipConeOverride(Player player, Cs2WeaponDefinition cs2) {
        if (cs2 == null || !cs2.usesSecondaryWhenScoped() || isScoped(player)) return null;
        return arenaHipFireDegrees(player, cs2, ShotPatternGenerator.WeaponClass.SNIPER);
    }

    private double selectHipFireInaccuracy(Player player, GunDamageResolver.Profile profile, String gunId) {
        Vector velocity = player.getVelocity();
        double speed = Math.hypot(velocity.getX(), velocity.getZ());
        double[] window = recentHorizontalSpeed.computeIfAbsent(player.getUniqueId(), ignored -> new double[3]);
        window[2] = window[1];
        window[1] = window[0];
        window[0] = speed;
        double peak = HipFireInaccuracy.peak(window);

        Cs2WeaponDefinition cs2 = cs2For(player, gunId);
        if (cs2 != null) {
            if (cs2.usesSecondaryWhenScoped()) {
                return SNIPER_HIP_RAW;
            }
            var tracker = plugin.getMovementTracker();
            boolean secondary = isSecondaryFireMode(player, cs2);
            boolean crouch = player.isSneaking();
            boolean airborne = tracker != null ? !tracker.onGround(player) : !player.isOnGround();
            double tracked = tracker != null ? tracker.peakHorizontal(player) : peak;
            return Cs2Accuracy.hipFireRaw(cs2, crouch, secondary, tracked, airborne);
        }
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

    private double arenaMovementScale(Player player, Cs2WeaponDefinition cs2, boolean secondary) {
        var tracker = plugin.getMovementTracker();
        boolean airborne = tracker != null ? !tracker.onGround(player) : !player.isOnGround();
        if (airborne) {
            return 1.0;
        }
        double speed = tracker != null ? tracker.peakHorizontal(player) : 0.0;
        double maxSpeed = cs2 != null ? cs2.maxSpeedCs(secondary) : 215.0;
        return Cs2Accuracy.movementScale(speed, maxSpeed);
    }

    private static boolean isSniperStyle(String gunId, Cs2WeaponDefinition cs2, int pellets) {
        if (cs2 != null && cs2.usesSecondaryWhenScoped() && "sniper".equalsIgnoreCase(cs2.category)) {
            return true;
        }
        return ShotPatternGenerator.inferWeaponClass(gunId, pellets) == ShotPatternGenerator.WeaponClass.SNIPER;
    }

    /** Aim flag from the client packet only. Does not read the held item. */
    public boolean hasAimSignal(Player player) {
        if (player == null) return false;
        AimState state = aiming.get(player.getUniqueId());
        return state != null && state.aiming()
                && System.currentTimeMillis() - state.updatedAtMs() <= AIM_STATE_TTL_MS;
    }

    public boolean isAiming(Player player) {
        if (player == null) return false;
        ProxyItemReader.ProxyState held = ProxyItemReader.readState(player.getInventory().getItemInMainHand());
        AimState state = aiming.get(player.getUniqueId());
        return held != null && state != null && state.aiming()
                && java.util.Objects.equals(state.instanceId(), held.instanceId())
                && System.currentTimeMillis() - state.updatedAtMs() <= AIM_STATE_TTL_MS;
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
        if (definition.usesSecondaryWhenUnsilenced()) {
            ProxyItemReader.ProxyState held = ProxyItemReader.readState(player.getInventory().getItemInMainHand());
            if (held == null) return false;
            ProxyItemReader.AttachmentState muzzle = held.attachment(AttachmentMetadataStore.Type.MUZZLE);
            return muzzle == null || muzzle.id() == null || muzzle.id().isBlank();
        }
        return false;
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
        ballisticSessions.clearPlayer(playerId);
        if (removed != null) {
            // Called from item-held/drop listeners; broadcast on the player's own region thread.
            Player player = plugin.getServer().getPlayer(playerId);
            if (player != null) {
                player.getScheduler().run(plugin, task -> broadcastReloadEnd(player, removed,
                        ActionTimeline.EndReason.ABORTED), null);
            }
        }
    }

    public void clearPlayerState(UUID playerId) {
        reloadEpochs.remove(playerId);
        reloadSessions.remove(playerId);
        knifeRate.clear(playerId);
        throwableCooldownUntil.remove(playerId);
        gunMeleeCooldownUntil.remove(playerId);
        aiming.remove(playerId);
        aimTimeline.remove(playerId);
        shotSequence.remove(playerId);
        boltInProgress.remove(playerId);
        recentHorizontalSpeed.remove(playerId);
        ballisticSessions.removePlayer(playerId);
        warnedNoArena.remove(playerId);
        if (craftHandler instanceof WorkbenchCraftHandler crafting) crafting.forget(playerId);
        plugin.getSmokeVolumes().clearPlayer(playerId);
        if (plugin.getGsitHook() != null) plugin.getGsitHook().forget(playerId);
    }

    private record ReloadSession(String instanceId, String gunId, int preferredSlot,
                                 long generation, int baseCapacity, boolean shellReload,
                                 long timelineSequence, long startedAtMs) {}

    private record AimState(boolean aiming, String instanceId, long updatedAtMs) {}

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

    private static final class HitAggregate {
        double rawDamage;
        double damage;
        double armorIgnore;
        double feedbackMultiplier;
        double hitDistance = Double.POSITIVE_INFINITY;
        double rawCs;
        double rangeModifier;
        String mappedWeaponId;
        boolean headShot;
        boolean limbShot;
        boolean execute;
        /** Incendiary ammo mod: a hit that deals damage also sets the target on fire. */
        boolean ignite;
        int pellets;
        int shieldHits;
        GunDamageResolver.HitZone zone;
        Map<String, Integer> enchantments = Map.of();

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

    private static byte[] buildGunSoundPacket(int entityId, String gunId, String gunDisplayId,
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
    private static BlockTrace traceBlockingBlock(World world, Location eyeLoc, Vector dir, double maxRange) {
        double travelled = 0.0;
        Location from = eyeLoc.clone();
        for (int i = 0; i < 32 && travelled < maxRange; i++) {
            double remaining = maxRange - travelled;
            RayTraceResult hit = world.rayTraceBlocks(
                    from, dir, remaining, org.bukkit.FluidCollisionMode.NEVER, true);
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
                    entity -> entity instanceof Player && entity != player
                            && canSeeShooterVisual((Player) entity, player));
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
            TaczMux.send(plugin, owner, TaczChannels.S2C_BRIDGE_THROWABLE_STATE, packet);
            for (Entity entity : world.getNearbyEntities(position, DEFAULT_GUN_BROADCAST_RANGE,
                    DEFAULT_GUN_BROADCAST_RANGE, DEFAULT_GUN_BROADCAST_RANGE,
                    candidate -> candidate instanceof Player && candidate != owner
                            && canSeeShooterVisual((Player) candidate, owner))) {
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

    private static boolean isMachineGun(String gunId) {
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
        World world = impact.getWorld();
        if (world == null) return;
        plugin.getServer().getRegionScheduler().runDelayed(plugin, world,
                impact.getBlockX() >> 4, impact.getBlockZ() >> 4, task -> {
                    Location center = impact.clone();
                    world.createExplosion(center, 0.0f, false, true);
                    world.spawnParticle(Particle.EXPLOSION_EMITTER, center, 1);
                    for (Entity entity : world.getNearbyEntities(center, radius, radius, radius)) {
                        if (!(entity instanceof LivingEntity target)) continue;
                        double distance = target.getLocation().distance(center);
                        if (distance > radius) continue;
                        RayTraceResult sight = world.rayTraceBlocks(center, target.getEyeLocation().toVector().subtract(center.toVector()).normalize(), radius,
                                org.bukkit.FluidCollisionMode.NEVER, true);
                        if (sight != null && sight.getHitPosition() != null
                                && sight.getHitPosition().distanceSquared(center.toVector()) < target.getEyeLocation().distanceSquared(center)) continue;
                        double amount = damage * Math.max(0.0, 1.0 - distance / radius);
                        if (amount <= 0.0) continue;
                        if (!allowsPvpDamage(shooter, target, CombatGate.DamageKind.EXPLOSION)) continue;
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
        int power = hit.enchantmentLevel("minecraft:power");
        if (hit.execute) {
            hit.damage = target.getHealth() + target.getAbsorptionAmount() + 1.0;
        } else if (!(target instanceof Player)) {
            double powerBonus = 50.0 * Math.min(255, Math.max(0, power)) / 255.0;
            hit.damage = Math.max(0.0, Math.min(nonPlayerShotDamageCap(gunId, profile), hit.rawDamage + powerBonus));
        } else {
            double cap = plugin.getCombatGate().isManaged(shooter)
                    ? ARENA_PLAYER_SHOT_DAMAGE_CAP : PLAYER_SHOT_DAMAGE_CAP;
            double cappedDamage = Math.min(cap, hit.rawDamage);
            Cs2WeaponDefinition cs2 = cs2For(shooter, gunId);
            if (cs2 != null) {
                GunDamageResolver.HitZone zone = hit.zone == null
                        ? (hit.headShot ? GunDamageResolver.HitZone.HEAD
                        : hit.limbShot ? GunDamageResolver.HitZone.LIMB
                        : GunDamageResolver.HitZone.CHEST)
                        : hit.zone;
                double armorBefore = CsgoKevlar.armorValue(target);
                Cs2DamagePipeline.ArmorResult armored = Cs2DamagePipeline.applyArmor(
                        cappedDamage, zone,
                        CsgoKevlar.hasVest(target), CsgoKevlar.hasHelmet(target),
                        cs2, armorBefore);
                hit.damage = armored.healthDamage();
                // The vest wears down with every hit it absorbs and is gone at zero.
                if (armored.remainingArmor() < armorBefore) {
                    CsgoKevlar.setArmorValue(target, armored.remainingArmor());
                }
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
                case EXECUTE -> { hit.damage = Math.max(hit.damage, targetPlayer.getHealth() + targetPlayer.getAbsorptionAmount() + 1.0); bypassShield = true; }
                case NORMAL -> { }
            }
        }

        if (hit.damage > 0.0 && allowsPvpDamage(shooter, target, CombatGate.DamageKind.GUN)) {
            target.setNoDamageTicks(0);
            cn.yaoguang.taczbridge.listener.FirearmDamageListener.begin(bypassShield);
            try { target.damage(hit.damage, shooter); }
            finally { cn.yaoguang.taczbridge.listener.FirearmDamageListener.end(); }
            if (hit.ignite && target.isValid() && !target.isDead()) {
                target.setFireTicks(Math.max(target.getFireTicks(), IGNITE_ENTITY_TICKS));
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
        }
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
                                      int effectDuration, Player shooter) {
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
                applyCs2Flash(world, center);
            }
            case "lrtactical:smoke" -> startSmokeEffect(center, radius);
            default -> { }
        }

        if ("lrtactical:stun".equals(type)) return;

        // Explosive grenades follow the CS2 curve, which reaches further than the pack's radius.
        double reach = "lrtactical:explode".equals(type)
                ? Math.max(radius, Cs2HeGrenade.RADIUS_BLOCKS) : radius;
        if ("lrtactical:explode".equals(type) && plugin.getSmokeVolumes() != null) {
            // CS2: an HE grenade going off in a smoke blows it apart for a moment.
            plugin.getSmokeVolumes().disperse(center,
                    (int) Math.round(20.0 * plugin.getConfig().getDouble("smoke.he-disperse-seconds", 1.5)));
        }
        Location blast = FlashLineOfSight.explosionPoint(center);
        for (Entity e : world.getNearbyEntities(center, reach, reach, reach)) {
            if (!(e instanceof LivingEntity target)) continue;
            boolean arenaVictim = target instanceof Player victim && plugin.getCombatGate().isManaged(victim);
            double dist;
            try {
                // CS measures to the body centre, not the feet.
                dist = e.getLocation().add(0, target.getHeight() / 2.0, 0).distance(center);
            } catch (IllegalArgumentException ex) { continue; }
            if (dist > Cs2HeGrenade.RADIUS_BLOCKS) continue;
            if ("lrtactical:explode".equals(type)) {
                // A wall between the grenade and the target stops the blast.
                if (!FlashLineOfSight.hasLineOfSight(world, blast, target.getEyeLocation())
                        && !FlashLineOfSight.hasLineOfSight(world, blast,
                        e.getLocation().add(0, 0.4, 0))) continue;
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
                    cn.yaoguang.taczbridge.listener.FirearmDamageListener.begin();
                    try {
                        if (shooter != null) target.damage(d, shooter);
                        else                 target.damage(d);
                    } finally {
                        cn.yaoguang.taczbridge.listener.FirearmDamageListener.end();
                    }
                }
            }
        }
    }

    private void applyCs2Flash(World world, Location center) {
        Location flash = FlashLineOfSight.explosionPoint(center);
        double radius = Cs2Flashbang.MAX_RADIUS;
        for (Entity entity : world.getNearbyEntities(flash, radius, radius, radius)) {
            if (!(entity instanceof Player player)) continue;
            if (player.getGameMode() == GameMode.SPECTATOR || player.isDead() || player.getHealth() <= 0.0) continue;
            Location eye = player.getEyeLocation();
            double distance;
            try {
                distance = flash.distance(eye);
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            if (!FlashProximityPolicy.shouldApply(distance, FlashLineOfSight.hasLineOfSight(world, flash, eye),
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
            TaczMux.send(plugin, player, TaczChannels.S2C_CS2_FLASH_V1, Cs2FlashProtocol.encode(flashResult));
        }
    }

    private void startSmokeEffect(Location center, float configuredRadius) {
        // CS2 smoke is about 155 units across its radius, a little under four blocks.
        double radius = Math.max(2.5, Math.min(plugin.getConfig().getDouble("smoke.radius", 4.0), 13.0));
        int lifetimeTicks = (int) Math.round(20.0 * Math.max(5.0, Math.min(60.0,
                plugin.getConfig().getDouble("smoke.duration-seconds", 18.0))));
        plugin.getSmokeVolumes().start(center, radius, lifetimeTicks);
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
                || "lrtactical:stun".equals(type);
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
