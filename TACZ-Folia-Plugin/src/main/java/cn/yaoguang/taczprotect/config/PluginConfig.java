package cn.yaoguang.taczprotect.config;

import org.bukkit.configuration.file.FileConfiguration;
import java.time.Duration;
import java.util.Locale;

public record PluginConfig(
        Duration term,
        double price,
        String paymentProvider,
        Duration renewalInterval,
        Duration renewalWindow
) {
    public static PluginConfig parse(FileConfiguration config) {
        long days = config.getLong("protection.term-days", 30);
        double price = config.getDouble("protection.price", 100.0);
        String provider = config.getString("payment.provider", "vault").toLowerCase(Locale.ROOT);
        long intervalMinutes = config.getLong("renewal.interval-minutes", 30);
        long windowHours = config.getLong("renewal.window-hours", 24);
        if (days < 1 || days > 3650) throw new IllegalArgumentException("protection.term-days must be 1..3650");
        if (!Double.isFinite(price) || price < 0) throw new IllegalArgumentException("protection.price must be finite and non-negative");
        if (!provider.equals("vault") && !provider.equals("playerpoints") && !provider.equals("none")) {
            throw new IllegalArgumentException("payment.provider must be vault, playerpoints or none");
        }
        if (intervalMinutes < 1 || windowHours < 1) throw new IllegalArgumentException("renewal timing must be positive");
        return new PluginConfig(Duration.ofDays(days), price, provider,
                Duration.ofMinutes(intervalMinutes), Duration.ofHours(windowHours));
    }
}
