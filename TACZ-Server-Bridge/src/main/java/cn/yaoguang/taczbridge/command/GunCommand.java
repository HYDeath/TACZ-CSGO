package cn.yaoguang.taczbridge.command;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.damage.GunDamageResolver;
import cn.yaoguang.taczbridge.item.AttachmentMetadataStore;
import cn.yaoguang.taczbridge.item.GunAmmoStore;
import cn.yaoguang.taczbridge.item.GunIdResolver;
import cn.yaoguang.taczbridge.item.ProxyGunFactory;
import cn.yaoguang.taczbridge.item.ProxyItemReader;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/** Administrative proxy-gun creation, metadata reload, and diagnostics. */
public final class GunCommand implements CommandExecutor, TabCompleter {
    private final TaczBridgePlugin plugin;

    public GunCommand(TaczBridgePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command,
                             String label, String[] args) {
        if (args.length < 1) {
            usage(sender, label);
            return true;
        }
        return switch (args[0].toLowerCase()) {
            case "give" -> give(sender, label, args);
            case "c4" -> giveC4(sender, label, args);
            case "reload" -> reload(sender);
            case "inspect" -> inspect(sender, args);
            case "movespeed" -> moveSpeed(sender, args);
            default -> {
                usage(sender, label);
                yield true;
            }
        };
    }

    private boolean give(CommandSender sender, String label, String[] args) {
        if (!sender.hasPermission("taczbridge.gun.give")) {
            sender.sendMessage("§cYou do not have permission to give proxy guns.");
            return true;
        }
        if (args.length < 3) {
            sender.sendMessage("§cUsage: /" + label
                    + " give <player> <gunId> [ammo] [fireMode] [cmd]");
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage("§cPlayer not found: " + args[1]);
            return true;
        }
        String gunId = qualify(args[2]);
        GunAmmoStore.Profile ammoProfile = plugin.getAmmoStore().get(gunId);
        int ammo = ammoProfile.capacity();
        if (args.length >= 4) {
            try { ammo = Integer.parseInt(args[3]); }
            catch (NumberFormatException e) {
                sender.sendMessage("§cInvalid ammo count: " + args[3]);
                return true;
            }
        }
        if (ammo < 0) {
            sender.sendMessage("§cAmmo count cannot be negative.");
            return true;
        }

        String fireMode = args.length >= 5
                ? args[4].toUpperCase()
                : cn.yaoguang.taczbridge.item.FireModes.name(gunId, ammoProfile.defaultFireMode());
        if (!List.of("AUTO", "SEMI", "BURST").contains(fireMode)) {
            sender.sendMessage("§cUnknown fire mode: " + (args.length >= 5 ? args[4] : fireMode)
                    + ". Use AUTO, SEMI, or BURST.");
            return true;
        }
        if (!ammoProfile.supportsFireMode(fireMode)) {
            sender.sendMessage("§cGun " + gunId + " supports only "
                    + String.join(", ", ammoProfile.supportedFireModes()) + ".");
            return true;
        }
        float cmd = (float) plugin.getGunRegistry().getCustomModelData(gunId);
        if (args.length >= 6) {
            try { cmd = Float.parseFloat(args[5]); }
            catch (NumberFormatException e) {
                sender.sendMessage("§cInvalid custom model data: " + args[5]);
                return true;
            }
        }

        final int finalAmmo = Math.min(ammo, ammoProfile.capacity());
        final String finalFireMode = fireMode;
        final float finalCmd = cmd;
        final boolean chambered = !ammoProfile.isOpenBolt() && !ammoProfile.isManualAction()
                && finalAmmo > 0;
        target.getScheduler().run(plugin, task -> {
            if (!target.isOnline()) return;
            ItemStack item = ProxyGunFactory.create(gunId, finalAmmo,
                    finalFireMode, chambered, finalCmd);
            if (item == null) {
                sender.sendMessage("§cFailed to create gun item for: " + gunId);
                return;
            }
            ProxyGunFactory.applyDisplayName(item, plugin.getGunRegistry().getDisplayName(gunId));
            target.getInventory().addItem(item);
            sender.sendMessage("§aGave " + gunId + " (ammo=" + finalAmmo
                    + ", chambered=" + chambered + ", mode=" + finalFireMode
                    + ", cmd=" + finalCmd + ") to " + target.getName());
        }, null);
        return true;
    }

    private boolean giveC4(CommandSender sender, String label, String[] args) {
        if (!sender.hasPermission("taczbridge.c4.give")) {
            sender.sendMessage("§cYou do not have permission to give C4.");
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage("§cUsage: /" + label + " c4 <player>");
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage("§cPlayer not found: " + args[1]);
            return true;
        }
        target.getScheduler().run(plugin, task -> {
            if (!target.isOnline()) return;
            ItemStack item = ProxyGunFactory.createThrowable(ProxyItemReader.C4_ID, 1);
            if (item == null) {
                sender.sendMessage("§cFailed to create C4 item.");
                return;
            }
            target.getInventory().addItem(item);
            sender.sendMessage("§aGave " + ProxyItemReader.C4_ID + " to " + target.getName());
        }, null);
        return true;
    }

    private boolean reload(CommandSender sender) {
        if (!sender.hasPermission("taczbridge.gun.reload")) {
            sender.sendMessage("§cYou do not have permission to reload gun metadata.");
            return true;
        }
        TaczBridgePlugin.ReloadSummary summary = plugin.reloadGunMetadata();
        String color = summary.successful() ? "§a" : "§c";
        sender.sendMessage(color + "TACZ metadata reload "
                + (summary.successful() ? "complete" : "completed with errors")
                + ": ammo=" + summary.ammoProfiles()
                + ", damage=" + summary.damageProfiles()
                + ", attachment-guns=" + summary.attachmentGunProfiles()
                + ", workbench-recipes=" + summary.workbenchRecipes()
                + ", supplemented-values=" + summary.supplementedValues());
        return true;
    }

    private boolean moveSpeed(CommandSender sender, String[] args) {
        if (!sender.hasPermission("taczbridge.gun.inspect")) {
            sender.sendMessage("§cYou do not have permission to inspect move speed.");
            return true;
        }
        Player player;
        if (args.length >= 2) {
            player = Bukkit.getPlayerExact(args[1]);
            if (player == null) {
                sender.sendMessage("§cPlayer not found: " + args[1]);
                return true;
            }
        } else if (sender instanceof Player self) {
            player = self;
        } else {
            sender.sendMessage("§cUsage: /taczgun movespeed [player]");
            return true;
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        String gunId = ProxyItemReader.readGunId(held);
        if (gunId == null || gunId.isBlank()) gunId = ProxyItemReader.readMeleeId(held);
        if (gunId == null || gunId.isBlank()) gunId = ProxyItemReader.readThrowableId(held);
        boolean managed = plugin.getCombatGate().isManaged(player);
        boolean walking = plugin.walkState() != null && plugin.walkState().isWalking(player.getUniqueId());
        boolean sneaking = player.isSneaking();
        boolean secondary = plugin.getShootHandler() != null
                && plugin.getCs2Weapons().resolveGun(gunId) != null
                && plugin.getShootHandler().isSecondaryFireMode(player, plugin.getCs2Weapons().resolveGun(gunId));
        int units = cn.yaoguang.taczbridge.movement.WeaponMoveSpeed.unitsPerSecond(
                gunId, secondary, plugin.getCs2Weapons());
        double share = plugin.getCombatGate().runSpeedShare(player);
        double expected = sneaking
                ? cn.yaoguang.taczbridge.movement.WeaponMoveSpeed.crouchMultiplier(units, share)
                : walking
                ? cn.yaoguang.taczbridge.movement.WeaponMoveSpeed.walkMultiplier(units, share)
                : cn.yaoguang.taczbridge.movement.WeaponMoveSpeed.multiplier(units, share);
        var speed = player.getAttribute(org.bukkit.attribute.Attribute.MOVEMENT_SPEED);
        double peak = plugin.getMovementTracker() == null ? -1.0 : plugin.getMovementTracker().horizontalSpeed(player);
        sender.sendMessage("§6[TaczBridge] §fmovespeed player=" + player.getName()
                + " managed=" + managed
                + " walkState=" + walking
                + " sneak=" + sneaking
                + " held=" + (gunId == null || gunId.isBlank() ? "-" : gunId)
                + " secondary=" + secondary
                + " units=" + units
                + " share=" + String.format(java.util.Locale.ROOT, "%.2f", share)
                + " expected=" + String.format(java.util.Locale.ROOT, "%.4f", expected)
                + " walkSpeed=" + player.getWalkSpeed()
                + " peak=" + String.format(java.util.Locale.ROOT, "%.4f", peak));
        if (speed == null) {
            sender.sendMessage("§6[TaczBridge] §fMOVEMENT_SPEED attribute missing");
            return true;
        }
        sender.sendMessage("§6[TaczBridge] §fattr base=" + String.format(java.util.Locale.ROOT, "%.5f", speed.getBaseValue())
                + " value=" + String.format(java.util.Locale.ROOT, "%.5f", speed.getValue()));
        var modifiers = speed.getModifiers();
        if (modifiers.isEmpty()) {
            sender.sendMessage("§6[TaczBridge] §fmodifiers=none");
            return true;
        }
        for (var modifier : modifiers) {
            sender.sendMessage("§6[TaczBridge] §fmod " + modifier.getKey()
                    + " op=" + modifier.getOperation()
                    + " amount=" + String.format(java.util.Locale.ROOT, "%.4f", modifier.getAmount()));
        }
        return true;
    }

    private boolean inspect(CommandSender sender, String[] args) {
        if (!sender.hasPermission("taczbridge.gun.inspect")) {
            sender.sendMessage("§cYou do not have permission to inspect gun metadata.");
            return true;
        }
        String requested = args.length >= 2 ? qualify(args[1]) : null;
        if (requested == null && sender instanceof Player player) {
            ProxyItemReader.ProxyState state = ProxyItemReader.readState(
                    player.getInventory().getItemInMainHand());
            if (state != null) requested = state.gunId();
        }
        if (requested == null) {
            sender.sendMessage("§cUsage: /taczgun inspect <gunId>, or hold a proxy gun.");
            return true;
        }

        GunIdResolver.Lookup<GunAmmoStore.Profile> ammo = plugin.getAmmoStore().inspect(requested);
        GunIdResolver.Lookup<GunDamageResolver.Profile> damage =
                plugin.getDamageResolver().inspect(requested);
        GunIdResolver.Lookup<AttachmentMetadataStore.GunProfile> attachments =
                plugin.getAttachmentMetadata().inspectGun(requested);
        GunAmmoStore.Profile a = ammo.value();
        GunDamageResolver.Profile d = damage.value();
        sender.sendMessage("§6[TaczBridge] §fGunId=" + requested
                + " normalized=" + GunIdResolver.stripBuildSuffix(requested));
        sender.sendMessage("§fAmmo source=" + source(ammo) + " capacity=" + a.capacity()
                + " bolt=" + a.bolt() + " reload=" + a.reloadEmptySec()
                + "/" + a.reloadTacticalSec() + "s");
        sender.sendMessage("§fDamage source=" + source(damage) + " base=" + d.baseDamage
                + " near=" + d.damageAtDistance(0.0) + " zones=" + d.headMultiplier
                + "/" + d.chestMultiplier + "/" + d.stomachMultiplier
                + "/" + d.limbMultiplier + " pellets=" + d.pellets
                + " spread=" + d.standInaccuracy + "/" + d.moveInaccuracy
                + "/" + d.aimInaccuracy + " normalization="
                + (plugin.getDamageResolver().normalizationEnabled ? "legacy" : "linear-0.2"));
        sender.sendMessage("§fAttachments source=" + source(attachments)
                + (attachments.value() == null ? " profile=none"
                : " types=" + attachments.value().allowedTypes()
                + " compatible=" + attachments.value().compatibleIds().size()));
        return true;
    }

    private static String source(GunIdResolver.Lookup<?> lookup) {
        return lookup.source() + (lookup.matchedId() == null ? "" : "(" + lookup.matchedId() + ")");
    }

    private static String qualify(String gunId) {
        return GunIdResolver.normalize(gunId.contains(":") ? gunId : "tacz:" + gunId);
    }

    private static void usage(CommandSender sender, String label) {
        sender.sendMessage("§cUsage: /" + label
                + " <give <player> <gunId> [ammo] [fireMode] [cmd] | c4 <player> | reload | inspect [gunId] | movespeed [player]>");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command,
                                      String alias, String[] args) {
        if (args.length == 1) return filter(List.of("give", "c4", "reload", "inspect", "movespeed"), args[0]);
        if (args.length == 2 && (args[0].equalsIgnoreCase("give")
                || args[0].equalsIgnoreCase("c4")
                || args[0].equalsIgnoreCase("movespeed"))) {
            return Bukkit.getOnlinePlayers().stream().map(Player::getName)
                    .filter(n -> n.toLowerCase().startsWith(args[1].toLowerCase())).toList();
        }
        if ((args.length == 3 && args[0].equalsIgnoreCase("give"))
                || (args.length == 2 && args[0].equalsIgnoreCase("inspect"))) {
            return filter(plugin.getGunRegistry().getKnownGunIds(), args[args.length - 1]);
        }
        if (args.length == 5 && args[0].equalsIgnoreCase("give")) {
            return filter(List.of("AUTO", "SEMI", "BURST"), args[4]);
        }
        return Collections.emptyList();
    }

    private static List<String> filter(List<String> options, String prefix) {
        if (prefix.isEmpty()) return options;
        return options.stream()
                .filter(o -> o.toLowerCase().startsWith(prefix.toLowerCase()))
                .collect(Collectors.toList());
    }
}
