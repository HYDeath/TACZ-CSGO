package cn.yaoguang.taczprotect;

import cn.yaoguang.taczprotect.combat.*;
import cn.yaoguang.taczprotect.command.ProtectCommand;
import cn.yaoguang.taczprotect.config.PluginConfig;
import cn.yaoguang.taczprotect.domain.EligibilitySnapshot;
import cn.yaoguang.taczprotect.payment.*;
import cn.yaoguang.taczprotect.renewal.AutoRenewService;
import cn.yaoguang.taczprotect.scheduler.FoliaScheduler;
import cn.yaoguang.taczprotect.service.TaczProtectionService;
import cn.yaoguang.taczprotect.storage.SqliteStorageBackend;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.nio.file.Files;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;

public final class TaczProtectPlugin extends JavaPlugin {
    private SqliteStorageBackend storage;
    private AutoRenewService autoRenew;

    @Override public void onEnable() {
        saveDefaultConfig();
        PluginConfig config = PluginConfig.parse(getConfig());
        try { Files.createDirectories(getDataFolder().toPath()); } catch (Exception e) { throw new IllegalStateException(e); }
        storage = new SqliteStorageBackend(getDataFolder().toPath().resolve("taczprotect.db"));
        storage.initialize();
        var eligibility = new EligibilitySnapshot(); eligibility.replaceAll(storage.findAll());
        var scheduler = new FoliaScheduler(this);
        var damageTypeRules = new TaczDamageTypeRules(getConfig().getList("classifier.damage-types"));
        if (damageTypeRules.usedFallback()) getLogger().warning("Invalid classifier.damage-types; using standard TACZ types.");

        PaymentGateway gateway = switch (config.paymentProvider()) {
            case "playerpoints" -> new PlayerPointsPaymentGateway();
            case "none" -> new NoopPaymentGateway();
            default -> createVaultGateway();
        };
        if (!gateway.available()) throw new IllegalStateException("Configured payment provider is unavailable: " + gateway.name());
        Clock clock = Clock.systemUTC();
        var payments = new PaymentService(storage, eligibility, gateway, config.term(), config.price(), clock);
        int reconciliation = payments.recover();
        if (reconciliation > 0) getLogger().severe(reconciliation + " payment operations require reconciliation; inspect payment_ledger.");

        var command = Objects.requireNonNull(getCommand("taczprotect"), "taczprotect command missing from plugin.yml");
        command.setExecutor(new ProtectCommand(storage, eligibility, payments, scheduler, clock));
        var damagePolicy = new FinalDamagePolicy(getConfig().getDouble("protection.final-damage-multiplier", 1.0),
                getConfig().getDouble("protection.final-damage-cap", Double.POSITIVE_INFINITY));
        var diagnostics = new DamageSourceDiagnostics(
                getConfig().getBoolean("diagnostics.damage-source.enabled", false),
                Duration.ofSeconds(Math.max(1L, getConfig().getLong("diagnostics.damage-source.interval-seconds", 5L))),
                getLogger()::info, clock);
        getServer().getPluginManager().registerEvents(new GunProtectionListener(eligibility,
                new PaperTaczGunDamageClassifier(damageTypeRules), scheduler,
                getConfig().getBoolean("protection.reflect", false), damagePolicy, new ReflectionGuard(), diagnostics, clock), this);

        TaczProtectionService service = (playerId, now) -> java.util.Optional.ofNullable(eligibility.find(playerId))
                .map(record -> new TaczProtectionService.ProtectionStatus(record.isActive(now), record.paused(), record.activeUntil()));
        getServer().getServicesManager().register(TaczProtectionService.class, service, this, ServicePriority.Normal);

        autoRenew = new AutoRenewService(storage, payments, scheduler, clock, config.renewalWindow(), config.renewalInterval(), getLogger());
        autoRenew.start();
        getLogger().info("TACZProtect enabled for Paper/Folia 1.21.x; payment=" + gateway.name() + ", records=" + eligibility.size());
    }

    private PaymentGateway createVaultGateway() {
        try { return new VaultPaymentGateway(); }
        catch (NoClassDefFoundError error) { throw new IllegalStateException("Vault API is not installed", error); }
    }

    @Override public void onDisable() {
        if (autoRenew != null) autoRenew.close();
        getServer().getServicesManager().unregisterAll(this);
        if (storage != null) storage.close();
    }
}
