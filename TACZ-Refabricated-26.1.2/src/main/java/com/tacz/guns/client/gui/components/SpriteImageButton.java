package com.tacz.guns.client.gui.components;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.client.renderer.RenderPipelines;

public class SpriteImageButton extends Button {
    private final Identifier texture;
    private final int u;
    private final int v;
    private final int textureWidth;
    private final int textureHeight;
    private final int atlasWidth;
    private final int atlasHeight;

    public SpriteImageButton(int pX, int pY, int pWidth, int pHeight, int u, int v, int textureHeight,
                              Identifier texture, int atlasWidth, int atlasHeight, OnPress pOnPress) {
        super(pX, pY, pWidth, pHeight, Component.empty(), pOnPress, DEFAULT_NARRATION);
        this.texture = texture;
        this.u = u;
        this.v = v;
        this.textureWidth = pWidth;
        this.textureHeight = textureHeight;
        this.atlasWidth = atlasWidth;
        this.atlasHeight = atlasHeight;
    }

    @Override
    public void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float pPartialTick) {
        graphics.blit(RenderPipelines.GUI_TEXTURED, texture, this.getX(), this.getY(),
                (float) u, (float) v, this.width, this.height, atlasWidth, atlasHeight);
    }
}
