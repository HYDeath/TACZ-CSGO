package com.tacz.guns.api.client.other;

/**
 * 26.1.2 后 ArmedEntityRenderState 不再携带 LivingEntity 引用，
 * 无法在 submit/submitArmWithItem 内直接判断“是否本地玩家第一人称视角”，
 * 改为在 ArmedEntityRenderState.extractArmedEntityRenderState 生成状态时打上标记，供后续渲染阶段读取。
 */
public interface LocalPlayerFlagged {
    boolean tacz$isLocalPlayer();

    void tacz$setLocalPlayer(boolean isLocalPlayer);
}
