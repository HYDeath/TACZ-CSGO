package cn.yaoguang.taczbridge.integration;

import org.bukkit.entity.Player;

public final class PermissiveCombatGate implements CombatGate {
    @Override
    public boolean allows(Player player, TaczCombatAction action, String logicalItemId) {
        return true;
    }
}
