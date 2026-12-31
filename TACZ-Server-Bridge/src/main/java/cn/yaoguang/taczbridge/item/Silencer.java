package cn.yaoguang.taczbridge.item;

import cn.yaoguang.taczbridge.cs2data.Cs2WeaponDefinition;
import cn.yaoguang.taczbridge.item.AttachmentMetadataStore.Type;
import org.jetbrains.annotations.Nullable;

/**
 * The silencer of the USP-S and the M4A1-S, which is on in a new gun of a match and goes on and off with a key.
 * Some models have it as a part of its own, others are drawn with it: for both {@link #OFF} in the place of the
 * muzzle says that it is off.
 */
public final class Silencer {
    public static final String OFF = "tacz:silencer_off";
    /** The only number we have stands in our own file of the M4A1-S, without a source. */
    public static final double SECONDS = 1.5;
    /** At the end the client brings the gun up again: it has changed by then. */
    public static final double RAISE_SECONDS = 0.25;

    private Silencer() {}

    /** Also true for a silencer that cannot be taken off. */
    public static boolean on(@Nullable Cs2WeaponDefinition weapon, @Nullable ProxyItemReader.ProxyState gun) {
        return weapon != null && weapon.silenced && !(weapon.usesSecondaryWhenSilenced() && off(gun));
    }

    private static boolean off(@Nullable ProxyItemReader.ProxyState gun) {
        ProxyItemReader.AttachmentState muzzle = gun == null ? null : gun.attachment(Type.MUZZLE);
        return muzzle != null && OFF.equals(muzzle.id());
    }

    /** @param part {@link #part} of this gun */
    public static ProxyItemReader.ProxyState with(ProxyItemReader.ProxyState gun, @Nullable String part, boolean on) {
        String id = on ? part : OFF;
        return gun.withAttachment(Type.MUZZLE, id == null ? null : new ProxyItemReader.AttachmentState(id, ProxyGunFactory.attachmentItemSnbt(id)), gun.ammo());
    }

    /** What its pack puts on the muzzle of this gun, or null for a model that has the silencer in it. */
    public static @Nullable String part(String gunId, AttachmentMetadataStore store) {
        String builtin = store.builtin(gunId, Type.MUZZLE);
        if (builtin != null) return builtin;
        AttachmentMetadataStore.GunProfile gun = store.gun(gunId);
        if (gun == null) return null;
        for (String id : new java.util.TreeSet<>(gun.compatibleIds())) {
            AttachmentMetadataStore.AttachmentProfile part = store.attachment(id);
            if (part != null && part.type() == Type.MUZZLE && part.effects().silenceSound()) return store.canonicalAttachmentId(id);
        }
        return null;
    }
}
