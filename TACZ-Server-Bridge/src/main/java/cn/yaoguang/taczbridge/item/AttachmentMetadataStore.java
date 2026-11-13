package cn.yaoguang.taczbridge.item;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Server-authoritative attachment identities and compatibility extracted from gun packs. */
public final class AttachmentMetadataStore {
    public enum Type {
        SCOPE, MUZZLE, STOCK, GRIP, LASER, EXTENDED_MAG;

        public static @Nullable Type fromOrdinal(int ordinal) {
            Type[] values = values();
            return ordinal >= 0 && ordinal < values.length ? values[ordinal] : null;
        }
    }

    public record AttachmentProfile(Type type, int extendedMagLevel, AttachmentEffects.Data effects) {
        public AttachmentProfile(Type type, int extendedMagLevel) {
            this(type, extendedMagLevel, AttachmentEffects.Data.NONE);
        }

        public AttachmentProfile {
            if (effects == null) effects = AttachmentEffects.Data.NONE;
        }
    }

    /** A gun's own data for one attachment; it replaces the attachment's data wholesale on that gun. */
    public record ExclusiveData(int extendedMagLevel, AttachmentEffects.Data effects) {}

    /**
     * @param builtin the pack's {@code builtin_attachments}: parts the gun ships with (an AWP's
     *                scope). A proxy gun does not carry them unless the server writes them on.
     */
    public record GunProfile(Set<Type> allowedTypes, Set<String> compatibleIds,
                             List<Integer> extendedMagCapacities,
                             Map<String, ExclusiveData> exclusive,
                             Map<Type, String> builtin) {
        public GunProfile(Set<Type> allowedTypes, Set<String> compatibleIds,
                          List<Integer> extendedMagCapacities) {
            this(allowedTypes, compatibleIds, extendedMagCapacities, Map.of(), Map.of());
        }

        public GunProfile(Set<Type> allowedTypes, Set<String> compatibleIds,
                          List<Integer> extendedMagCapacities, Map<String, ExclusiveData> exclusive) {
            this(allowedTypes, compatibleIds, extendedMagCapacities, exclusive, Map.of());
        }

        public GunProfile {
            exclusive = exclusive == null ? Map.of() : Map.copyOf(exclusive);
            builtin = builtin == null ? Map.of() : Map.copyOf(builtin);
        }

        public boolean allows(Type type, String attachmentId, Map<String, String> aliases) {
            if (type == null) return false;
            // The part the pack builds into the gun is always legitimate on it.
            if (attachmentId != null && attachmentId.equals(builtin.get(type))) return true;
            if (!allowedTypes.isEmpty() && !allowedTypes.contains(type)) return false;
            if (compatibleIds.isEmpty()) return true;
            for (String candidate : GunIdResolver.candidates(attachmentId, aliases)) {
                if (compatibleIds.contains(candidate)) return true;
            }
            return false;
        }

        public int capacityForLevel(int baseCapacity, int level) {
            if (level <= 0 || extendedMagCapacities.isEmpty()) return baseCapacity;
            int index = Math.min(level, extendedMagCapacities.size()) - 1;
            return Math.max(baseCapacity, extendedMagCapacities.get(index));
        }
    }

    private final Plugin plugin;
    private Map<String, AttachmentProfile> attachments = Map.of();
    private Map<String, GunProfile> guns = Map.of();
    private Map<String, String> aliases = Map.of();
    private int supplementedValues;

    public AttachmentMetadataStore(Plugin plugin) {
        this.plugin = plugin;
        reload();
    }

    public @Nullable AttachmentProfile attachment(String id) {
        return resolveAttachment(id).value();
    }

    public GunIdResolver.Lookup<AttachmentProfile> resolveAttachment(String id) {
        String requested = GunIdResolver.normalize(id);
        for (String candidate : GunIdResolver.candidates(requested, aliases)) {
            AttachmentProfile profile = attachments.get(candidate);
            if (profile != null) {
                GunIdResolver.Source source = candidate.equals(requested)
                        ? GunIdResolver.Source.EXACT : GunIdResolver.Source.CANONICAL;
                return new GunIdResolver.Lookup<>(requested, candidate, source, profile);
            }
        }
        return new GunIdResolver.Lookup<>(requested, null, GunIdResolver.Source.DEFAULT, null);
    }

    public String canonicalAttachmentId(String id) {
        return resolveAttachment(id).matchedId();
    }

    public @Nullable Type attachmentType(String id) {
        AttachmentProfile profile = attachment(id);
        return profile == null ? null : profile.type();
    }

    public @Nullable GunProfile gun(String id) {
        return inspectGun(id).value();
    }

    public GunIdResolver.Lookup<GunProfile> inspectGun(String id) {
        return GunIdResolver.lookup(id, guns, aliases, null);
    }

    public boolean isKnownAttachment(String id) {
        return attachment(id) != null;
    }

    /** The pack's built-in attachment for this slot of this gun, or {@code null}. */
    public @Nullable String builtin(@Nullable String gunId, Type type) {
        GunProfile gun = gunId == null ? null : gun(gunId);
        return gun == null ? null : gun.builtin().get(type);
    }

    public boolean isBuiltin(@Nullable String gunId, Type type, @Nullable String attachmentId) {
        String builtin = builtin(gunId, type);
        return builtin != null && builtin.equals(canonicalAttachmentId(attachmentId));
    }

    /** The gun's exclusive data for this attachment, or {@code null} when it uses the attachment's own. */
    public @Nullable ExclusiveData exclusive(@Nullable String gunId, @Nullable String attachmentId) {
        GunProfile gun = gunId == null ? null : gun(gunId);
        if (gun == null || gun.exclusive().isEmpty() || attachmentId == null) return null;
        for (String candidate : GunIdResolver.candidates(GunIdResolver.normalize(attachmentId), aliases)) {
            ExclusiveData data = gun.exclusive().get(candidate);
            if (data != null) return data;
        }
        return null;
    }

    /** Extended-mag level of this attachment on this gun (exclusive data wins), 0..3. */
    public int extendedMagLevel(@Nullable String gunId, @Nullable String attachmentId) {
        ExclusiveData exclusive = exclusive(gunId, attachmentId);
        if (exclusive != null) return exclusive.extendedMagLevel();
        AttachmentProfile profile = attachmentId == null ? null : attachment(attachmentId);
        return profile == null ? 0 : profile.extendedMagLevel();
    }

    /**
     * Combined effect of everything installed on a gun. Unknown attachment ids contribute
     * nothing, so a forged id cannot buy a modifier.
     */
    public AttachmentEffects effects(@Nullable String gunId, java.util.Collection<String> attachmentIds) {
        if (attachmentIds == null || attachmentIds.isEmpty()) return AttachmentEffects.NONE;
        List<AttachmentEffects.Data> installed = new java.util.ArrayList<>(attachmentIds.size());
        for (String id : attachmentIds) {
            if (id == null || id.isBlank()) continue;
            ExclusiveData exclusive = exclusive(gunId, id);
            if (exclusive != null) {
                installed.add(exclusive.effects());
                continue;
            }
            AttachmentProfile profile = attachment(id);
            if (profile != null && !profile.effects().isEmpty()) installed.add(profile.effects());
        }
        return installed.isEmpty() ? AttachmentEffects.NONE : new AttachmentEffects(installed);
    }

    public int attachmentCount() { return attachments.size(); }
    public int gunCount() { return guns.size(); }
    public int supplementedValues() { return supplementedValues; }
    public Map<String, String> aliases() { return aliases; }

    public boolean reload() {
        try {
            MetadataConfigLoader.Result loaded = MetadataConfigLoader.load(plugin, "attachments.yml");
            var cfg = loaded.configuration();
            Map<String, AttachmentProfile> nextAttachments = new HashMap<>();
            ConfigurationSection attachmentSection = cfg.getConfigurationSection("attachments");
            if (attachmentSection != null) {
                for (String id : attachmentSection.getKeys(false)) {
                    ConfigurationSection a = attachmentSection.getConfigurationSection(id);
                    if (a == null) continue;
                    try {
                        Type type = Type.valueOf(a.getString("type", ""));
                        nextAttachments.put(GunIdResolver.normalize(id), new AttachmentProfile(type,
                                Math.max(0, Math.min(3, a.getInt("extended-mag-level", 0))),
                                readEffects(a)));
                    } catch (IllegalArgumentException ignored) { }
                }
            }

            Map<String, GunProfile> nextGuns = new HashMap<>();
            ConfigurationSection gunSection = cfg.getConfigurationSection("guns");
            if (gunSection != null) {
                for (String gunId : gunSection.getKeys(false)) {
                    ConfigurationSection g = gunSection.getConfigurationSection(gunId);
                    if (g == null) continue;
                    Set<Type> types = new HashSet<>();
                    for (String value : g.getStringList("types")) {
                        try { types.add(Type.valueOf(value)); }
                        catch (IllegalArgumentException ignored) { }
                    }
                    Set<String> compatible = new HashSet<>();
                    for (String id : g.getStringList("compatible")) {
                        String normalized = GunIdResolver.normalize(id);
                        if (nextAttachments.containsKey(normalized)) compatible.add(normalized);
                    }
                    List<Integer> capacities = g.getIntegerList("extended-mag-capacities").stream()
                            .map(v -> Math.max(0, v)).toList();
                    Map<String, ExclusiveData> exclusive = new HashMap<>();
                    ConfigurationSection exclusiveSection = g.getConfigurationSection("exclusive");
                    if (exclusiveSection != null) {
                        for (String attachmentId : exclusiveSection.getKeys(false)) {
                            ConfigurationSection e = exclusiveSection.getConfigurationSection(attachmentId);
                            String normalized = GunIdResolver.normalize(attachmentId);
                            if (e == null || !nextAttachments.containsKey(normalized)) continue;
                            exclusive.put(normalized, new ExclusiveData(
                                    Math.max(0, Math.min(3, e.getInt("extended-mag-level", 0))),
                                    readEffects(e)));
                        }
                    }
                    Map<Type, String> builtin = new java.util.EnumMap<>(Type.class);
                    ConfigurationSection builtinSection = g.getConfigurationSection("builtin");
                    if (builtinSection != null) {
                        for (String slot : builtinSection.getKeys(false)) {
                            String attachmentId = GunIdResolver.normalize(builtinSection.getString(slot, ""));
                            try {
                                if (nextAttachments.containsKey(attachmentId)) builtin.put(Type.valueOf(slot), attachmentId);
                            } catch (IllegalArgumentException ignored) { }
                        }
                    }
                    nextGuns.put(GunIdResolver.normalize(gunId),
                            new GunProfile(Set.copyOf(types), Set.copyOf(compatible), capacities, exclusive, builtin));
                }
            }

            attachments = Map.copyOf(nextAttachments);
            guns = Map.copyOf(nextGuns);
            aliases = Map.copyOf(MetadataConfigLoader.aliases(cfg));
            supplementedValues = loaded.supplementedValues();
            long withEffects = attachments.values().stream().filter(a -> !a.effects().isEmpty()).count();
            plugin.getLogger().info("[TaczBridge] Loaded " + attachments.size()
                    + " attachments (" + withEffects + " with property modifiers) and " + guns.size()
                    + " gun compatibility profiles; supplemented "
                    + supplementedValues + " missing disk value(s).");
            return true;
        } catch (Exception e) {
            plugin.getLogger().severe("[TaczBridge] Failed to reload attachments.yml; keeping previous snapshot: "
                    + e.getMessage());
            return false;
        }
    }
    /** Reads the {@code modifiers / silence / ignite / explosion} keys of one attachment entry. */
    static AttachmentEffects.Data readEffects(ConfigurationSection section) {
        Map<AttachmentEffects.Property, AttachmentModifier> modifiers =
                new java.util.EnumMap<>(AttachmentEffects.Property.class);
        ConfigurationSection modifierSection = section.getConfigurationSection("modifiers");
        if (modifierSection != null) {
            for (AttachmentEffects.Property property : AttachmentEffects.Property.values()) {
                ConfigurationSection m = modifierSection.getConfigurationSection(property.key());
                if (m == null) continue;
                AttachmentModifier modifier = new AttachmentModifier(
                        m.getDouble("addend", 0.0), m.getDouble("percent", 0.0),
                        m.getDouble("multiplier", 1.0), m.getString("function", null));
                if (!modifier.isIdentity()) modifiers.put(property, modifier);
            }
        }
        ConfigurationSection silence = section.getConfigurationSection("silence");
        ConfigurationSection ignite = section.getConfigurationSection("ignite");
        ConfigurationSection explosion = section.getConfigurationSection("explosion");
        AttachmentEffects.Data data = new AttachmentEffects.Data(modifiers,
                silence == null ? 0.0 : silence.getDouble("distance-addend", 0.0),
                silence != null && silence.getBoolean("use-silence-sound", false),
                ignite != null && ignite.getBoolean("entity", false),
                ignite != null && ignite.getBoolean("block", false),
                explosion == null ? null : new AttachmentEffects.Explosion(
                        explosion.getDouble("radius", 0.0), explosion.getDouble("damage", 0.0),
                        explosion.getBoolean("knockback", false),
                        explosion.getBoolean("destroy-block", false)));
        return data.isEmpty() ? AttachmentEffects.Data.NONE : data;
    }
}
