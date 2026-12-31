package com.tacz.guns.client.renderer.item;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.MipmapStrategy;
import net.minecraft.client.renderer.texture.ReloadableTexture;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.client.resources.metadata.texture.TextureMetadataSection;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * The icon of a gun, an attachment or ammunition at the size at which the screen shows it.
 *
 * <p>Packs bring icons of up to 3780 x 3780 pixels. Drawn 32 pixels wide, only every hundredth pixel was looked at, and
 * the icon became a mosaic. Here every pixel of the screen is the mean of the pixels it stands for.</p>
 */
public final class IconTexture extends ReloadableTexture {
    private record Key(Identifier slot, int pixels, boolean solid) {
    }

    /** Also those of other GUI scales: they are small, and to read the large files again takes a second. */
    private static final Map<Key, Identifier> ICONS = new HashMap<>();

    private final Identifier source;
    private final int pixels;
    private final boolean solid;

    private IconTexture(Identifier id, Key key) {
        super(id);
        this.source = key.slot();
        this.pixels = key.pixels();
        this.solid = key.solid();
    }

    /**
     * Only for icons of 16 units in a screen or the hotbar, on the render thread.
     *
     * @param solid the icon is drawn without blending: its pixels are there or not, with nothing between, or the soft
     *              ones at the edge would shine
     * @return the picture to draw from; the same one when nothing is known about it
     */
    public static Identifier of(Identifier slot, boolean solid) {
        Minecraft client = Minecraft.getInstance();
        Key key = new Key(slot, 16 * Math.max(1, client.getWindow().getGuiScale()), solid);
        Identifier known = ICONS.get(key);
        if (known != null) return known;
        Identifier icon = slot;
        if (client.getResourceManager().getResource(slot).isPresent()) {
            icon = Identifier.fromNamespaceAndPath("tacz", "icon/" + key.pixels() + (solid ? "s/" : "/") + slot.getNamespace() + "/" + slot.getPath());
            client.getTextureManager().registerAndLoad(icon, new IconTexture(icon, key));
        }
        ICONS.put(key, icon);
        return icon;
    }

    public static Identifier of(Identifier slot) {
        return of(slot, false);
    }

    @Override
    public TextureContents loadContents(ResourceManager packs) throws IOException {
        TextureMetadataSection flat = new TextureMetadataSection(false, true, MipmapStrategy.AUTO, 0.0f);
        try (InputStream in = packs.open(source)) {
            NativeImage image = NativeImage.read(in);
            if (image.getWidth() <= pixels && image.getHeight() <= pixels) return new TextureContents(image, flat);
            try (image) {
                int width = Math.min(pixels, image.getWidth()), height = Math.min(pixels, image.getHeight());
                int[] small = IconShrink.mean(image::getPixel, image.getWidth(), image.getHeight(), width, height);
                NativeImage icon = new NativeImage(width, height, false);
                for (int i = 0; i < small.length; i++) {
                    icon.setPixel(i % width, i / width, solid ? IconShrink.solid(small[i]) : small[i]);
                }
                return new TextureContents(icon, flat);
            }
        }
    }
}
