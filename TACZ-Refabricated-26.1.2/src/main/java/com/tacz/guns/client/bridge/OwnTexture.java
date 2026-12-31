package com.tacz.guns.client.bridge;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.MipmapStrategy;
import net.minecraft.client.renderer.texture.ReloadableTexture;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.client.resources.metadata.texture.TextureMetadataSection;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;

/** A picture of this mod that no resource pack replaces: with a transparent one somebody would see through the smoke. */
final class OwnTexture extends ReloadableTexture {
    OwnTexture(Identifier id) { super(id); }

    @Override
    public TextureContents loadContents(ResourceManager packs) throws IOException {
        String path = "/assets/" + resourceId().getNamespace() + "/" + resourceId().getPath();
        try (InputStream in = OwnTexture.class.getResourceAsStream(path)) {
            if (in == null) throw new FileNotFoundException(path);
            return new TextureContents(NativeImage.read(in), new TextureMetadataSection(true, true, MipmapStrategy.AUTO, 0.0f));
        }
    }
}
