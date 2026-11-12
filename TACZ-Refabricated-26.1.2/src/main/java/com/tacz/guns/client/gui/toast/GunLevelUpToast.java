package com.tacz.guns.client.gui.toast;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

import javax.annotation.Nullable;

/**
 * Renderable form of upstream's planned weapon-level toast.
 *
 * <p>The 26.2 rendering port is complete, but the upstream progression system that
 * would create this toast is not: {@code ServerMessageLevelUp} has no sender and
 * every level curve method currently returns zero. This class is therefore dormant.</p>
 */
@Environment(EnvType.CLIENT)
public class GunLevelUpToast implements Toast {
    private final Component title;
    private final Component subTitle;
    private final ItemStack icon;
    private Visibility wantedVisibility = Visibility.HIDE;

    public GunLevelUpToast(ItemStack icon, Component titleComponent, @Nullable Component subtitle) {
        this.icon = icon;
        this.title = titleComponent;
        this.subTitle = subtitle;
    }

    @Override
    public @NotNull Visibility getWantedVisibility() {
        return wantedVisibility;
    }

    @Override
    public void update(ToastManager manager, long timeSinceLastVisible) {
        this.wantedVisibility = timeSinceLastVisible >= 5000L ? Visibility.HIDE : Visibility.SHOW;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor gui, Font font, long timeSinceLastVisible) {
        gui.blitSprite(RenderPipelines.GUI_TEXTURED, Identifier.parse("toast/advancement"), 0, 0, this.width(), this.height());
        gui.text(font, this.title, 30, 7, 0xFFFFFF00);
        if (this.subTitle != null) {
            gui.text(font, this.subTitle, 30, 18, 0xFFFFFFFF);
        }
        gui.fakeItem(this.icon, 8, 8);
    }
}
