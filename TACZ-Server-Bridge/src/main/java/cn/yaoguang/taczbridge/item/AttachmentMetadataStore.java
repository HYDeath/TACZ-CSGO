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

    public record AttachmentProfile(Type type, int extendedMagLevel) {}

    public record GunProfile(Set<Type> allowedTypes, Set<String> compatibleIds,
                             List<Integer> extendedMagCapacities) {
        public boolean allows(Type type, String attachmentId, Map<String, String> aliases) {
            if (type == null) return false;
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
                                Math.max(0, Math.min(3, a.getInt("extended-mag-level", 0)))));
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
                    nextGuns.put(GunIdResolver.normalize(gunId),
                            new GunProfile(Set.copyOf(types), Set.copyOf(compatible), capacities));
                }
            }

            attachments = Map.copyOf(nextAttachments);
            guns = Map.copyOf(nextGuns);
            aliases = Map.copyOf(MetadataConfigLoader.aliases(cfg));
            supplementedValues = loaded.supplementedValues();
            plugin.getLogger().info("[TaczBridge] Loaded " + attachments.size()
                    + " attachments and " + guns.size() + " gun compatibility profiles; supplemented "
                    + supplementedValues + " missing disk value(s).");
            return true;
        } catch (Exception e) {
            plugin.getLogger().severe("[TaczBridge] Failed to reload attachments.yml; keeping previous snapshot: "
                    + e.getMessage());
            return false;
        }
    }
}
