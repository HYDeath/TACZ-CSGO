package cn.yaoguang.taczbridge.item;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.plugin.Plugin;

import java.util.HashMap;
import java.util.Map;

/** 服务端权威弹药数据表：每把枪的弹匣容量 / 枪机类型 / 换弹时长。 */
public final class GunAmmoStore {

    public record Profile(String ammoId, int capacity, String bolt, int rpm,
                          double reloadEmptySec, double reloadTacticalSec,
                          double boltActionSec, double projectileSpeed,
                          double projectileGravity, double projectileFriction,
                          double reloadCooldownEmptySec, double reloadCooldownTacticalSec,
                          java.util.List<String> supportedFireModes, String defaultFireMode,
                          boolean shellReload) {
        public Profile(String ammoId, int capacity, String bolt, int rpm,
                       double reloadEmptySec, double reloadTacticalSec, double boltActionSec,
                       double reloadCooldownEmptySec, double reloadCooldownTacticalSec) {
            this(ammoId, capacity, bolt, rpm, reloadEmptySec, reloadTacticalSec, boltActionSec,
                    18.0, 0.0, 0.01, reloadCooldownEmptySec, reloadCooldownTacticalSec,
                    java.util.List.of("AUTO", "SEMI", "BURST"), "AUTO");
        }

        public Profile(String ammoId, int capacity, String bolt, int rpm,
                       double reloadEmptySec, double reloadTacticalSec, double boltActionSec,
                       double projectileSpeed, double projectileGravity, double projectileFriction,
                       double reloadCooldownEmptySec, double reloadCooldownTacticalSec) {
            this(ammoId, capacity, bolt, rpm, reloadEmptySec, reloadTacticalSec, boltActionSec,
                    projectileSpeed, projectileGravity, projectileFriction,
                    reloadCooldownEmptySec, reloadCooldownTacticalSec,
                    java.util.List.of("AUTO", "SEMI", "BURST"), "AUTO");
        }

        public Profile(String ammoId, int capacity, String bolt, int rpm,
                       double reloadEmptySec, double reloadTacticalSec, double boltActionSec,
                       double projectileSpeed, double projectileGravity, double projectileFriction,
                       double reloadCooldownEmptySec, double reloadCooldownTacticalSec,
                       java.util.List<String> supportedFireModes, String defaultFireMode) {
            this(ammoId, capacity, bolt, rpm, reloadEmptySec, reloadTacticalSec, boltActionSec,
                    projectileSpeed, projectileGravity, projectileFriction,
                    reloadCooldownEmptySec, reloadCooldownTacticalSec,
                    supportedFireModes, defaultFireMode, false);
        }

        public Profile {
            supportedFireModes = supportedFireModes == null || supportedFireModes.isEmpty()
                    ? java.util.List.of("AUTO")
                    : supportedFireModes.stream().map(mode -> mode.toUpperCase(java.util.Locale.ROOT)).distinct().toList();
            defaultFireMode = defaultFireMode == null ? supportedFireModes.get(0)
                    : defaultFireMode.toUpperCase(java.util.Locale.ROOT);
            if (!supportedFireModes.contains(defaultFireMode)) defaultFireMode = supportedFireModes.get(0);
        }

        public boolean supportsFireMode(String mode) {
            return mode != null && supportedFireModes.contains(mode.toUpperCase(java.util.Locale.ROOT));
        }

        public String sanitizeFireMode(String mode) {
            String normalized = mode == null ? "" : mode.toUpperCase(java.util.Locale.ROOT);
            return supportsFireMode(normalized) ? normalized : defaultFireMode;
        }

        public boolean isOpenBolt() {
            return "open_bolt".equalsIgnoreCase(bolt);
        }

        public boolean isManualAction() {
            // Pack snipers that also have AUTO (e.g. bluearchive:midori) were
            // sometimes extracted as manual_action. A true bolt gun is SEMI-only.
            return "manual_action".equalsIgnoreCase(bolt) && !supportsFireMode("AUTO");
        }

        public long minimumShotIntervalMillis() {
            return minimumShotIntervalMillis(rpm);
        }

        /** Same gate with the rate of fire the installed attachments leave the gun with. */
        public long minimumShotIntervalMillis(int effectiveRpm) {
            int boundedRpm = Math.max(60, Math.min(1800, effectiveRpm));
            long rpmInterval = Math.max(33L, Math.round(60_000.0 / boundedRpm));
            // 手动枪机（栓动狙等）：真正的射击节奏由「开火→整段拉栓循环走完→再开火」决定，
            // 而非 RPM。例如 AWP rpm=125(=480ms) 但 bolt-action=0.9s，若只按 RPM 限速，
            // 客户端可在膛内 NBT 被创意模式回推为「有弹」后于 480ms 再次开火（1 秒 2 发）。
            // 服务端权威限速必须取二者较大值，使 BallisticSessionStore.accept 直接拒绝
            // 早于拉栓时长的下一发——无视膛内 NBT，免疫创意槽回推篡改（问题2 AWP 连发）。
            if (isManualAction()) {
                long boltInterval = boltActionMillis();
                if (boltInterval > rpmInterval) return boltInterval;
            }
            return rpmInterval;
        }

        /**
         * 换弹完成时机（毫秒）。问题3：服务端补弹与开火解锁必须对齐 MOD 客户端整段换弹动作+音效
         * 结束的时刻（= reload.cooldown），而非中途进弹的 feed 时刻。取 cooldown 后：
         *  - 换弹动作/音效播完前，isReloading 拦截开火（不能中途开火）；
         *  - 动作播完瞬间补满弹匣并解锁——无多余静止尾巴。
         * 客户端 estimateReloadMillis 亦取 cooldown，两端同刻结束、无 desync。
         * cooldown 缺失（旧数据/未提取）时回退到 feed 值，再回退到默认，保证永不为 0。
         */
        public long reloadMillis(boolean wasEmpty) {
            double sec = wasEmpty ? reloadCooldownEmptySec : reloadCooldownTacticalSec;
            if (sec <= 0) sec = wasEmpty ? reloadEmptySec : reloadTacticalSec;
            if (sec <= 0) sec = wasEmpty ? 2.5 : 2.0;
            return (long) (sec * 1000.0);
        }

        /** 管装弹单发进弹间隔：空仓首发用 reload-empty，之后用 reload-tactical。 */
        public long reloadFeedMillis(boolean wasEmpty) {
            double sec = wasEmpty ? reloadEmptySec : reloadTacticalSec;
            if (sec <= 0) sec = wasEmpty ? 2.5 : 0.67;
            return Math.max(1L, (long) (sec * 1000.0));
        }

        /**
         * 拉栓循环时长（毫秒）。手动枪机开火后必须经过此时长才算完成拉栓、膛内才重新有弹，
         * 与 MOD 的 bolt_action_time / isBolting 门控一致（见 ModernKineticGunItem.defaultTickBolt）。
         * 为 0 表示该枪 MOD 中也未设拉栓时长（原版即瞬发上膛），此时不做额外门控。
         */
        public long boltActionMillis() {
            return boltActionSec > 0 ? (long) (boltActionSec * 1000.0) : 0L;
        }
    }

    private final Plugin plugin;
    private Map<String, Profile> profiles = Map.of();
    private Map<String, String> aliases = Map.of();
    private Profile defaultProfile = new Profile("tacz:556x45", 30, "open_bolt", 600, 2.5, 2.0, 0.0,
            2.5, 0.0, 0.01, 2.5, 2.0,
            java.util.List.of("AUTO", "SEMI", "BURST"), "AUTO");
    private int supplementedValues;

    public GunAmmoStore(Plugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public String getAmmoId(String gunId) {
        return inspect(gunId).value().ammoId();
    }

    public Profile get(String gunId) {
        return inspect(gunId).value();
    }

    public GunIdResolver.Lookup<Profile> inspect(String gunId) {
        return GunIdResolver.lookup(gunId, profiles, aliases, defaultProfile);
    }

    public int size() { return profiles.size(); }
    public int supplementedValues() { return supplementedValues; }

    private static java.util.List<String> fireModes(java.util.List<String> configured,
                                                      java.util.List<String> fallback) {
        java.util.List<String> source = configured == null || configured.isEmpty() ? fallback : configured;
        return source == null || source.isEmpty() ? java.util.List.of("AUTO", "SEMI", "BURST")
                : source;
    }

    /** Reloads atomically; a malformed disk override leaves the previous successful snapshot active. */
    public boolean reload() {
        try {
            MetadataConfigLoader.Result loaded = MetadataConfigLoader.load(plugin, "gun_ammo.yml");
            var cfg = loaded.configuration();
            Profile nextDefault = defaultProfile;
            ConfigurationSection def = cfg.getConfigurationSection("default");
            if (def != null) {
                nextDefault = new Profile(
                        def.getString("ammo-id", "tacz:556x45"),
                        def.getInt("capacity", 30),
                        def.getString("bolt", "open_bolt"),
                        def.getInt("rpm", 600),
                        def.getDouble("reload-empty", 2.5),
                        def.getDouble("reload-tactical", 2.0),
                        def.getDouble("bolt-action", 0.0),
                        18.0, 0.0, 0.01,
                        def.getDouble("reload-cooldown-empty", def.getDouble("reload-empty", 2.5)),
                        def.getDouble("reload-cooldown-tactical", def.getDouble("reload-tactical", 2.0)),
                        fireModes(def.getStringList("fire-modes"), java.util.List.of("AUTO", "SEMI", "BURST")),
                        def.getString("default-fire-mode", "AUTO"));
            }

            Map<String, Profile> nextProfiles = new HashMap<>();
            ConfigurationSection guns = cfg.getConfigurationSection("guns");
            if (guns == null) throw new IllegalArgumentException("missing 'guns' section");
            for (String gunId : guns.getKeys(false)) {
                ConfigurationSection g = guns.getConfigurationSection(gunId);
                if (g == null) continue;
                double reloadEmpty = g.getDouble("reload-empty", nextDefault.reloadEmptySec());
                double reloadTactical = g.getDouble("reload-tactical", nextDefault.reloadTacticalSec());
                nextProfiles.put(GunIdResolver.normalize(gunId), new Profile(
                        g.getString("ammo-id", nextDefault.ammoId()),
                        g.getInt("capacity", nextDefault.capacity()),
                        g.getString("bolt", nextDefault.bolt()),
                        g.getInt("rpm", nextDefault.rpm()),
                        reloadEmpty,
                        reloadTactical,
                        g.getDouble("bolt-action", nextDefault.boltActionSec()),
                        g.getDouble("speed", nextDefault.projectileSpeed()),
                        g.getDouble("gravity", nextDefault.projectileGravity()),
                        g.getDouble("friction", nextDefault.projectileFriction()),
                        g.getDouble("reload-cooldown-empty", reloadEmpty),
                        g.getDouble("reload-cooldown-tactical", reloadTactical),
                        fireModes(g.getStringList("fire-modes"), nextDefault.supportedFireModes()),
                        g.getString("default-fire-mode", nextDefault.defaultFireMode()),
                        g.getBoolean("shell-reload", nextDefault.shellReload())));
            }

            defaultProfile = nextDefault;
            profiles = Map.copyOf(nextProfiles);
            aliases = Map.copyOf(MetadataConfigLoader.aliases(cfg));
            supplementedValues = loaded.supplementedValues();
            plugin.getLogger().info("[TaczBridge] Loaded " + profiles.size()
                    + " gun ammo profile(s); supplemented " + supplementedValues
                    + " missing disk value(s) from bundled baseline.");
            return true;
        } catch (Exception e) {
            plugin.getLogger().severe("[TaczBridge] Failed to reload gun_ammo.yml; keeping previous snapshot: "
                    + e.getMessage());
            return false;
        }
    }
}
