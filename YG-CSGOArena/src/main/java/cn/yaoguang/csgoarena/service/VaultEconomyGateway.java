package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.port.EconomyGateway;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.plugin.ServicesManager;

import java.util.UUID;

/** Only loaded when Vault is enabled. Keep all Vault types in this file. */
public final class VaultEconomyGateway implements EconomyGateway {
    private final ServicesManager services;

    private VaultEconomyGateway(ServicesManager services) {
        this.services = services;
    }

    /** Returns a gateway, or null when no Vault economy provider is registered. */
    public static VaultEconomyGateway create(ServicesManager services) {
        return services.getRegistration(Economy.class) == null ? null : new VaultEconomyGateway(services);
    }

    private Economy economy() {
        var registration = services.getRegistration(Economy.class);
        return registration == null ? null : registration.getProvider();
    }

    public String providerName() {
        Economy economy = economy();
        return economy == null ? "none" : economy.getName();
    }

    @Override
    public boolean has(UUID player, long amount) {
        Economy economy = economy();
        return economy != null && economy.has(Bukkit.getOfflinePlayer(player), amount);
    }

    @Override
    public boolean withdraw(UUID player, long amount) {
        Economy economy = economy();
        return economy != null && economy.withdrawPlayer(Bukkit.getOfflinePlayer(player), amount).transactionSuccess();
    }

    @Override
    public boolean deposit(UUID player, long amount) {
        Economy economy = economy();
        return economy != null && economy.depositPlayer(Bukkit.getOfflinePlayer(player), amount).transactionSuccess();
    }
}
