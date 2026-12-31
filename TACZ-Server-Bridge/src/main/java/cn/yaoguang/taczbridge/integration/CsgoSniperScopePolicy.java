package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.csgoarena.shop.ShopCatalogPolicy;
import cn.yaoguang.csgoarena.shop.WeaponCategory;
import cn.yaoguang.taczbridge.item.AttachmentMetadataStore;
import cn.yaoguang.taczbridge.item.GunIdResolver;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * CSGO Arena shop/loadout only: snipers, the AUG and the SG 553 need their scope written onto the
 * proxy gun. VanillaProxyGun and Bridge-rebuilt guns ignore pack
 * {@code builtin_attachments}, so a bare AWP cannot zoom.
 *
 * <p>Workbench {@code /give} and world loot stay unscoped.
 */
public final class CsgoSniperScopePolicy {
    /** Pack builtin when attachments.yml has no compatible SCOPE (cs2_wt AWP). */
    static final Map<String, String> FALLBACK = Map.of(
            "cs2_wt:awp", "cs2_wt:scope_awp");
    /** In CS2 these two have a sight of their own; their models bring only iron sights. */
    static final Map<String, String> SIGHT = Map.of(
            "lradd:aug", "tacz:scope_aug_default",
            "lradd:sg553", "tacz:scope_acog_ta31");

    public interface Catalog {
        @Nullable String firstCompatibleScope(String gunId);
    }

    private CsgoSniperScopePolicy() {
    }

    public static boolean isSniper(String gunId) {
        return ShopCatalogPolicy.isAllowed(gunId, ShopCatalogPolicy.DEFAULT_NAMESPACES)
                && ShopCatalogPolicy.guessCategory(gunId) == WeaponCategory.SNIPER;
    }

    public static @Nullable String scopeId(String gunId, @Nullable Catalog catalog) {
        String normalized = GunIdResolver.normalize(gunId);
        String sight = SIGHT.get(normalized);
        if (sight != null) return sight;
        if (!isSniper(gunId)) return null;
        if (normalized.isEmpty()) return null;
        if (catalog != null) {
            String compatible = catalog.firstCompatibleScope(normalized);
            if (compatible != null && !compatible.isBlank()) {
                return GunIdResolver.normalize(compatible);
            }
        }
        return FALLBACK.get(normalized);
    }

    public static @Nullable String scopeId(String gunId, @Nullable AttachmentMetadataStore store) {
        return scopeId(gunId, store == null ? null : catalogFrom(store));
    }

    public static Catalog catalogFrom(AttachmentMetadataStore store) {
        return gunId -> {
            AttachmentMetadataStore.GunProfile gun = store.gun(gunId);
            if (gun == null) return null;
            // The scope the pack builds into this gun is the one its model and zoom were made for.
            String builtin = gun.builtin().get(AttachmentMetadataStore.Type.SCOPE);
            if (builtin != null) return builtin;
            for (String id : gun.compatibleIds()) {
                if (store.attachmentType(id) == AttachmentMetadataStore.Type.SCOPE) {
                    return store.canonicalAttachmentId(id);
                }
            }
            return null;
        };
    }
}
