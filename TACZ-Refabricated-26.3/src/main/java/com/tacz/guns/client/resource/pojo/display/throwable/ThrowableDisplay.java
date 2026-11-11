package com.tacz.guns.client.resource.pojo.display.throwable;

import com.google.gson.annotations.SerializedName;
import com.tacz.guns.client.resource.pojo.display.IDisplay;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

public class ThrowableDisplay implements IDisplay {
    @SerializedName("model") private Identifier model;
    @SerializedName("animation") private Identifier animation;
    @SerializedName("state_machine") private Identifier stateMachine;
    @SerializedName("texture") private Identifier texture;
    @SerializedName(value = "slot", alternate = {"slot_texture"}) private Identifier slotTexture;

    @Override
    public void init() {
        if (texture != null) texture = converter.idToFile(texture);
        if (slotTexture != null) slotTexture = converter.idToFile(slotTexture);
    }
    public Identifier getModel() { return model; }
    public Identifier getAnimation() { return animation; }
    public Identifier getStateMachine() { return stateMachine; }
    public Identifier getTexture() { return texture; }
    @Nullable public Identifier getSlotTexture() { return slotTexture; }
}
