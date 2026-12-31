package cn.sh1rocu.tacz.mixin.accessor;

import net.minecraft.client.gui.Gui;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Titles and the action bar, which the match HUD draws itself. */
@Mixin(Gui.class)
public interface HudAccessor {
    @Accessor("title") Component tacz$title();
    @Accessor("subtitle") Component tacz$subtitle();
    @Accessor("titleTime") int tacz$titleTime();
    @Accessor("titleFadeInTime") int tacz$titleFadeInTime();
    @Accessor("titleStayTime") int tacz$titleStayTime();
    @Accessor("titleFadeOutTime") int tacz$titleFadeOutTime();
    @Accessor("overlayMessageString") Component tacz$message();
    @Accessor("overlayMessageTime") int tacz$messageTime();
}
