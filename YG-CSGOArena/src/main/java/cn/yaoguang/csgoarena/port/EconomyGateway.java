package cn.yaoguang.csgoarena.port;

import java.util.UUID;

/** Minimal player-balance operations, backed by Vault on a live server. */
public interface EconomyGateway {
    boolean has(UUID player, long amount);

    boolean withdraw(UUID player, long amount);

    boolean deposit(UUID player, long amount);
}
