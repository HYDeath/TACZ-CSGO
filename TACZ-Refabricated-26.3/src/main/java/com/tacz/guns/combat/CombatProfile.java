package com.tacz.guns.combat;

import com.tacz.guns.api.entity.GunHitZone;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Set;

public enum CombatProfile {
    CSGO_GLOCK(25.0F, 100.0F, 31.0F, 19.0F),
    CSGO_USP_P2000(30.0F, 120.0F, 37.0F, 23.0F),
    CSGO_P250(32.0F, 128.0F, 40.0F, 24.0F),
    CSGO_DEAGLE(53.0F, 212.0F, 66.0F, 40.0F),
    CSGO_AK47(30.0F, 120.0F, 37.0F, 23.0F),
    CSGO_M4A4(28.0F, 112.0F, 35.0F, 21.0F),
    CSGO_M4A1_S(32.0F, 128.0F, 40.0F, 24.0F),
    CSGO_AWP(98.0F, 392.0F, 122.0F, 73.0F),
    CF_COP357(44.0F, 115.0F, 53.0F, 33.0F),
    CF_USP(24.0F, 78.0F, 28.0F, 18.0F),
    CF_DEAGLE(40.0F, 117.0F, 49.0F, 30.0F),
    CF_AK47(30.0F, 119.0F, 36.0F, 23.0F),
    CF_M4A1(26.0F, 105.0F, 31.0F, 20.0F),
    CF_HK417(35.0F, 127.0F, 43.0F, 26.0F),
    CF_AWM(98.0F, 340.0F, 110.0F, 73.0F),
    // 通用武器类别 profile（100-HP 刻度基准，头×4/腹×1.25/四肢×0.75）。
    // SMG 胸部 18 → ×0.2 健康刻度 = 3.6/枪 → 无甲无头约 5-6 枪击杀。
    CSGO_SMG(18.0F, 72.0F, 22.5F, 13.5F),
    // MG 胸部 22 → ×0.2 = 4.4/枪 → 约 5 枪；持续火力，略强于 SMG、弱于步枪。
    CSGO_MG(22.0F, 88.0F, 27.5F, 16.5F),
    // 霰弹为「每弹丸」profile：15 → ×0.2 = 3/弹丸；近距离全部命中(如 8 丸)≈24 点，
    // 靠 authored 距离衰减表 + 散布实现「近强远弱、子弹是散的」。
    SHOTGUN(15.0F, 60.0F, 18.75F, 11.25F),
    DEFAULT(Float.NaN, Float.NaN, Float.NaN, Float.NaN);

    private static final float MINECRAFT_HEALTH_SCALE = 0.2F;
    private static final Map<Identifier, CombatProfile> EXACT_IDS = Map.ofEntries(
            id("cs2_wt:glock_18", CSGO_GLOCK),
            id("cs2_wt:usp", CSGO_USP_P2000),
            id("lradd:p250", CSGO_P250),
            id("cs2_wt:deagle", CSGO_DEAGLE),
            id("cs2_wt:ak47", CSGO_AK47),
            id("cs2_wt:m4a1", CSGO_M4A1_S),
            id("cs2_wt:awp", CSGO_AWP),
            id("vvipx:cophl", CF_COP357),
            id("tacz:ai_awp", CF_AWM),
            id("vvip:awmtl", CF_AWM)
    );
    private static final Set<String> CSGO_M4A4_PATHS = Set.of(
            "m4a4_yuanpi", "m4a4_fcjy", "m4a4_fswj", "m4a4_paoxiao");
    private static final Set<String> CSGO_M4A1S_PATHS = Set.of(
            "m4a1s_dhcl", "m4a1s_dhcl_s", "m4a1s_taix");

    private final float chest;
    private final float head;
    private final float stomach;
    private final float limbs;

    CombatProfile(float chest, float head, float stomach, float limbs) {
        this.chest = chest;
        this.head = head;
        this.stomach = stomach;
        this.limbs = limbs;
    }

    public float baseDamage(GunHitZone zone) {
        return switch (zone) {
            case HEAD -> head;
            case CHEST_ARMS -> chest;
            case STOMACH -> stomach;
            case LEGS -> limbs;
        } * MINECRAFT_HEALTH_SCALE;
    }

    public boolean isConfigured() {
        return Float.isFinite(chest);
    }

    public static CombatProfile resolve(Identifier gunId, @Nullable CombatProfile declared,
                                        @Nullable String indexType, int pelletCount) {
        if (declared != null) {
            return declared;
        }
        CombatProfile exact = EXACT_IDS.get(gunId);
        if (exact != null) {
            return exact;
        }
        if ("cs2guns".equals(gunId.getNamespace())) {
            String path = gunId.getPath();
            if (CSGO_M4A4_PATHS.contains(path)) return CSGO_M4A4;
            if (CSGO_M4A1S_PATHS.contains(path)) return CSGO_M4A1_S;
            if (path.startsWith("ak47_")) return CSGO_AK47;
            if (path.startsWith("awp_")) return CSGO_AWP;
            if (path.startsWith("usp_")) return CSGO_USP_P2000;
            if (path.startsWith("deagle_")) return CSGO_DEAGLE;
        }
        if ("vvip".equals(gunId.getNamespace())) {
            String path = gunId.getPath();
            if (path.startsWith("ak47")) return CF_AK47;
            if (path.startsWith("m4a1")) return CF_M4A1;
            if (path.startsWith("usp")) return CF_USP;
            if (path.startsWith("deagle")) return CF_DEAGLE;
            if (path.startsWith("awm")) return CF_AWM;
        }
        if ("vvipx".equals(gunId.getNamespace()) && gunId.getPath().startsWith("m4a1")) {
            return CF_M4A1;
        }
        // 按武器类别兜底：仅对 100-HP 刻度枪包生效。
        // 这些包的 SMG/MG/霰弹未逐个映射，若落到 DEFAULT 会用 100-HP 原始伤害打 20-HP 玩家 → 一枪秒。
        // 20-HP 刻度包（tacz/lradd/zyadd/cs2guns/mcs2）不在此列，DEFAULT 对它们是正确的，不能套缩放。
        // 映射到 cs2-weapon-schema-v3 的枪由 CombatDamageModel → Cs2WeaponRegistry 覆盖本枚举。
        if (HP100_NAMESPACES.contains(gunId.getNamespace()) && indexType != null) {
            switch (indexType) {
                case "smg" -> { return CSGO_SMG; }
                case "mg", "lmg", "machine_gun" -> { return CSGO_MG; }
                case "shotgun" -> { return SHOTGUN; }
                default -> { /* rifle/pistol/sniper 等交给上面的精确映射，未命中则 DEFAULT */ }
            }
        }
        return DEFAULT;
    }

    /** 采用 100-HP 刻度 authored 伤害的枪包。仅这些包需要按武器类别缩放，避免误伤 20-HP 原版刻度枪。 */
    private static final Set<String> HP100_NAMESPACES = Set.of("cs2_wt", "vvip", "vvipx");

    private static Map.Entry<Identifier, CombatProfile> id(String value, CombatProfile profile) {
        return Map.entry(Identifier.parse(value), profile);
    }
}
