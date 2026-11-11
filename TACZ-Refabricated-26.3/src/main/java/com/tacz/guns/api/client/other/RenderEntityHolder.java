package com.tacz.guns.api.client.other;

import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

/**
 * 26.1.2 渲染状态不再携带 LivingEntity。在 extract 阶段缓存实体引用，
 * 供 HumanoidModel.setupAnim 恢复第三人称持枪手臂姿态。
 */
public interface RenderEntityHolder {
    @Nullable
    LivingEntity tacz$getEntity();

    void tacz$setEntity(@Nullable LivingEntity entity);
}
