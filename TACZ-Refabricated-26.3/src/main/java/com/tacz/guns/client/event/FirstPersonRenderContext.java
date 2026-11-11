package com.tacz.guns.client.event;

import com.tacz.guns.util.RenderHelper;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.renderer.SubmitNodeCollector;

/**
 * Binds the first-person {@link SubmitNodeCollector} so gun-hand extractors
 * ({@code RightHandRender}) can submit vanilla/YSM arms. Shared by the Punchy
 * wrap path and the RenderHandEvent path.
 */
@Environment(EnvType.CLIENT)
public final class FirstPersonRenderContext {
    private FirstPersonRenderContext() {}

    public static void runWithCollector(SubmitNodeCollector collector, Runnable action) {
        SubmitNodeCollector previous = RenderHelper.getCurrentHandSubmitNodeCollector();
        RenderHelper.setCurrentHandSubmitNodeCollector(collector);
        try {
            action.run();
        } finally {
            RenderHelper.setCurrentHandSubmitNodeCollector(previous);
        }
    }
}
