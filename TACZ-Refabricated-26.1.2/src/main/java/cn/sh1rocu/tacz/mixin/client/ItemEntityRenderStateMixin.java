package cn.sh1rocu.tacz.mixin.client;

import com.tacz.guns.client.renderer.item.drop.DropPose;
import com.tacz.guns.client.renderer.item.drop.DropView;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ItemEntityRenderState.class)
public abstract class ItemEntityRenderStateMixin implements DropView {
    @Unique
    private DropPose.View tacz$dropView;

    @Override
    public DropPose.View tacz$dropView() { return tacz$dropView; }

    @Override
    public void tacz$dropView(DropPose.View view) { tacz$dropView = view; }
}
