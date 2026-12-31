package cn.yaoguang.taczbridge.damage;

import cn.yaoguang.taczbridge.item.AttachmentEffects;
import cn.yaoguang.taczbridge.item.AttachmentMetadataStore;
import cn.yaoguang.taczbridge.item.FireModes;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GunNumbersTest {
    @TempDir Path folder;

    @Test
    void theClientGetsWhatTheServerTakes() throws Exception {
        OutsideGuns guns = new OutsideGuns(folder);
        byte[] packet = GunNumbers.encode(guns.balance, guns.damage, guns.cs2);
        assertTrue(packet.length < 32_000, "too large for a plugin message: " + packet.length);
        ByteBuf in = Unpooled.wrappedBuffer(packet);
        assertEquals(1, varInt(in));
        double most = in.readFloat();
        assertEquals(20.0, most);
        AttachmentMetadataStore store = new AttachmentMetadataStore(OutsideGuns.plugin(folder));
        List<AttachmentEffects> kits = List.of(AttachmentEffects.NONE,
                store.effects("tacz:ak47", List.of("tacz:ammo_mod_hp")), store.effects("tacz:ak47", List.of("tacz:ammo_mod_fmj")),
                store.effects("tacz:ak47", List.of("vvip:ammo_mod_vvip")), store.effects("tacz:ak47", List.of("tacz:ammo_mod_he")));
        assertEquals(13.0, kits.get(1).damage(10.0), 1.0e-9);
        int count = varInt(in);
        assertEquals(guns.balance.guns().size(), count);
        for (int i = 0; i < count; i++) {
            byte[] name = new byte[varInt(in)];
            in.readBytes(name);
            String id = new String(name, StandardCharsets.UTF_8);
            Gun gun = new Gun(in.readFloat(), in.readFloat(), in.readFloat(), in.readFloat(), in.readFloat(),
                    in.readFloat(), in.readFloat(), in.readFloat(), in.readFloat(), in.readFloat(), in.readByte());
            boolean pack = guns.cs2.outsideMatch(id) == null;
            modes(guns, id, gun, kits, most);
            for (AttachmentEffects kit : kits) for (boolean explosive : new boolean[]{false, true}) {
                GunBalance.Blast blast = guns.balance.blast(id, explosive);
                double extra = blast == null ? 0.0 : blast.damage();
                boolean explodes = explosive || (gun.flags & 2) != 0;
                // The shot loop: attachments, then the machine gun, then the zone.
                double hit = Math.max(0.0, kit.damage(gun.base) - gun.minus);
                double gain = GunBalance.gain(hit, Math.max(0.0, gun.base - gun.minus));
                assertEquals(guns.balance.bullet(id, hit * gun.body, gain, extra, false, 1.0, 0, FirearmProtection.Worn.NOTHING, 0.0),
                        gun.shown(kit.damage(gun.base), 0.0, false, explodes, most), 0.002, id);
                // The head multiplier of the profile with attachments, with the limit for the shotguns of the packs.
                GunDamageResolver.Profile profile = guns.damage.get(id);
                double with = guns.damage.zoneMultiplier(profile.withAttachments(kit), GunDamageResolver.HitZone.HEAD);
                double without = guns.damage.zoneMultiplier(profile, GunDamageResolver.HitZone.HEAD);
                double more = !pack ? 1.0 : profile.pellets >= 2 ? Math.min(1.5, with) / Math.min(1.5, without) : with / without;
                assertEquals(guns.balance.bullet(id, hit * gun.head * more, gain * more, extra, true, 1.0, 0, FirearmProtection.Worn.NOTHING, 0.0),
                        gun.shown(kit.damage(gun.base), kit.headShotMultiplier(gun.headBase), true, explodes, most), 0.002, id);
            }
            OutsideGuns.Raw raw = guns.raw(id, 5.0, FireModes.Mode.PLAIN);
            assertEquals(raw.body(), Math.max(0.0, gun.base - gun.minus) * gun.body, 0.001, id);
            assertEquals(raw.head(), Math.max(0.0, gun.base - gun.minus) * gun.head, 0.001, id);
            assertEquals(pack, gun.headBase > 0, id);
        }
        assertEquals(0, in.readableBytes());
    }

    /** The FAL says 2.9 on single shots and 2.5 on automatic, because that is what it does. */
    private static void modes(OutsideGuns guns, String id, Gun plain, List<AttachmentEffects> kits, double most) {
        boolean pack = guns.cs2.outsideMatch(id) == null;
        for (FireModes.Mode mode : FireModes.all(id).values()) {
            Gun gun = plain.inMode((float) mode.damage(), (float) mode.head());
            GunDamageResolver.Profile bare = guns.damage.get(id).inMode(mode);
            double without = guns.damage.zoneMultiplier(bare, GunDamageResolver.HitZone.HEAD);
            OutsideGuns.Raw raw = guns.raw(id, 5.0, mode);
            for (AttachmentEffects kit : kits) {
                double with = guns.damage.zoneMultiplier(bare.withAttachments(kit), GunDamageResolver.HitZone.HEAD);
                double left = Math.max(0.0, gun.base - gun.minus), hit = Math.max(0.0, kit.damage(gun.base) - gun.minus);
                double gain = left > 0.0 ? hit / left : 1.0;
                double more = !pack ? 1.0 : bare.pellets >= 2 ? Math.min(1.5, with) / Math.min(1.5, without) : with / without;
                GunBalance.Blast blast = guns.balance.blast(id, false);
                double extra = blast == null ? 0.0 : blast.damage();
                assertEquals(guns.balance.bullet(id, raw.body() * gain, gain, extra, false, 1.0, 0, FirearmProtection.Worn.NOTHING, 0.0),
                        gun.shown(kit.damage(gun.base), 0.0, false, extra > 0, most), 0.002, id);
                assertEquals(guns.balance.bullet(id, raw.head() * gain * more, gain * more, extra, true, 1.0, 0, FirearmProtection.Worn.NOTHING, 0.0),
                        gun.shown(kit.damage(gun.base), kit.headShotMultiplier(gun.headBase), true, extra > 0, most), 0.002, id);
            }
        }
    }

    /** The same steps as GunNumbersClient of the mod. */
    private record Gun(float base, float minus, float body, float head, float bodyFactor, float headFactor,
                       float limit, float blast, float headBase, float headCap, byte flags) {
        Gun inMode(float damage, float headMore) {
            if (headBase <= 0) return this;
            float now = Math.max(0, headBase + headMore);
            float part = headCap > 0 ? Math.min(headCap, now) / Math.min(headCap, headBase) : now / headBase;
            return new Gun(Math.max(0, base + damage), minus, body, head * part, bodyFactor, headFactor, limit, blast, now, headCap, flags);
        }

        double shown(double attached, double headAttached, boolean onHead, boolean explodes, double most) {
            double more = !onHead || headBase <= 0 ? 1.0 : headCap > 0
                    ? Math.min(headCap, headAttached) / Math.min(headCap, headBase) : headAttached / headBase;
            double hit = Math.min(Math.max(0.0, attached - minus) * more, 1.4 * Math.max(0.0, base - minus))
                    * (onHead ? head * headFactor : body * bodyFactor);
            if (limit > 0) hit = Math.min(limit, hit);
            return Math.min(most, hit + (explodes ? blast : 0.0));
        }
    }

    private static int varInt(ByteBuf in) {
        int value = 0, shift = 0;
        byte part;
        do {
            part = in.readByte();
            value |= (part & 0x7F) << shift;
            shift += 7;
        } while (part < 0);
        return value;
    }
}
