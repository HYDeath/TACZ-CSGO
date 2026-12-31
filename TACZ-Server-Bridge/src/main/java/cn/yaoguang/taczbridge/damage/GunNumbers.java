package cn.yaoguang.taczbridge.damage;

import cn.yaoguang.taczbridge.cs2data.Cs2DamagePipeline;
import cn.yaoguang.taczbridge.cs2data.Cs2WeaponDefinition;
import cn.yaoguang.taczbridge.cs2data.Cs2WeaponRegistry;
import cn.yaoguang.taczbridge.item.FireModes;
import cn.yaoguang.taczbridge.network.TaczShootHandler;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * What the guns really do to a player outside of matches, for the text on the gun. The pack of the client only
 * knows the numbers from before the balance.
 *
 * <p>Wire: VarInt version 1, float the most one hit takes, VarInt count, then for each gun VarInt length and UTF-8 id,
 * float base (what the attachments start from), float minus (taken off after them), float body and head (health for
 * each point that is left, a whole trigger pull), float factor for the body and for the head, float most (0: no limit),
 * float blast, float what the attachments start from for a head shot (0: they do not change it) and the most that may
 * come of it (0: no limit), byte (2: explodes with every round). No guns: the balance is off.
 */
public final class GunNumbers {
    /** What the shot loop takes off a machine gun without CS2 numbers. */
    private static final double MACHINE_GUN = 0.5;
    /** The most a head multiplies the hit of a shotgun of the packs. */
    private static final double SHOTGUN_HEAD = 1.5;
    /** Where the numbers are taken, in blocks, as in gun_balance.yml. The first step of many packs ends below arm's length. */
    static final double DISTANCE = 5.0;

    private GunNumbers() { }

    /** One trigger pull with every pellet on the same part, on the 20-health scale, as the shot loop adds it up. */
    public record Raw(double body, double head, double limb, double armorIgnore) { }

    public static Raw raw(GunDamageResolver damage, Cs2WeaponRegistry cs2, String id, double distance) {
        return raw(damage, cs2, id, distance, FireModes.Mode.PLAIN);
    }

    /** The packs change the damage with the fire mode, CS2 does not. */
    static Raw raw(GunDamageResolver damage, Cs2WeaponRegistry cs2, String id, double distance, FireModes.Mode mode) {
        GunDamageResolver.Profile profile = damage.get(id).inMode(mode);
        Cs2WeaponDefinition weapon = cs2.outsideMatch(id);
        if (weapon != null) {
            double pellet = Cs2DamagePipeline.toMinecraft20Hp(Cs2DamagePipeline.rangeDamage(weapon, distance));
            double all = pellet * Math.min(weapon.pellets, 64);
            return new Raw(all * Cs2DamagePipeline.hitboxMultiplier(weapon, GunDamageResolver.HitZone.CHEST),
                    all * Cs2DamagePipeline.hitboxMultiplier(weapon, GunDamageResolver.HitZone.HEAD),
                    all * Cs2DamagePipeline.hitboxMultiplier(weapon, GunDamageResolver.HitZone.LIMB),
                    Math.min(1.0, Cs2DamagePipeline.armorFactor(weapon)));
        }
        double all = damage.normalizeDamage(profile.damageAtDistance(distance));
        if (TaczShootHandler.isMachineGun(id)) all = Math.max(0.0, all - MACHINE_GUN);
        double head = damage.zoneMultiplier(profile, GunDamageResolver.HitZone.HEAD);
        if (profile.pellets >= 2) head = Math.min(head, SHOTGUN_HEAD);
        return new Raw(all * damage.zoneMultiplier(profile, GunDamageResolver.HitZone.CHEST), all * head,
                all * damage.zoneMultiplier(profile, GunDamageResolver.HitZone.LIMB), profile.armorIgnore);
    }

    public static byte[] encode(GunBalance balance, GunDamageResolver damage, Cs2WeaponRegistry cs2) {
        List<String> ids = balance.enabled() ? balance.guns() : List.of();
        ByteBuf out = Unpooled.buffer();
        writeVarInt(out, 1);
        out.writeFloat((float) Math.min(balance.settings().hardestHit(), balance.settings().maxLoss()));
        writeVarInt(out, ids.size());
        for (String id : ids) {
            byte[] name = id.getBytes(StandardCharsets.UTF_8);
            writeVarInt(out, name.length);
            out.writeBytes(name);
            Cs2WeaponDefinition weapon = cs2.outsideMatch(id);
            double base = weapon != null ? Cs2DamagePipeline.rangeDamage(weapon, DISTANCE) : damage.get(id).damageAtDistance(DISTANCE);
            double point = base > 0.0 && weapon == null ? damage.normalizeDamage(base) / base : 0.0;
            double minus = point > 0.0 && TaczShootHandler.isMachineGun(id) ? MACHINE_GUN / point : 0.0;
            double left = Math.max(1.0e-6, base - minus);
            Raw raw = raw(damage, cs2, id, DISTANCE);
            GunBalance.Factor factor = balance.factor(id);
            GunBalance.Blast blast = factor.blast();
            out.writeFloat((float) base);
            out.writeFloat((float) minus);
            out.writeFloat((float) (raw.body() / left));
            out.writeFloat((float) (raw.head() / left));
            out.writeFloat((float) factor.body());
            out.writeFloat((float) (factor.body() * factor.head()));
            out.writeFloat(factor.most() == Double.MAX_VALUE ? 0.0f : (float) factor.most());
            out.writeFloat(blast == null ? 0.0f : (float) blast.damage());
            out.writeFloat(weapon != null ? 0.0f : (float) damage.zoneMultiplier(damage.get(id), GunDamageResolver.HitZone.HEAD));
            out.writeFloat(weapon == null && damage.get(id).pellets >= 2 ? (float) SHOTGUN_HEAD : 0.0f);
            out.writeByte(blast != null && blast.always() ? 2 : 0);
        }
        return ByteBufUtil.getBytes(out);
    }

    private static void writeVarInt(ByteBuf out, int value) {
        while ((value & ~0x7F) != 0) {
            out.writeByte(value & 0x7F | 0x80);
            value >>>= 7;
        }
        out.writeByte(value);
    }
}
