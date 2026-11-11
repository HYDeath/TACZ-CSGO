package cn.sh1rocu.tacz.api.event;

import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;

@Environment(EnvType.CLIENT)
public abstract class RenderLivingEvent<T extends LivingEntity, M extends EntityModel<?>> extends BaseEvent {
    private final LivingEntityRenderState renderState;
    private final LivingEntityRenderer<?, ?, ?> renderer;
    private final PoseStack poseStack;
    private final SubmitNodeCollector submitNodeCollector;

    public static final Event<PostCallback> POST = EventFactory.createArrayBacked(PostCallback.class, callbacks -> event -> {
        for (PostCallback callback : callbacks) {
            callback.post(event);
        }
    });

    public interface PostCallback {
        void post(Post<?, ?> event);
    }

    protected RenderLivingEvent(LivingEntityRenderState renderState, LivingEntityRenderer<?, ?, ?> renderer, PoseStack poseStack,
                                SubmitNodeCollector submitNodeCollector) {
        this.renderState = renderState;
        this.renderer = renderer;
        this.poseStack = poseStack;
        this.submitNodeCollector = submitNodeCollector;
    }

    public LivingEntityRenderState getRenderState() {
        return renderState;
    }

    public LivingEntityRenderer<?, ?, ?> getRenderer() {
        return renderer;
    }

    public PoseStack getPoseStack() {
        return poseStack;
    }

    public SubmitNodeCollector getSubmitNodeCollector() {
        return submitNodeCollector;
    }

    public static class Post<T extends LivingEntity, M extends EntityModel<?>> extends RenderLivingEvent<T, M> {
        public Post(LivingEntityRenderState renderState, LivingEntityRenderer<?, ?, ?> renderer, PoseStack poseStack, SubmitNodeCollector submitNodeCollector) {
            super(renderState, renderer, poseStack, submitNodeCollector);
        }
    }
}
