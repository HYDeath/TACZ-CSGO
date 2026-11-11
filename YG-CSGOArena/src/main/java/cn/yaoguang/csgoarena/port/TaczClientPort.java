package cn.yaoguang.csgoarena.port;

import java.util.UUID;

/**
 * Bridge-side confirmation that a player completed the TACZ client handshake.
 *
 * <p>Arena never imports Bridge types. Bridge registers this port after a
 * {@code tacz:} C2S packet (timestamp sync or any other gun/CSGO action) arrives.
 */
public interface TaczClientPort {
    boolean hasConfirmedHandshake(UUID playerId);
}
