package cn.yaoguang.csgoarena.service;

import java.util.List;
import java.util.stream.Collectors;

/** Lobby start: name unready combatants and remind them to ready up. */
public final class StartReadyPolicy {
    private StartReadyPolicy() {}

    public static String hostMessage(List<String> unreadyNames) {
        if (unreadyNames == null || unreadyNames.isEmpty()) return "还有选手未准备";
        String names = unreadyNames.stream()
                .map(StartReadyPolicy::safeName)
                .collect(Collectors.joining("、"));
        return "还有选手未准备：" + names;
    }

    public static String reminderTitle() {
        return "§e请先准备";
    }

    public static String reminderSubtitle() {
        return "§7房主已按下开始，请点击准备";
    }

    public static String reminderChat() {
        return "§e[Arena] 房主已开赛，请打开大厅点击 §a准备 §e后再开始。";
    }

    /** Snapshot toast consumed by the TACZ lobby overlay. */
    public static String reminderToast() {
        return "rgb:FFC247:FF8A3A:房主已开赛，请点击准备";
    }

    public static String hostChat(String reason) {
        return "§c[Arena] " + (reason == null || reason.isBlank() ? "还有选手未准备" : reason);
    }

    private static String safeName(String name) {
        if (name == null || name.isBlank()) return "未知玩家";
        return name;
    }
}
