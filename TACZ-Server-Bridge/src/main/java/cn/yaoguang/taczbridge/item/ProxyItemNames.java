package cn.yaoguang.taczbridge.item;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Properties;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/** Chinese display names extracted from the bundled TACZ gun packs. */
final class ProxyItemNames {
    private static final Logger LOGGER = Logger.getLogger("TACZServerBridge");
    private static final Map<String, String> NAMES = load();

    private ProxyItemNames() {}

    static String get(String type, String id) {
        if (type == null || id == null) return null;
        String kind = switch (type) {
            case ProxyGunFactory.TYPE_GUN -> "guns";
            case ProxyGunFactory.TYPE_AMMO -> "ammo";
            case ProxyGunFactory.TYPE_ATTACHMENT -> "attachments";
            case ProxyGunFactory.TYPE_MELEE -> "melee";
            case ProxyGunFactory.TYPE_THROWABLE -> "throwable";
            default -> null;
        };
        return kind == null ? null : NAMES.get(kind + "." + id);
    }

    private static Map<String, String> load() {
        Properties properties = new Properties();
        try (var stream = ProxyItemNames.class.getResourceAsStream("/proxy_item_names.properties")) {
            if (stream == null) {
                LOGGER.warning("[TaczBridge] Missing proxy_item_names.properties");
                return Map.of();
            }
            properties.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        } catch (IOException e) {
            LOGGER.warning("[TaczBridge] Failed to load proxy item names: " + e.getMessage());
            return Map.of();
        }
        return properties.stringPropertyNames().stream().collect(Collectors.toUnmodifiableMap(
                key -> key, properties::getProperty));
    }
}
