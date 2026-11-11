package cn.yaoguang.taczbridge.throwables;

import org.bukkit.entity.Player;

/** Optional CSGO match query so smoke visibility can hide wall-blocked enemies. */
public interface MatchLosPort {
    MatchLosPort NONE = new MatchLosPort() {
        @Override public boolean combatantInLiveMatch(Player player) { return false; }
        @Override public boolean applyEnemyLos(Player viewer, Player target) { return false; }
    };

    boolean combatantInLiveMatch(Player player);

    boolean applyEnemyLos(Player viewer, Player target);

    default void onTargetRevealed(Player target) {}
}
