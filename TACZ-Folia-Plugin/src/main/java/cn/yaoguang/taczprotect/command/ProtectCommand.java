package cn.yaoguang.taczprotect.command;

import cn.yaoguang.taczprotect.domain.EligibilitySnapshot;
import cn.yaoguang.taczprotect.payment.PaymentService;
import cn.yaoguang.taczprotect.scheduler.FoliaScheduler;
import cn.yaoguang.taczprotect.storage.StorageBackend;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.time.Clock;
import java.util.Locale;
import java.util.UUID;

public final class ProtectCommand implements CommandExecutor {
    private final StorageBackend storage;
    private final EligibilitySnapshot eligibility;
    private final PaymentService payments;
    private final FoliaScheduler scheduler;
    private final Clock clock;

    public ProtectCommand(StorageBackend storage, EligibilitySnapshot eligibility, PaymentService payments,
                          FoliaScheduler scheduler, Clock clock) {
        this.storage = storage; this.eligibility = eligibility; this.payments = payments; this.scheduler = scheduler; this.clock = clock;
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) { sender.sendMessage("/taczprotect buy|status|pause|resume|renew|admin"); return true; }
        if (args[0].equalsIgnoreCase("admin")) {
            sender.sendMessage(sender.hasPermission("taczprotect.admin") ? "TACZProtect admin" : "No permission"); return true;
        }
        if (!(sender instanceof Player player)) { sender.sendMessage("Player only"); return true; }
        String action = args[0].toLowerCase(Locale.ROOT); UUID id = player.getUniqueId();
        if (action.equals("status")) {
            scheduler.async(() -> {
                try {
                    var record = eligibility.find(id);
                    String text = record != null ? "Protection " + (record.isActive(clock.instant()) ? "ACTIVE" : "INACTIVE") + ", until " + record.activeUntil() + ", paused=" + record.paused() + ", autoRenew=" + storage.isAutoRenew(id) : "No protection";
                    send(player, text);
                } catch (RuntimeException error) {
                    send(player, "Status failed: " + error.getMessage());
                }
            });
            return true;
        }
        if (action.equals("renew") && args.length > 1 && args[1].equalsIgnoreCase("auto")) {
            scheduler.async(() -> {
                try {
                    boolean next = !storage.isAutoRenew(id);
                    send(player, storage.setAutoRenew(id, next) ? "Auto renew: " + next
                            : "Buy protection first; auto renew needs an existing protection record");
                } catch (RuntimeException error) {
                    send(player, "Auto renew failed: " + error.getMessage());
                }
            });
            return true;
        }
        scheduler.async(() -> {
            try {
                String message = switch (action) {
                    case "buy", "renew" -> payments.purchase(id, PaymentService.manualOperationKey(id, UUID.randomUUID().toString()), action.toUpperCase(Locale.ROOT)).message();
                    case "pause", "resume" -> {
                        String key = "protect:" + action + ":" + id + ":" + UUID.randomUUID();
                        if (eligibility.find(id) == null) yield "No protection";
                        eligibility.write(() -> storage.setPaused(id, action.equals("pause"), key, clock.instant()));
                        yield action.equals("pause") ? "Protection paused (expiry remains fixed)" : "Protection resumed";
                    }
                    default -> "Unknown subcommand";
                };
                send(player, message);
            } catch (RuntimeException error) {
                send(player, "Operation failed: " + error.getMessage());
            }
        });
        return true;
    }

    private void send(Player player, String message) {
        scheduler.entity(player, () -> player.sendMessage(message));
    }
}
