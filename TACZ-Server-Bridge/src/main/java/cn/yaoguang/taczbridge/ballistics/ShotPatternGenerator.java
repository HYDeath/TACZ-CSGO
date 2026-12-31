package cn.yaoguang.taczbridge.ballistics;

import java.util.Locale;
import java.util.Random;

/** Pure bounded recoil and pellet-cone generation. Offsets are direction tangents. */
public final class ShotPatternGenerator {
    private static final double DEG_TO_TANGENT = Math.PI / 180.0;
    private static final double GOLDEN_ANGLE = Math.PI * (3.0 - Math.sqrt(5.0));
    private static final double[][] CS_PATTERN = {
            {0.00, 0.00}, {0.08, 0.18}, {-0.07, 0.34}, {0.12, 0.51},
            {-0.16, 0.68}, {-0.25, 0.83}, {-0.13, 0.99}, {0.10, 1.12},
            {0.30, 1.22}, {0.45, 1.31}, {0.31, 1.39}, {0.05, 1.46},
            {-0.24, 1.51}, {-0.48, 1.55}, {-0.35, 1.59}, {-0.08, 1.62},
            {0.22, 1.65}, {0.48, 1.68}, {0.34, 1.71}, {0.04, 1.74},
            {-0.28, 1.77}, {-0.50, 1.79}, {-0.27, 1.81}, {0.08, 1.83}
    };

    private ShotPatternGenerator() {}

    public static final double FIRE_WEIGHT = 0.45;
    public static final double SPREADSHEET_TO_TACZ_RAW = 0.1;

    public static Result generate(String gunId, int pellets, double rawInaccuracy,
                                  BallisticSessionStore.Shot shot) {
        return generate(gunId, pellets, rawInaccuracy, shot, null, 0.0);
    }

    public static Result generate(String gunId, int pellets, double rawInaccuracy,
                                  BallisticSessionStore.Shot shot, Double coneOverride) {
        return generate(gunId, pellets, rawInaccuracy, shot, coneOverride, 0.0);
    }

    public static Result generate(String gunId, int pellets, double rawInaccuracy,
                                  BallisticSessionStore.Shot shot, Double coneOverride,
                                  double fireSpreadsheet) {
        return generate(gunId, pellets, rawInaccuracy, shot, coneOverride, fireSpreadsheet, 1.0, false);
    }

    public static Result generate(String gunId, int pellets, double rawInaccuracy,
                                  BallisticSessionStore.Shot shot, Double coneOverride,
                                  double fireSpreadsheet, double movementScale, boolean scaleRecoil) {
        Random random = new Random(shot.seed());
        WeaponClass weaponClass = inferWeaponClass(gunId, pellets);
        int count = Math.max(1, Math.min(32, pellets));
        double recoilMul = scaleRecoil ? stillRecoilMultiplier(movementScale) : 1.0;
        double movementCone = resolveConeDegrees(rawInaccuracy, weaponClass, pellets, coneOverride);
        double fireCone = 0.0;
        if (count == 1 && fireSpreadsheet > 0.0 && shot.shotIndex() > 0) {
            fireCone = fireConeDegrees(weaponClass, shot.shotIndex(), fireSpreadsheet) * recoilMul;
        }
        Offset center = isCfStyle(gunId)
                ? cfCenter(weaponClass, shot, random, recoilMul)
                : csCenter(weaponClass, shot, random, recoilMul);

        Offset[] pelletOffsets = new Offset[count];
        if (count == 1) {
            // Movement/stance cone is a full random radius. Burst fire adds a second cone.
            // First-shot bloom no longer shrinks the movement penalty.
            double randomRadius = movementCone + fireCone;
            pelletOffsets[0] = center.add(randomGaussian(random, randomRadius));
        } else {
            double rotation = random.nextDouble() * Math.PI * 2.0;
            for (int i = 0; i < count; i++) {
                double radius = Math.sqrt((i + 0.5) / count) * movementCone;
                double angle = rotation + i * GOLDEN_ANGLE;
                double jitter = movementCone * 0.07;
                double x = Math.cos(angle) * radius + bounded(random) * jitter;
                double y = Math.sin(angle) * radius + bounded(random) * jitter;
                double length = Math.hypot(x, y);
                if (length > movementCone) {
                    x *= movementCone / length;
                    y *= movementCone / length;
                }
                pelletOffsets[i] = center.add(degrees(x, y));
            }
        }
        return new Result(pelletOffsets);
    }

    /**
     * CS2 shot: one random offset within the inaccuracy for the whole shot, plus
     * one within the spread for every pellet. Both are uniform in angle and in
     * distance, so most bullets land near the middle.
     *
     * @param inaccuracy  without the spread, in spreadsheet units
     * @param recoilInAim the bullet is already turned by the pattern of the gun
     */
    public static Result generateCs2(String gunId, int pellets, double inaccuracy, double spread,
                                     BallisticSessionStore.Shot shot, boolean recoilInAim) {
        Random random = new Random(shot.seed());
        int count = Math.max(1, Math.min(32, pellets));
        // Recoil does not depend on movement; an older client already turns the view.
        Offset center = recoilInAim || shot.shotIndex() == 0 ? new Offset(0.0, 0.0)
                : csCenter(inferWeaponClass(gunId, pellets), shot, random, stillRecoilMultiplier(0.0));
        center = center.add(uniform(random, inaccuracy));
        Offset[] result = new Offset[count];
        for (int i = 0; i < count; i++) result[i] = center.add(uniform(random, spread));
        return new Result(result);
    }

    private static Offset uniform(Random random, double spreadsheet) {
        double angle = random.nextDouble() * Math.PI * 2.0;
        double radius = random.nextDouble() * Math.max(0.0, spreadsheet)
                * cn.yaoguang.taczbridge.cs2data.Cs2Accuracy.SPREADSHEET_TO_ENGINE;
        return new Offset(Math.cos(angle) * radius, Math.sin(angle) * radius);
    }

    public static double fireWeight(WeaponClass weaponClass) {
        return weaponClass == WeaponClass.SMG ? 0.25 : FIRE_WEIGHT;
    }

    public static int fireBurstCap(WeaponClass weaponClass) {
        return weaponClass == WeaponClass.SMG ? 8 : 10;
    }

    /** 0 = standing (half climb), 1 = full run (slightly above legacy climb). */
    public static double stillRecoilMultiplier(double movementScale) {
        return 0.50 + 0.65 * clamp(movementScale, 0.0, 1.0);
    }

    /** Hip-fire floor of guns without CS2 data. */
    public static double applyHipFireFloor(double coneDegrees, WeaponClass weaponClass) {
        double floor = switch (weaponClass) {
            case RIFLE, MACHINE_GUN -> 3.0;
            case SMG, PISTOL -> 4.0;
            default -> 0.0;
        };
        return Math.max(coneDegrees, floor);
    }

    public static double fireRaw(WeaponClass weaponClass, int shotIndex, double fireSpreadsheet) {
        if (shotIndex <= 0 || fireSpreadsheet <= 0.0) return 0.0;
        return fireSpreadsheet * Math.min(shotIndex, fireBurstCap(weaponClass))
                * fireWeight(weaponClass) * SPREADSHEET_TO_TACZ_RAW;
    }

    public static double fireConeDegrees(WeaponClass weaponClass, int shotIndex, double fireSpreadsheet) {
        return resolveConeDegrees(fireRaw(weaponClass, shotIndex, fireSpreadsheet), weaponClass, 1, null);
    }

    public static double resolveConeDegrees(double raw, WeaponClass weaponClass, int pellets,
                                            Double coneOverride) {
        if (coneOverride != null && Double.isFinite(coneOverride) && coneOverride > 0.0) {
            return coneOverride;
        }
        return normalizedConeDegrees(raw, weaponClass, pellets);
    }

    public static double normalizedConeDegrees(double raw, WeaponClass weaponClass, int pellets) {
        double finite = Double.isFinite(raw) ? Math.max(0.0, raw) : 0.0;
        if (pellets > 1 || weaponClass == WeaponClass.SHOTGUN) {
            // 霰弹：输入上限提到 20（gun_damage.yml 有 53 项 >8，原先全被夹死、改配置无效——问题5），
            // 输出上限放宽到 6.0，使配置散布真正影响弹幕大小。
            return clamp(0.90 + Math.min(finite, 20.0) * 0.42, 1.25, 6.0);
        }
        // 单发武器：classScale 提高、输入上限 8→20、输出上限 2.35→7.0，让每把枪的 inaccuracy
        // 以及 stand/move 差值真正驱动散布锥大小（问题5：改配置无效、移动不更散）。
        // 狙击枪保持极小散布（栓动精确武器，点射打哪是哪）。
        double classScale = switch (weaponClass) {
            case SNIPER -> 0.22;
            case PISTOL -> 0.55;
            case SMG -> 0.85;
            case RIFLE -> 0.58;
            case MACHINE_GUN -> 0.58;
            default -> 0.55;
        };
        double outputCap = weaponClass == WeaponClass.SNIPER ? 2.35 : 9.0;
        return clamp(0.04 + Math.min(finite, 20.0) * classScale, 0.05, outputCap);
    }

    private static Offset csCenter(WeaponClass weaponClass, BallisticSessionStore.Shot shot,
                                   Random random, double recoilMul) {
        double[] point = CS_PATTERN[Math.min(shot.shotIndex(), CS_PATTERN.length - 1)];
        double scale = recoilScale(weaponClass) * recoilMul;
        // 确定性弹道（固定的 CS 竖直爬升）权重下调至 0.45——原来它主导整条弹道，导致「有规律都在
        // 中心点、改配置无效」（问题5）。降权后由 generate() 里 config 驱动的随机 bloom 主导视觉散布，
        // 竖直爬升只作为底噪保留后坐力手感。
        double climbWeight = 0.24;
        double secretX = bounded(random) * 0.055;
        double secretY = bounded(random) * 0.035;
        return degrees((point[0] * climbWeight + shot.burstBias() * 0.20 + secretX) * scale,
                (point[1] * climbWeight + secretY) * scale);
    }

    private static Offset cfCenter(WeaponClass weaponClass, BallisticSessionStore.Shot shot,
                                   Random random, double recoilMul) {
        int index = shot.shotIndex();
        double rise = Math.min(index, 8) / 8.0;
        double scale = recoilScale(weaponClass) * recoilMul;
        double horizontal = index < 3 ? shot.horizontalDrift() * 0.10
                : shot.horizontalDrift() * (0.22 + rise * 0.48);
        double vertical = (0.12 + rise * 1.45 + bounded(random) * 0.055) * scale;
        return degrees(horizontal * scale, vertical);
    }

    public static double nextCfDrift(double current, long seed, int shotIndex) {
        Random random = new Random(seed ^ 0xA0761D6478BD642FL);
        if (shotIndex < 3) return current * 0.5;
        return clamp(current * 0.78 + bounded(random) * 0.34, -1.0, 1.0);
    }

    public static boolean isCfStyle(String gunId) {
        String namespace = namespace(gunId);
        return switch (namespace) {
            case "vvip", "vvipx", "x27", "zyadd", "lradd" -> true;
            default -> false;
        };
    }

    public static WeaponClass inferWeaponClass(String gunId, int pellets) {
        String id = gunId == null ? "" : gunId.toLowerCase(Locale.ROOT);
        if (pellets > 1 || contains(id, "mag7", "shotgun", "spas", "m870", "m1014",
                "xm1014", "aa12", "saiga", "ksg", "nova")) return WeaponClass.SHOTGUN;
        if (contains(id, "98kxs", "awmtl", "huimie", "m200huanshen")) return WeaponClass.SNIPER;
        if (contains(id, "cophl")) return WeaponClass.PISTOL;
        if (contains(id, "jtlly", "pl", "tmxll", "cbjdf", "cbjdf6")) return WeaponClass.MACHINE_GUN;
        if (contains(id, "awp", "sniper", "axmc", "m700", "m24", "kar98", "mosin",
                "springfield", "timeless50")) return WeaponClass.SNIPER;
        if (contains(id, "glock", "usp", "deagle", "pistol", "p320", "m1911",
                "revolver", "taurus", "cz75")) return WeaponClass.PISTOL;
        if (contains(id, "mp5", "mp7", "mp9", "mac10", "p90", "ump", "uzi",
                "vector", "smg")) return WeaponClass.SMG;
        if (contains(id, "m249", "minigun", "gatling", "mg", "machinegun", "rpk", "pkm")) return WeaponClass.MACHINE_GUN;
        return WeaponClass.RIFLE;
    }

    private static double recoilScale(WeaponClass weaponClass) {
        return switch (weaponClass) {
            case SNIPER -> 1.20;
            case PISTOL -> 0.95;
            case SMG -> 1.05;
            case SHOTGUN -> 0.90;
            case MACHINE_GUN -> 0.82;
            case RIFLE -> 1.0;
        };
    }

    private static Offset randomGaussian(Random random, double radiusDegrees) {
        if (!(radiusDegrees > 0.0)) {
            return degrees(0.0, 0.0);
        }
        double radius = Math.min(radiusDegrees, Math.abs(random.nextGaussian()) * radiusDegrees * 0.45);
        double angle = random.nextDouble() * Math.PI * 2.0;
        return degrees(Math.cos(angle) * radius, Math.sin(angle) * radius);
    }

    private static Offset degrees(double x, double y) {
        return new Offset(Math.tan(x * DEG_TO_TANGENT), Math.tan(y * DEG_TO_TANGENT));
    }

    private static double bounded(Random random) {
        return (random.nextDouble() + random.nextDouble() + random.nextDouble() - 1.5) / 1.5;
    }

    private static boolean contains(String value, String... needles) {
        for (String needle : needles) if (value.contains(needle)) return true;
        return false;
    }

    private static String namespace(String gunId) {
        if (gunId == null) return "";
        int colon = gunId.indexOf(':');
        return (colon < 0 ? gunId : gunId.substring(0, colon)).toLowerCase(Locale.ROOT);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    public enum WeaponClass { RIFLE, SMG, PISTOL, SNIPER, SHOTGUN, MACHINE_GUN }
    public record Offset(double x, double y) {
        Offset add(Offset other) { return new Offset(x + other.x, y + other.y); }
    }
    public record Result(Offset[] pellets) {}
}
