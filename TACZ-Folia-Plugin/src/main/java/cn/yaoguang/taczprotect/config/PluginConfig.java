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
        return parse(config.getLong("protection.term-days", 30), config.getDouble("protection.price", 100.0),
                config.getString("payment.provider", "vault"), config.getLong("renewal.interval-minutes", 30),
                config.getLong("renewal.window-hours", 24));
    }

    public static PluginConfig parse(long days, double price, String configuredProvider, long intervalMinutes, long windowHours) {
        String provider = configuredProvider == null ? "vault" : configuredProvider.toLowerCase(Locale.ROOT);
        if (days < 1 || days > 3650) throw new IllegalArgumentException("protection.term-days must be 1..3650");
        if (!Double.isFinite(price) || price < 0) throw new IllegalArgumentException("protection.price must be finite and non-negative");
        if (!provider.equals("vault") && !provider.equals("playerpoints") && !provider.equals("none")) {
            throw new IllegalArgumentException("payment.provider must be vault, playerpoints or none");
        }
        if (intervalMinutes < 1 || windowHours < 1) throw new IllegalArgumentException("renewal timing must be positive");
        // A window at least one term long would renew, charge and still be due, so every run would
        // keep charging until the expiry is pushed past the window.
        if (Duration.ofHours(windowHours).compareTo(Duration.ofDays(days)) >= 0) {
            throw new IllegalArgumentException("renewal.window-hours must be shorter than protection.term-days");
        }
        if (provider.equals("playerpoints") && price != Math.rint(price)) {
            throw new IllegalArgumentException("protection.price must be a whole number of points for playerpoints");
        }
        return new PluginConfig(Duration.ofDays(days), price, provider,
                Duration.ofMinutes(intervalMinutes), Duration.ofHours(windowHours));
    }
}
