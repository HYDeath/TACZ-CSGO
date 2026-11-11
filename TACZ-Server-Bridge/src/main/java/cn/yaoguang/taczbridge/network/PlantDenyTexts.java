package cn.yaoguang.taczbridge.network;

/** Player-facing C4 plant deny reasons. Kept off TaczShootHandler so tests stay Bukkit-free. */
public final class PlantDenyTexts {
    private PlantDenyTexts() {}

    public static String of(String reason) {
        if (reason == null) return "无法下包";
        return switch (reason) {
            case "outside bomb site" -> "不在包点范围内";
            case "player is not the bomb carrier" -> "你不是持包手";
            case "round is not plantable" -> "现在还不能下包";
            case "not in a defusal room" -> "当前不是拆弹模式";
            case "bomb service unavailable" -> "拆弹模式未就绪";
            default -> reason;
        };
    }
}
