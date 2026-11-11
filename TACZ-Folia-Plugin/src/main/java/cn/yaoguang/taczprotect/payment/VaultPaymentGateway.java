package cn.yaoguang.taczprotect.payment;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import java.util.UUID;

public final class VaultPaymentGateway implements PaymentGateway {
    private final Economy economy;
    public VaultPaymentGateway() { var registration = Bukkit.getServicesManager().getRegistration(Economy.class); economy = registration == null ? null : registration.getProvider(); }
    @Override public String name() { return "Vault/CMI"; }
    @Override public boolean available() { return economy != null; }
    @Override public PaymentResult charge(UUID id, double amount, String operationKey) {
        if (!available()) return new PaymentResult(false, "economy unavailable");
        var player = Bukkit.getOfflinePlayer(id);
        if (!economy.has(player, amount)) return new PaymentResult(false, "insufficient funds");
        var result = economy.withdrawPlayer(player, amount);
        return new PaymentResult(result.transactionSuccess(), result.errorMessage);
    }
    @Override public PaymentResult refund(UUID id, double amount, String operationKey) {
        if (!available()) return new PaymentResult(false, "economy unavailable");
        var result = economy.depositPlayer(Bukkit.getOfflinePlayer(id), amount);
        return new PaymentResult(result.transactionSuccess(), result.errorMessage);
    }
}
