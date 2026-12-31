package cn.sh1rocu.tacz.mixin.client;

import com.tacz.guns.client.renderer.item.drop.DropPose;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 客户端掉落物始终与服务端的 paper 代理保持一致（真实模型只在渲染入口临时还原，见
 * {@link ItemEntityRendererProxyMixin}），所以这里不改物品，只推进比赛里掉落物的翻滚和落地姿态。
 */
@Mixin(ItemEntity.class)
public abstract class ItemEntityProxyMixin implements DropPose.Holder {
    @Unique
    private DropPose tacz$dropPose;

    @Override
    public DropPose tacz$dropPose() { return tacz$dropPose; }

    @Override
    public void tacz$dropPose(DropPose pose) { tacz$dropPose = pose; }

    @Inject(method = "tick", at = @At("TAIL"))
    private void tacz$movePose(CallbackInfo ci) {
        if (tacz$dropPose != null) tacz$dropPose.tick((ItemEntity) (Object) this);
    }
}
