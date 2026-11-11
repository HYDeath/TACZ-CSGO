package cn.yaoguang.csgoarena;

import org.bukkit.command.CommandSender;
import org.bukkit.permissions.PermissionAttachmentInfo;

/**
 * CSGO admin gate. LuckPerms {@code *} is often a literal node (wildcards off)
 * or lives only as {@code csgo.*}; plugin.yml {@code default: op} is ignored
 * when a permission plugin is installed. OP and those wildcards must still
 * be able to create and publish maps.
 *
 * <p>{@code hasPermission("*")} can be false even when the player holds the
 * literal {@code *} node in their effective list. Scan attachments too.
 */
public final class ArenaPermissions {
    public static final String ADMIN = "csgo.admin";
    public static final String WILDCARD = "csgo.*";
    public static final String ALL = "*";

    private ArenaPermissions() {}

    public static boolean isAdmin(CommandSender sender) {
        if (sender == null) return false;
        if (sender.isOp()) return true;
        if (sender.hasPermission(ADMIN) || sender.hasPermission(WILDCARD) || sender.hasPermission(ALL)) {
            return true;
        }
        for (PermissionAttachmentInfo info : sender.getEffectivePermissions()) {
            if (info != null && info.getValue() && isAdminNode(info.getPermission())) return true;
        }
        return false;
    }

    /** Pure helper for tests; do not call from production with guessed flags. */
    static boolean matches(boolean op, boolean csgoAdmin, boolean csgoStar, boolean star) {
        return op || csgoAdmin || csgoStar || star;
    }

    static boolean isAdminNode(String permission) {
        if (permission == null || permission.isBlank()) return false;
        return ADMIN.equalsIgnoreCase(permission)
                || WILDCARD.equalsIgnoreCase(permission)
                || ALL.equals(permission);
    }
}
