package cn.yaoguang.taczbridge.item;

import cn.yaoguang.csgoarena.port.WeaponGiverPort;
import cn.yaoguang.taczbridge.objective.C4Variant;
import com.google.gson.JsonObject;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Creates <em>vanilla proxy gun</em> items for the TACZServerBridge plugin.
 *
 * <h3>Design</h3>
 * Instead of giving players real TACZ gun items (whose registry IDs are unknown
 * to Paper/Folia and cause decoder errors), the server gives players a vanilla
 * {@code minecraft:paper} whose {@code minecraft:custom_data} contains the same
 * NBT keys as a real TACZ gun:
 *
 * <pre>
 *   TaczBridgeProxy : 1b               ← marker recognised by VanillaProxyGun
 *   GunId           : "tacz:ak47"      ← GunItemDataAccessor.GUN_ID_TAG
 *   GunFireMode     : "AUTO"           ← GunItemDataAccessor.GUN_FIRE_MODE_TAG
 *   GunCurrentAmmoCount : 30           ← GunItemDataAccessor.GUN_CURRENT_AMMO_COUNT_TAG
 *   HasBulletInBarrel   : false        ← GunItemDataAccessor.GUN_HAS_BULLET_IN_BARREL
 *   GunDisplayId    : "tacz:default"   ← GunItemDataAccessor.GUN_DISPLAY_ID_TAG (optional)
 * </pre>
 *
 * <p>The Fabric mod's {@code IGun#getIGunOrNull} detects the marker and returns
 * {@code VanillaProxyGun.INSTANCE}, so all existing accessors (getGunId,
 * getFireMode, getCurrentAmmoCount, …) work without modification.
 *
 * <p>The {@code minecraft:custom_model_data} component drives the client-side
 * resource pack model override so the item renders as the correct gun.
 *
 * <h3>Item JSON format (MC 26.x / 1.21.4+)</h3>
 * <pre>
 * {
 *   "id": "minecraft:paper",
 *   "count": 1,
 *   "components": {
 *     "minecraft:custom_data": { "TaczBridgeProxy":1, "GunId":"tacz:ak47", … },
 *     "minecraft:custom_model_data": { "floats": [1001.0] }
 *   }
 * }
 * </pre>
 */
@SuppressWarnings("UnstableApiUsage")
public final class ProxyGunFactory {

    public static final String PROXY_TYPE_TAG = "TaczBridgeProxyType";
    public static final String TYPE_GUN = "gun";
    public static final String TYPE_ATTACHMENT = "attachment";
    public static final String TYPE_AMMO = "ammo";
    public static final String TYPE_MELEE = "melee";
    public static final String TYPE_THROWABLE = "throwable";
    public static final String TYPE_BLOCK = "block";
    public static final String MELEE_ID_TAG = "LRTacticalMeleeId";
    public static final String UPSTREAM_MELEE_ID_TAG = "MeleeWeaponId";
    public static final String THROWABLE_ID_TAG = "LRTacticalThrowableId";
    public static final String UPSTREAM_THROWABLE_ID_TAG = "ThrowableId";
    public static final String ATTACHMENT_ID_TAG = "AttachmentId";
    public static final String ATTACHMENT_LOCK_TAG = "AttachmentLock";
    public static final String GUN_INSTANCE_ID_TAG = "GunInstanceId";
    public static final String YG_METADATA_TAG = "YGMetadata";
    public static final org.bukkit.NamespacedKey PROXY_GUN_KEY = new org.bukkit.NamespacedKey("taczbridge", "proxy_gun");
    public static final org.bukkit.NamespacedKey ARENA_KIT_KEY = new org.bukkit.NamespacedKey(
            WeaponGiverPort.ARENA_KIT_NAMESPACE, WeaponGiverPort.ARENA_KIT_KEY);
    private static final String ATTACHMENT_BASE = "Attachment";

    private static final Logger LOGGER = Logger.getLogger("TACZServerBridge");

    private ProxyGunFactory() {}

    // ── Pack built-in attachments ────────────────────────────────────────────

    /** gunId -> the pack's built-in attachment per slot; set by the plugin once metadata is loaded. */
    private static volatile java.util.function.Function<String, Map<AttachmentMetadataStore.Type, String>>
            builtinLookup = gunId -> Map.of();

    public static void setBuiltinLookup(
            java.util.function.Function<String, Map<AttachmentMetadataStore.Type, String>> lookup) {
        builtinLookup = lookup == null ? gunId -> Map.of() : lookup;
    }

    /**
     * A newly made gun comes with what its pack builds into it (an AWP's scope, an M4A1-S's
     * silencer): every slot the state leaves empty is filled with the pack's built-in part.
     * The client only shows and uses attachments the server wrote, so without this such guns
     * have no sight at all.
     */
    public static ProxyItemReader.ProxyState withBuiltins(ProxyItemReader.ProxyState state) {
        if (state == null) return null;
        Map<AttachmentMetadataStore.Type, String> builtins = builtinLookup.apply(state.gunId());
        if (builtins == null || builtins.isEmpty()) return state;
        ProxyItemReader.ProxyState result = state;
        for (var entry : builtins.entrySet()) {
            if (result.attachment(entry.getKey()) != null) continue;
            result = result.withAttachment(entry.getKey(), new ProxyItemReader.AttachmentState(
                    entry.getValue(), attachmentItemSnbt(entry.getValue())), result.ammo());
        }
        return result;
    }

    // ── Public API ───────────────────────────────────────────────────────────

    /**
     * Creates a proxy gun item for the given parameters.
     *
     * @param gunId          TACZ gun resource ID, e.g. {@code "tacz:ak47"}
     * @param ammoCount      current magazine ammo count
     * @param fireMode       fire mode string matching TACZ FireMode enum name
     *                       ({@code "AUTO"}, {@code "SEMI"}, {@code "BURST"})
     * @param bulletInBarrel whether there is a round in the chamber
     * @param customModelData resource-pack {@code custom_model_data} float value
     *                        that selects the gun model in the client resource pack
     * @return a {@code minecraft:paper} ItemStack configured as a proxy gun,
     *         or {@code null} if item creation failed
     */
    public static ItemStack create(String gunId,
                                   int ammoCount,
                                   String fireMode,
                                   boolean bulletInBarrel,
                                   float customModelData) {
        return create(gunId, ammoCount, fireMode, bulletInBarrel, customModelData, null);
    }

    /**
     * Creates a proxy gun item with an explicit display ID (skin override).
     *
     * @param displayId TACZ gun display ID, e.g. {@code "tacz:ak47_default"};
     *                  pass {@code null} to use the mod's default skin
     */
    public static ItemStack create(String gunId,
                                   int ammoCount,
                                   String fireMode,
                                   boolean bulletInBarrel,
                                   float customModelData,
                                   String displayId) {
        return create(gunId, ammoCount, fireMode, bulletInBarrel,
                customModelData, displayId, 1);
    }

    public static ItemStack create(String gunId,
                                   int ammoCount,
                                   String fireMode,
                                   boolean bulletInBarrel,
                                   float customModelData,
                                   String displayId,
                                   int count) {
        try {
            ProxyItemReader.ProxyState state = withBuiltins(new ProxyItemReader.ProxyState(
                    gunId, UUID.randomUUID().toString(), ammoCount, fireMode,
                    bulletInBarrel, displayId, false, java.util.Map.of()));
            return deserializeFromJson(buildGunItemJson(state, customModelData, count));
        } catch (Exception e) {
            LOGGER.warning("[TaczBridge] Failed to create proxy gun item for "
                    + gunId + ": " + e.getMessage());
            return null;
        }
    }

    public static ItemStack create(ProxyItemReader.ProxyState state,
                                   float customModelData, int count) {
        return create(state, customModelData, count, null);
    }

    public static ItemStack create(ProxyItemReader.ProxyState state,
                                   float customModelData, int count,
                                   ItemStack previous) {
        try {
            ItemStack item = deserializeFromJson(buildGunItemJson(state, customModelData, count));
            if (item != null && previous != null) {
                copyYgMetadata(previous, item);
            }
            if (item != null && !state.enchantments().isEmpty()) {
                applyEnchantments(item, state.enchantments());
                applyVisibleGunEnchantLore(item, state.enchantments());
            }
            return item;
        } catch (Exception e) {
            LOGGER.warning("[TaczBridge] Failed to rebuild proxy gun item for "
                    + state.gunId() + ": " + e.getMessage());
            return null;
        }
    }

    /** In a match every gun has its own reserve, also when two guns fire the same ammo. */
    public static final String AMMO_GUN_TAG = "ForGun";

    public static ItemStack createAmmo(String ammoId, int count) {
        return createAmmo(ammoId, count, null);
    }

    /** @param gunId the only gun these rounds are for, or null for every gun with this ammo */
    public static ItemStack createAmmo(String ammoId, int count, String gunId) {
        try {
            String snbt = "{TaczBridgeProxy:1b," + PROXY_TYPE_TAG + ":\"" + TYPE_AMMO
                    + "\",AmmoId:\"" + escapeSnbt(ammoId) + "\""
                    + (gunId == null ? "" : "," + AMMO_GUN_TAG + ":\"" + escapeSnbt(gunId) + "\"") + "}";
            ItemStack item = deserializeFromJson(buildBaseItemJson(snbt, count, null));
            applyDisplayName(item, readableProxyName(TYPE_AMMO, ammoId));
            return item;
        } catch (Exception e) {
            LOGGER.warning("[TaczBridge] Failed to create ammo proxy for " + ammoId + ": " + e.getMessage());
            return null;
        }
    }

    public static ItemStack createAttachment(String attachmentId, int count) {
        return createTypedItem(TYPE_ATTACHMENT, ATTACHMENT_ID_TAG, attachmentId, count);
    }

    public static String attachmentItemSnbt(String attachmentId) {
        return attachmentItemSnbt(attachmentId, 0);
    }

    public static String attachmentItemSnbt(String attachmentId, int zoomNumber) {
        StringBuilder customData = new StringBuilder("{");
        customData.append(ATTACHMENT_ID_TAG).append(":\"").append(escapeSnbt(attachmentId)).append("\"");
        if (zoomNumber > 0) customData.append(",ZoomNumber:").append(zoomNumber);
        customData.append("}");
        return "{count:1,id:\"tacz:attachment\",components:{\"minecraft:custom_data\":"
                + customData + "}}";
    }

    /** @return the same attachment with this colour of its laser */
    public static String withLaserColor(String itemSnbt, int color) {
        String bare = itemSnbt.replaceAll(",LaserColor:-?\\d+", "").replaceAll("LaserColor:-?\\d+,", "");
        int id = bare.indexOf(ATTACHMENT_ID_TAG + ":");
        return id < 0 ? itemSnbt : bare.substring(0, id) + "LaserColor:" + (color & 0xFFFFFF) + "," + bare.substring(id);
    }

    /** @return the colour somebody chose, or -1 */
    public static int laserColor(String itemSnbt) {
        var found = java.util.regex.Pattern.compile("LaserColor:(-?\\d+)").matcher(itemSnbt == null ? "" : itemSnbt);
        return found.find() ? (int) Long.parseLong(found.group(1)) & 0xFFFFFF : -1;
    }

    public static String attachmentKey(AttachmentMetadataStore.Type type) {
        return ATTACHMENT_BASE + type.name();
    }

    public static ItemStack createWorkbench(String logicalId, String workbenchType, int count) {
        try {
            String snbt = "{TaczBridgeProxy:1b," + PROXY_TYPE_TAG + ":\"" + TYPE_BLOCK
                    + "\",BlockId:\"" + escapeSnbt(logicalId) + "\",WorkbenchType:\""
                    + escapeSnbt(workbenchType) + "\"}";
            ItemStack item = deserializeFromJson(buildBaseItemJson(snbt, count, null));
            applyDisplayName(item, workbenchDisplayName(logicalId, workbenchType));
            return item;
        } catch (Exception e) {
            LOGGER.warning("[TaczBridge] Failed to create workbench proxy for "
                    + logicalId + ": " + e.getMessage());
            return null;
        }
    }

    public static ItemStack createMelee(String meleeId, int count) {
        return createTypedItem(TYPE_MELEE, MELEE_ID_TAG, meleeId, count);
    }

    public static ItemStack createThrowable(String throwableId, int count) {
        String canonicalId = ProxyItemReader.canonicalThrowableId(throwableId);
        return canonicalId == null ? null
                : createTypedItem(TYPE_THROWABLE, THROWABLE_ID_TAG, canonicalId, count);
    }

    private static ItemStack createTypedItem(String type, String idTag, String id, int count) {
        try {
            ItemStack item = deserializeFromJson(buildTypedItemJson(type, idTag, id, count));
            applyDisplayName(item, readableProxyName(type, id));
            return item;
        } catch (Exception e) {
            LOGGER.warning("[TaczBridge] Failed to create " + type + " proxy for "
                    + id + ": " + e.getMessage());
            return null;
        }
    }

    /** Marks an Arena-issued kit item. Workbench crafts must not call this. */
    public static void markArenaKit(ItemStack item) {
        if (item == null) return;
        org.bukkit.inventory.meta.ItemMeta meta = item.getItemMeta();
        if (meta == null) return;
        meta.getPersistentDataContainer().set(ARENA_KIT_KEY, org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
    }

    public static boolean isArenaKitItem(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return false;
        org.bukkit.inventory.meta.ItemMeta meta = item.getItemMeta();
        return meta != null && meta.getPersistentDataContainer().has(ARENA_KIT_KEY, org.bukkit.persistence.PersistentDataType.BYTE);
    }

    /**
     * Convenience: give a proxy gun to {@code player}, placing it into the
     * first available hotbar slot (or the main-hand slot if the hotbar is full).
     *
     * @return {@code true} if the item was successfully created and added
     */
    public static boolean giveGun(Player player,
                                  String gunId,
                                  int ammoCount,
                                  String fireMode,
                                  boolean bulletInBarrel,
                                  float customModelData) {
        ItemStack item = create(gunId, ammoCount, fireMode, bulletInBarrel, customModelData);
        if (item == null) return false;
        player.getInventory().addItem(item);
        return true;
    }

    // ── Internal helpers ────────────────────────────────────────────────────

    private static JsonObject buildGunItemJson(ProxyItemReader.ProxyState state,
                                               float customModelData, int count) {
        StringBuilder snbt = new StringBuilder("{");
        snbt.append("TaczBridgeProxy:1b");
        snbt.append(",").append(PROXY_TYPE_TAG).append(":\"").append(TYPE_GUN).append("\"");
        snbt.append(",GunId:\"").append(escapeSnbt(state.gunId())).append("\"");
        if (state.instanceId() != null && !state.instanceId().isEmpty()) {
            snbt.append(",").append(GUN_INSTANCE_ID_TAG).append(":\"")
                    .append(escapeSnbt(state.instanceId())).append("\"");
        }
        snbt.append(",GunFireMode:\"").append(escapeSnbt(state.fireMode())).append("\"");
        snbt.append(",GunCurrentAmmoCount:").append(Math.max(0, state.ammo()));
        snbt.append(",HasBulletInBarrel:").append(state.bulletInBarrel() ? "1b" : "0b");
        snbt.append(",").append(ATTACHMENT_LOCK_TAG).append(":")
                .append(state.attachmentLock() ? "1b" : "0b");
        snbt.append(",GunDurability:").append(state.durability());
        snbt.append(",GunMaxDurability:").append(state.maxDurability());
        if (!state.enchantments().isEmpty()) {
            snbt.append(",").append(ProxyItemReader.ENCHANTMENTS_TAG).append(":{");
            boolean first = true;
            for (var entry : state.enchantments().entrySet()) {
                if (!first) snbt.append(',');
                first = false;
                String key = entry.getKey();
                int colon = key.indexOf(':');
                String path = colon >= 0 ? key.substring(colon + 1) : key;
                snbt.append(path).append(':').append(Math.min(255, Math.max(1, entry.getValue())));
            }
            snbt.append('}');
        }
        if (state.displayId() != null && !state.displayId().equals(state.gunId())) {
            snbt.append(",GunDisplayId:\"").append(escapeSnbt(state.displayId())).append("\"");
        }
        for (AttachmentMetadataStore.Type type : AttachmentMetadataStore.Type.values()) {
            ProxyItemReader.AttachmentState attachment = state.attachment(type);
            if (attachment != null) {
                snbt.append(",").append(attachmentKey(type)).append(":")
                        .append(attachment.itemStackSnbt());
            }
        }
        snbt.append("}");

        JsonObject cmdData = new JsonObject();
        com.google.gson.JsonArray floats = new com.google.gson.JsonArray();
        floats.add(customModelData);
        cmdData.add("floats", floats);
        return buildBaseItemJson(snbt.toString(), count, cmdData);
    }

    public static void applyEnchantments(ItemStack item, Map<String, Integer> enchantments) {
        if (item == null || enchantments == null || enchantments.isEmpty()) return;
        for (var entry : enchantments.entrySet()) {
            org.bukkit.NamespacedKey key = org.bukkit.NamespacedKey.fromString(entry.getKey());
            org.bukkit.enchantments.Enchantment enchantment = key == null ? null
                    : org.bukkit.enchantments.Enchantment.getByKey(key);
            if (enchantment != null && ProxyItemReader.isAllowedGunEnchantment(entry.getKey())) {
                item.addUnsafeEnchantment(enchantment, Math.min(255, Math.max(1, entry.getValue())));
            }
        }
    }

    private static void copyYgMetadata(ItemStack source, ItemStack target) {
        if (source == null || target == null || !source.hasItemMeta()) return;
        org.bukkit.inventory.meta.ItemMeta sourceMeta = source.getItemMeta();
        org.bukkit.inventory.meta.ItemMeta targetMeta = target.getItemMeta();
        if (sourceMeta == null || targetMeta == null) return;
        if (sourceMeta.hasLore()) targetMeta.setLore(sourceMeta.getLore());
        var sourcePdc = sourceMeta.getPersistentDataContainer();
        var targetPdc = targetMeta.getPersistentDataContainer();
        try {
            for (org.bukkit.NamespacedKey key : sourcePdc.getKeys()) {
                if (isYgKey(key)) copyPdcByStoredType(sourcePdc, targetPdc, key);
            }
            copyPdcByStoredType(sourcePdc, targetPdc, ARENA_KIT_KEY);
            targetPdc.set(PROXY_GUN_KEY, org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
            target.setItemMeta(targetMeta);
        } catch (RuntimeException error) {
            LOGGER.warning("[TaczBridge] Skipped YG metadata copy while rebuilding proxy gun: "
                    + error.getMessage());
        }
        if (isArenaKitItem(source)) markArenaKit(target);
    }

    private static boolean isYgKey(org.bukkit.NamespacedKey key) {
        return "ygenchantforge".equals(key.getNamespace())
                || "yg_smf".equals(key.getNamespace())
                || ARENA_KIT_KEY.equals(key);
    }

    /**
     * Paper throws {@code The found tag instance (ByteTag) cannot store String}
     * if {@code get(key, STRING)} is called on a BYTE key such as {@code yg_arena:kit}.
     * Probe with {@code has(type)} first and copy only the stored type.
     */
    static void copyPdcByStoredType(org.bukkit.persistence.PersistentDataContainer source,
                                    org.bukkit.persistence.PersistentDataContainer target,
                                    org.bukkit.NamespacedKey key) {
        if (source == null || target == null || key == null) return;
        if (source.has(key, org.bukkit.persistence.PersistentDataType.STRING)) {
            String value = source.get(key, org.bukkit.persistence.PersistentDataType.STRING);
            if (value != null) target.set(key, org.bukkit.persistence.PersistentDataType.STRING, value);
            return;
        }
        if (source.has(key, org.bukkit.persistence.PersistentDataType.INTEGER)) {
            Integer value = source.get(key, org.bukkit.persistence.PersistentDataType.INTEGER);
            if (value != null) target.set(key, org.bukkit.persistence.PersistentDataType.INTEGER, value);
            return;
        }
        if (source.has(key, org.bukkit.persistence.PersistentDataType.LONG)) {
            Long value = source.get(key, org.bukkit.persistence.PersistentDataType.LONG);
            if (value != null) target.set(key, org.bukkit.persistence.PersistentDataType.LONG, value);
            return;
        }
        if (source.has(key, org.bukkit.persistence.PersistentDataType.BYTE)) {
            Byte value = source.get(key, org.bukkit.persistence.PersistentDataType.BYTE);
            if (value != null) target.set(key, org.bukkit.persistence.PersistentDataType.BYTE, value);
        }
    }

    private static void applyVisibleGunEnchantLore(ItemStack item, Map<String, Integer> enchantments) {
        if (item == null || enchantments == null || enchantments.isEmpty()) return;
        org.bukkit.inventory.meta.ItemMeta meta = item.getItemMeta();
        if (meta == null) return;
        meta.getPersistentDataContainer().set(PROXY_GUN_KEY, org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
        java.util.List<String> lore = meta.hasLore() ? new java.util.ArrayList<>(meta.getLore()) : new java.util.ArrayList<>();
        lore.removeIf(line -> line != null && stripColors(line).startsWith("枪械魔咒"));
        StringBuilder line = new StringBuilder("§b枪械魔咒: ");
        boolean first = true;
        for (var entry : enchantments.entrySet()) {
            if (!first) line.append("§7, ");
            first = false;
            line.append("§f").append(enchantDisplayName(entry.getKey())).append(' ').append(entry.getValue());
        }
        lore.add(line.toString());
        meta.setLore(lore);
        item.setItemMeta(meta);
    }

    private static String stripColors(String value) {
        return value == null ? "" : value.replaceAll("§.", "");
    }

    private static String enchantDisplayName(String key) {
        return switch (key) {
            case "minecraft:mending" -> "经验修补";
            case "minecraft:power" -> "力量";
            case "minecraft:projectile_protection" -> "弹射物保护";
            default -> key;
        };
    }

    private static String readableProxyName(String type, String id) {
        // Not in the generated name table (it has no index file of its own).
        if (TYPE_THROWABLE.equals(type) && C4Variant.isDestroy(id)) return C4Variant.DESTROY_DISPLAY_NAME;
        String localized = ProxyItemNames.get(type, id);
        if (localized != null && !localized.isBlank()) return localized;
        String value = id == null ? "未知" : id;
        int colon = value.indexOf(':');
        String path = colon >= 0 ? value.substring(colon + 1) : value;
        path = path.replace('/', ' ').replace('_', ' ').replace('-', ' ');
        String label = switch (type) {
            case TYPE_ATTACHMENT -> "配件";
            case TYPE_AMMO -> "弹药";
            case TYPE_MELEE -> "近战武器";
            case TYPE_THROWABLE -> "投掷物";
            default -> "TACZ物品";
        };
        return label + " " + path;
    }
    private static String workbenchDisplayName(String logicalId, String physicalType) {
        String id = logicalId == null ? "" : logicalId.toLowerCase(java.util.Locale.ROOT);
        if (id.endsWith(":gun_smith_table") || "tacz:gun_smith_table".equals(id)) return "TACZ 枪械工作台";
        if (id.endsWith(":ammo_workbench") || "tacz:workbench_a".equals(physicalType)) return "TACZ 弹药工作台";
        if (id.endsWith(":attachment_workbench") || "tacz:workbench_c".equals(physicalType)) return "TACZ 配件工作台";
        if ("tacz:workbench_b".equals(physicalType)) return "TACZ 综合工作台";
        int colon = id.indexOf(':');
        String namespace = colon > 0 ? id.substring(0, colon) : "tacz";
        String path = colon > 0 ? id.substring(colon + 1) : id;
        return "TACZ " + namespace + " 工作台 (" + path + ")";
    }

    private static JsonObject buildTypedItemJson(String type, String idTag, String id, int count) {
        String snbt = "{TaczBridgeProxy:1b," + PROXY_TYPE_TAG + ":\""
                + escapeSnbt(type) + "\"," + idTag + ":\"" + escapeSnbt(id) + "\"}";
        return buildBaseItemJson(snbt, count, null);
    }

    /**
     * Moves a legacy proxy item's {@code custom_name} onto {@code item_name}.
     * Anything that is not renamed paper returns before NBT is touched.
     */
    public static void preferItemName(ItemStack item) {
        if (item == null || item.getType() != Material.PAPER || !item.hasItemMeta()) return;
        org.bukkit.inventory.meta.ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasCustomName()) return;
        if (!ProxyItemReader.carriesDisplayIdentity(item)) return;
        if (!meta.hasItemName()) {
            String legacy = meta.getDisplayName();
            if (legacy != null && !legacy.isEmpty()) meta.setItemName(legacy);
        }
        meta.customName(null);
        item.setItemMeta(meta);
    }

    public static void applyDisplayName(ItemStack item, String displayName) {
        if (item == null || displayName == null || displayName.isEmpty()) return;
        try {
            org.bukkit.inventory.meta.ItemMeta meta = item.getItemMeta();
            if (meta == null) return;
            // item_name still shows in the tooltip and death messages.
            // custom_name is what PlayerInv treats as a warehouse voucher, so it must stay unset.
            meta.setItemName(displayName);
            meta.customName(null);
            item.setItemMeta(meta);
        } catch (Exception e) {
            LOGGER.warning("[TaczBridge] Failed to set display name for gun item: " + e.getMessage());
        }
    }

    private static JsonObject buildBaseItemJson(
            String customDataSnbt, int count, JsonObject customModelData) {
        JsonObject components = new JsonObject();
        components.addProperty("minecraft:custom_data", customDataSnbt);
        if (customModelData != null) {
            components.add("minecraft:custom_model_data", customModelData);
        }

        JsonObject item = new JsonObject();
        item.addProperty("id", "minecraft:paper");
        item.addProperty("count", clampCount(count));
        item.add("components", components);
        return item;
    }

    private static int clampCount(int count) {
        return Math.max(1, Math.min(64, count));
    }

    /**
     * Delegates to Paper's {@code UnsafeValues.deserializeItemFromJson}. The item is written the way this server
     * writes its own: with the version of an older one every item went through the upgrade of old worlds, and
     * the first of them after a start held its region up for seconds.
     */
    @SuppressWarnings("deprecation")
    private static ItemStack deserializeFromJson(JsonObject json) {
        json.addProperty("DataVersion", Bukkit.getUnsafe().getDataVersion());
        return Bukkit.getUnsafe().deserializeItemFromJson(json);
    }

    /**
     * Escapes a string for embedding inside an SNBT quoted string.
     * Only {@code "} and {@code \} need escaping in SNBT.
     */
    private static String escapeSnbt(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
