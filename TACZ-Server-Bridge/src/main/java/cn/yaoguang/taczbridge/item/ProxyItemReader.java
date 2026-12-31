package cn.yaoguang.taczbridge.item;

import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 通过 NMS 反射读取 vanilla ItemStack 上 {@code minecraft:custom_data} 内的
 * TaczBridgeProxy 字段（GunId 等）。
 *
 * <p>Bukkit 未稳定暴露 custom_data 组件，故沿用 {@code CreativeSlotListener}
 * 中已验证的反射链：{@code CraftItemStack.handle -> DataComponents.CUSTOM_DATA
 * -> CustomData.copyTag() -> CompoundTag}。此类把该逻辑抽出为可复用工具，
 * 供服务端开火命中判定读取“手中枪”的 GunId，以及**服务端权威弹药**
 * （开火扣弹 / 换弹补弹）读取当前弹匣状态。
 */
public final class ProxyItemReader {

    public static final String C4_ID = "lrtactical:c4";
    /** C4 variant that also destroys terrain. Same item behaviour as {@link #C4_ID}. */
    public static final String C4_DESTROY_ID = "lrtactical:c4_destroy";
    public static final String LEGACY_C4_ID = "lrtactical:test_c4";
    public static final String ENCHANTMENTS_TAG = "YGEnchantments";
    private static volatile Field handleField;
    private static volatile Object customDataType;
    private static volatile boolean customDataResolved;
    private static volatile Method itemGetMethod;
    private static volatile Method copyTagMethod;

    private static final Map<String, String> ALLOWED_ENCHANTMENTS = Map.of(
            "minecraft:mending", "mending",
            "minecraft:power", "power",
            "minecraft:projectile_protection", "projectile_protection");

    public static boolean isAllowedGunEnchantment(String key) {
        return key != null && ALLOWED_ENCHANTMENTS.containsKey(key.toLowerCase(Locale.ROOT));
    }

    public static Map<String, Integer> allowedEnchantments(ItemStack item) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (item != null && item.hasItemMeta()) {
            for (Map.Entry<Enchantment, Integer> entry : item.getEnchantments().entrySet()) {
                String key = entry.getKey().getKey().toString().toLowerCase(Locale.ROOT);
                if (isAllowedGunEnchantment(key) && entry.getValue() > 0) {
                    result.put(key, Math.min(255, entry.getValue()));
                }
            }
        }
        return Map.copyOf(result);
    }

    private static Map<String, Integer> readAllowedEnchantments(Object tag, ItemStack item) {
        Map<String, Integer> result = new LinkedHashMap<>(allowedEnchantments(item));
        String encoded = getCompoundSnbt(tag, ENCHANTMENTS_TAG);
        if (encoded != null) {
            for (String entry : encoded.replace("{", "").replace("}", "").split(",")) {
                int colon = entry.indexOf(':');
                if (colon <= 0) continue;
                String path = entry.substring(0, colon).trim();
                int level = getIntText(entry.substring(colon + 1).trim(), 0);
                String key = "minecraft:" + path.toLowerCase(Locale.ROOT);
                if (isAllowedGunEnchantment(key) && level > 0) {
                    result.put(key, Math.min(255, level));
                }
            }
        }
        return Map.copyOf(result);
    }

    private static int getIntText(String value, int fallback) {
        try { return Integer.parseInt(value.replaceAll("[^0-9-]", "")); }
        catch (NumberFormatException ignored) { return fallback; }
    }

    public static boolean isProxyGun(@Nullable ItemStack item) {
        return readGunId(item) != null;
    }

    /**
     * One custom-data read covering a typed proxy, an untyped legacy gun, or a
     * throwable that has no proxy marker. Right-click name migration uses this
     * instead of three separate reads.
     */
    public static boolean carriesDisplayIdentity(@Nullable ItemStack item) {
        Object tag = readCustomDataTag(item);
        if (tag == null) return false;
        if (containsKey(tag, "TaczBridgeProxy")) {
            if (getString(tag, ProxyGunFactory.PROXY_TYPE_TAG) != null) return true;
            String gunId = getString(tag, "GunId");
            return gunId != null && !gunId.isEmpty();
        }
        String id = getString(tag, ProxyGunFactory.THROWABLE_ID_TAG);
        if (id == null) id = getString(tag, ProxyGunFactory.UPSTREAM_THROWABLE_ID_TAG);
        return canonicalThrowableId(id) != null;
    }

    public static @Nullable String readProxyType(@Nullable ItemStack item) {
        Object tag = readProxyTag(item);
        return tag == null ? null : getString(tag, ProxyGunFactory.PROXY_TYPE_TAG);
    }

    public static @Nullable String readAmmoId(@Nullable ItemStack item) {
        Object tag = readTypedTag(item, ProxyGunFactory.TYPE_AMMO);
        return tag == null ? null : getString(tag, "AmmoId");
    }

    /** Whether these are rounds this gun can take: of its ammo, and not the reserve of another gun. */
    public static boolean isAmmoFor(@Nullable ItemStack item, String ammoId, String gunId) {
        Object tag = readTypedTag(item, ProxyGunFactory.TYPE_AMMO);
        return tag != null && fits(getString(tag, "AmmoId"), getString(tag, ProxyGunFactory.AMMO_GUN_TAG), ammoId, gunId);
    }

    /** How many rounds for this gun lie in the inventory. */
    public static int countAmmo(org.bukkit.inventory.PlayerInventory inventory, @Nullable String ammoId, String gunId) {
        if (ammoId == null) return 0;
        int rounds = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack item = inventory.getItem(slot);
            if (isAmmoFor(item, ammoId, gunId)) rounds += item.getAmount();
        }
        return rounds;
    }

    static boolean fits(@Nullable String ammoId, @Nullable String forGun, String wantedAmmo, String gunId) {
        return wantedAmmo.equals(ammoId) && (forGun == null || forGun.isEmpty() || forGun.equals(gunId));
    }

    /** The gun these rounds are the reserve of, or null. */
    public static @Nullable String readAmmoGun(@Nullable ItemStack item) {
        Object tag = readTypedTag(item, ProxyGunFactory.TYPE_AMMO);
        return tag == null ? null : getString(tag, ProxyGunFactory.AMMO_GUN_TAG);
    }

    public static @Nullable String readMeleeId(@Nullable ItemStack item) {
        Object tag = readTypedTag(item, ProxyGunFactory.TYPE_MELEE);
        if (tag == null) return null;
        String id = getString(tag, ProxyGunFactory.MELEE_ID_TAG);
        return id != null ? id : getString(tag, ProxyGunFactory.UPSTREAM_MELEE_ID_TAG);
    }

    public static @Nullable String readThrowableId(@Nullable ItemStack item) {
        Object tag = readTypedTag(item, ProxyGunFactory.TYPE_THROWABLE);
        if (tag == null) {
            tag = readCustomDataTag(item);
            if (tag == null || containsKey(tag, "TaczBridgeProxy")) return null;
        }
        String id = getString(tag, ProxyGunFactory.THROWABLE_ID_TAG);
        if (id == null) id = getString(tag, ProxyGunFactory.UPSTREAM_THROWABLE_ID_TAG);
        return canonicalThrowableId(id);
    }

    public static @Nullable String canonicalThrowableId(@Nullable String id) {
        String normalized = GunIdResolver.normalize(id);
        if (LEGACY_C4_ID.equals(normalized)) return C4_ID;
        return normalized.isEmpty() ? null : normalized;
    }

    /**
     * 服务端权威弹药所需的手中代理枪状态快照。
     *
     * @param gunId          形如 {@code "tacz:ak47"}
     * @param instanceId     代理枪稳定实例标识；旧物品可能为 {@code null}
     * @param ammo           当前弹匣内子弹数（{@code GunCurrentAmmoCount}）
     * @param fireMode       开火模式字符串（{@code "AUTO"/"SEMI"/"BURST"}）
     * @param bulletInBarrel 膛内是否有一发（{@code HasBulletInBarrel}）
     * @param displayId      皮肤显示 ID（可能为 {@code null}）
     */
    public record AttachmentState(String id, String itemStackSnbt, int zoomNumber) {
        public AttachmentState(String id, String itemStackSnbt) {
            this(id, itemStackSnbt, 0);
        }
    }

    public record ProxyState(String gunId, @Nullable String instanceId,
                             int ammo, String fireMode,
                             boolean bulletInBarrel, @Nullable String displayId,
                             boolean attachmentLock,
                             Map<AttachmentMetadataStore.Type, AttachmentState> attachments,
                             Map<String, Integer> enchantments,
                             int durability, int maxDurability) {
        public ProxyState(String gunId, @Nullable String instanceId, int ammo, String fireMode,
                          boolean bulletInBarrel, @Nullable String displayId, boolean attachmentLock,
                          Map<AttachmentMetadataStore.Type, AttachmentState> attachments) {
            this(gunId, instanceId, ammo, fireMode, bulletInBarrel, displayId, attachmentLock,
                    attachments, Map.of(), 0, 1000);
        }

        public ProxyState(String gunId, @Nullable String instanceId, int ammo, String fireMode,
                          boolean bulletInBarrel, @Nullable String displayId, boolean attachmentLock,
                          Map<AttachmentMetadataStore.Type, AttachmentState> attachments,
                          int durability, int maxDurability) {
            this(gunId, instanceId, ammo, fireMode, bulletInBarrel, displayId, attachmentLock,
                    attachments, Map.of(), durability, maxDurability);
        }

        public ProxyState {
            maxDurability = Math.max(1, maxDurability);
            durability = Math.max(0, Math.min(durability, maxDurability));
            attachments = Map.copyOf(attachments);
            Map<String, Integer> clean = new LinkedHashMap<>();
            enchantments.forEach((key, level) -> {
                String normalized = key.toLowerCase(Locale.ROOT);
                if (isAllowedGunEnchantment(normalized) && level != null && level > 0) {
                    clean.put(normalized, Math.min(255, level));
                }
            });
            enchantments = Map.copyOf(clean);
        }

        public boolean exhausted() {
            return durability >= maxDurability;
        }

        public ProxyState withDurability(int value) {
            return new ProxyState(gunId, instanceId, ammo, fireMode, bulletInBarrel, displayId,
                    attachmentLock, attachments, enchantments, value, maxDurability);
        }

        public ProxyState withFireMode(String value) {
            return new ProxyState(gunId, instanceId, ammo, value, bulletInBarrel, displayId,
                    attachmentLock, attachments, enchantments, durability, maxDurability);
        }

        public @Nullable AttachmentState attachment(AttachmentMetadataStore.Type type) {
            return attachments.get(type);
        }

        public ProxyState withAttachment(AttachmentMetadataStore.Type type,
                                         @Nullable AttachmentState attachment,
                                         int newAmmo) {
            // EnumMap(Map) 构造器要求源 map 非空（否则无法推断 key 类型）；
            // 若枪尚未装任何配件，attachments 是不可变空 map，必须用 Class 版构造器。
            Map<AttachmentMetadataStore.Type, AttachmentState> copy =
                    attachments.isEmpty()
                            ? new EnumMap<>(AttachmentMetadataStore.Type.class)
                            : new EnumMap<>(attachments);
            if (attachment == null) copy.remove(type); else copy.put(type, attachment);
            return new ProxyState(gunId, instanceId, Math.max(0, newAmmo), fireMode,
                    bulletInBarrel, displayId, attachmentLock, copy, enchantments, durability, maxDurability);
        }
    }

    public static @Nullable AttachmentState readAttachment(@Nullable ItemStack item) {
        Object tag = readTypedTag(item, ProxyGunFactory.TYPE_ATTACHMENT);
        if (tag == null) return null;
        String id = getString(tag, ProxyGunFactory.ATTACHMENT_ID_TAG);
        int zoomNumber = getIntOr(tag, "ZoomNumber", 0);
        return id == null ? null : new AttachmentState(id, ProxyGunFactory.attachmentItemSnbt(id, zoomNumber), zoomNumber);
    }

    public static @Nullable String readAttachmentType(@Nullable ItemStack item) {
        Object tag = readTypedTag(item, ProxyGunFactory.TYPE_ATTACHMENT);
        return tag == null ? null : getString(tag, "AttachmentType");
    }

    public static @Nullable String readAttachmentId(@Nullable ItemStack item) {
        Object tag = readTypedTag(item, ProxyGunFactory.TYPE_ATTACHMENT);
        return tag == null ? null : getString(tag, ProxyGunFactory.ATTACHMENT_ID_TAG);
    }
    /**
     * 返回其 {@code GunId}；否则返回 {@code null}。
     */
    public static @Nullable String readGunId(@Nullable ItemStack item) {
        ProxyState s = readState(item);
        return s == null ? null : s.gunId();
    }

    /**
     * 若 {@code item} 是携带 {@code TaczBridgeProxy} 标记的 paper 代理且含
     * {@code BlockId} 字段（工作台方块代理），返回 {@code BlockId} 值；否则返回 {@code null}。
     */
    public static @Nullable String readBlockId(@Nullable ItemStack item) {
        Object tag = readProxyTag(item);
        if (tag == null) return null;
        String type = getString(tag, ProxyGunFactory.PROXY_TYPE_TAG);
        if (type != null && !ProxyGunFactory.TYPE_BLOCK.equals(type)) return null;
        return getString(tag, "BlockId");
    }

    public static @Nullable String readWorkbenchType(@Nullable ItemStack item) {
        Object tag = readProxyTag(item);
        if (tag == null) return null;
        String type = getString(tag, ProxyGunFactory.PROXY_TYPE_TAG);
        if (type != null && !ProxyGunFactory.TYPE_BLOCK.equals(type)) return null;
        return getString(tag, "WorkbenchType");
    }

    /**
     * 读取完整代理枪状态（GunId/弹药/膛内/开火模式/皮肤）；
     * 非代理或缺 GunId 时返回 {@code null}。
     * 供服务端权威弹药：开火前读弹药、换弹后按 GunId 查容量补满。
     */
    public static @Nullable ProxyState readState(@Nullable ItemStack item) {
        Object tag = readProxyTag(item);
        if (tag == null) return null;

        String type = getString(tag, ProxyGunFactory.PROXY_TYPE_TAG);
        if (type != null && !ProxyGunFactory.TYPE_GUN.equals(type)) return null;

        String gunId = getString(tag, "GunId");
        if (gunId == null || gunId.isEmpty()) return null;

        int ammo         = getIntOr(tag, "GunCurrentAmmoCount", 0);
        String instanceId = getString(tag, ProxyGunFactory.GUN_INSTANCE_ID_TAG);
        String fireMode  = getStringOr(tag, "GunFireMode", "AUTO");
        boolean inBarrel = getBooleanOr(tag, "HasBulletInBarrel", false);
        String displayId = getString(tag, "GunDisplayId");
        boolean lock = getBooleanOr(tag, ProxyGunFactory.ATTACHMENT_LOCK_TAG, false);
        int maxDurability = getIntOr(tag, "GunMaxDurability", 1000);
        int durability = getIntOr(tag, "GunDurability", 0);
        Map<String, Integer> enchantments = readAllowedEnchantments(tag, item);
        Map<AttachmentMetadataStore.Type, AttachmentState> attachments =
                new EnumMap<>(AttachmentMetadataStore.Type.class);
        for (AttachmentMetadataStore.Type attachmentType : AttachmentMetadataStore.Type.values()) {
            String itemSnbt = getCompoundSnbt(tag, ProxyGunFactory.attachmentKey(attachmentType));
            String id = extractAttachmentId(itemSnbt);
            if (id != null) attachments.put(attachmentType, new AttachmentState(id, itemSnbt,
                    extractZoomNumber(itemSnbt)));
        }
        return new ProxyState(gunId, instanceId, ammo, fireMode, inBarrel, displayId, lock, attachments,
                enchantments, durability, maxDurability);
    }

    private static @Nullable Object readTypedTag(@Nullable ItemStack item, String expectedType) {
        Object tag = readProxyTag(item);
        if (tag == null) return null;
        String type = getString(tag, ProxyGunFactory.PROXY_TYPE_TAG);
        return expectedType.equals(type) ? tag : null;
    }

    private static @Nullable Object readProxyTag(@Nullable ItemStack item) {
        Object tag = readCustomDataTag(item);
        return tag != null && containsKey(tag, "TaczBridgeProxy") ? tag : null;
    }

    /** Raw {@code minecraft:custom_data}, including Fabric C4 without a proxy marker. */
    private static @Nullable Object readCustomDataTag(@Nullable ItemStack item) {
        if (item == null) return null;
        try {
            Object nmsStack = getNmsHandle(item);
            if (nmsStack == null) return null;
            Object customData = getComponent(nmsStack,
                    "net.minecraft.core.component.DataComponents", "CUSTOM_DATA");
            if (customData == null) return null;
            return copyTag(customData).invoke(customData);
        } catch (Exception e) {
            return null;
        }
    }

    // ── NMS 反射底层辅助（与 CreativeSlotListener 一致） ──────────────────────

    private static @Nullable Object getNmsHandle(Object obj) {
        Field cached = handleField;
        if (cached != null && cached.getDeclaringClass().isAssignableFrom(obj.getClass())) {
            try {
                return cached.get(obj);
            } catch (IllegalAccessException e) {
                return null;
            }
        }
        for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField("handle");
                f.setAccessible(true);
                handleField = f;
                return f.get(obj);
            } catch (NoSuchFieldException ignored) {
            } catch (IllegalAccessException e) { break; }
        }
        return null;
    }

    private static @Nullable Object getComponent(Object nmsStack, String holderClass, String fieldName)
            throws Exception {
        Object compType = customDataComponent(holderClass, fieldName);
        if (compType == null) return null;
        Method get = itemGet(nmsStack, compType);
        return get == null ? null : get.invoke(nmsStack, compType);
    }

    private static @Nullable Object customDataComponent(String holderClass, String fieldName) throws Exception {
        if (!"CUSTOM_DATA".equals(fieldName)) {
            Class<?> cls = Class.forName(holderClass);
            Field typeField = cls.getDeclaredField(fieldName);
            typeField.setAccessible(true);
            return typeField.get(null);
        }
        if (customDataResolved) return customDataType;
        synchronized (ProxyItemReader.class) {
            if (customDataResolved) return customDataType;
            Class<?> cls = Class.forName(holderClass);
            Field typeField = cls.getDeclaredField(fieldName);
            typeField.setAccessible(true);
            customDataType = typeField.get(null);
            customDataResolved = true;
            return customDataType;
        }
    }

    private static @Nullable Method itemGet(Object nmsStack, Object compType) {
        Class<?> owner = nmsStack.getClass();
        Method cached = itemGetMethod;
        if (cached != null && cached.getDeclaringClass().isAssignableFrom(owner)) return cached;
        synchronized (ProxyItemReader.class) {
            cached = itemGetMethod;
            if (cached != null && cached.getDeclaringClass().isAssignableFrom(owner)) return cached;
            for (Method method : owner.getMethods()) {
                if (!"get".equals(method.getName()) || method.getParameterCount() != 1) continue;
                if (!method.getParameterTypes()[0].isInstance(compType)) continue;
                try {
                    method.invoke(nmsStack, compType);
                } catch (Exception ignored) {
                    continue;
                }
                itemGetMethod = method;
                return method;
            }
            return null;
        }
    }

    private static Method copyTag(Object customData) throws Exception {
        Class<?> owner = customData.getClass();
        Method cached = copyTagMethod;
        if (cached != null && cached.getDeclaringClass().isAssignableFrom(owner)) return cached;
        synchronized (ProxyItemReader.class) {
            cached = copyTagMethod;
            if (cached != null && cached.getDeclaringClass().isAssignableFrom(owner)) return cached;
            Method method = owner.getMethod("copyTag");
            copyTagMethod = method;
            return method;
        }
    }

    private static boolean containsKey(Object tag, String key) {
        for (String name : new String[]{"contains", "containsKey"}) {
            try {
                Method m = tag.getClass().getMethod(name, String.class);
                Object r = m.invoke(tag, key);
                if (r instanceof Boolean b) return b;
            } catch (Exception ignored) {}
        }
        return false;
    }

    private static @Nullable String getCompoundSnbt(Object tag, String key) {
        try {
            Method get = tag.getClass().getMethod("get", String.class);
            Object value = get.invoke(tag, key);
            return value == null ? null : value.toString();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static @Nullable String extractAttachmentId(@Nullable String itemSnbt) {
        if (itemSnbt == null) return null;
        String marker = ProxyGunFactory.ATTACHMENT_ID_TAG + ":\"";
        int start = itemSnbt.indexOf(marker);
        if (start < 0) return null;
        start += marker.length();
        StringBuilder id = new StringBuilder();
        boolean escaped = false;
        for (int i = start; i < itemSnbt.length(); i++) {
            char c = itemSnbt.charAt(i);
            if (escaped) { id.append(c); escaped = false; }
            else if (c == '\\') escaped = true;
            else if (c == '"') return id.isEmpty() ? null : id.toString();
            else id.append(c);
        }
        return null;
    }

    private static int extractZoomNumber(@Nullable String itemSnbt) {
        if (itemSnbt == null) return 0;
        String marker = "ZoomNumber:";
        int start = itemSnbt.indexOf(marker);
        if (start < 0) return 0;
        start += marker.length();
        int end = start;
        while (end < itemSnbt.length() && (Character.isDigit(itemSnbt.charAt(end)) || itemSnbt.charAt(end) == '-')) {
            end++;
        }
        if (end == start) return 0;
        try {
            return Math.max(0, Integer.parseInt(itemSnbt.substring(start, end)));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static @Nullable String getString(Object tag, String key) {
        // MC 26.x: getString(String) 可能返回 Optional<String> 或 String
        try {
            Method m = tag.getClass().getMethod("getString", String.class);
            Object r = m.invoke(tag, key);
            if (r instanceof String s) return s.isEmpty() ? null : s;
            if (r instanceof java.util.Optional<?> opt) {
                return opt.map(Object::toString).filter(s -> !s.isEmpty()).orElse(null);
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static String getStringOr(Object tag, String key, String def) {
        String v = getString(tag, key);
        return (v != null && !v.isEmpty()) ? v : def;
    }

    private static int getIntOr(Object tag, String key, int def) {
        for (String name : new String[]{"getInt", "getIntOr"}) {
            try {
                Method m = tag.getClass().getMethod(name, String.class);
                Object r = m.invoke(tag, key);
                if (r instanceof Integer i) return i;
                if (r instanceof java.util.Optional<?> opt && opt.isPresent()
                        && opt.get() instanceof Integer i) return i;
            } catch (Exception ignored) {}
        }
        try {
            Method m = tag.getClass().getMethod("getIntOr", String.class, int.class);
            Object r = m.invoke(tag, key, def);
            if (r instanceof Integer i) return i;
        } catch (Exception ignored) {}
        return def;
    }

    private static boolean getBooleanOr(Object tag, String key, boolean def) {
        for (String name : new String[]{"getBoolean", "getBooleanOr"}) {
            try {
                Method m = tag.getClass().getMethod(name, String.class);
                Object r = m.invoke(tag, key);
                if (r instanceof Boolean b) return b;
                if (r instanceof java.util.Optional<?> opt && opt.isPresent()
                        && opt.get() instanceof Boolean b) return b;
            } catch (Exception ignored) {}
        }
        try {
            Method m = tag.getClass().getMethod("getBooleanOr", String.class, boolean.class);
            Object r = m.invoke(tag, key, def);
            if (r instanceof Boolean b) return b;
        } catch (Exception ignored) {}
        return def;
    }
}
