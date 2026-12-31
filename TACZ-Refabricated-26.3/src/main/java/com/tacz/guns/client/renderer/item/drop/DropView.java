package com.tacz.guns.client.renderer.item.drop;

import org.jetbrains.annotations.Nullable;

/** The render state of an item entity; without a view the game draws it as always. */
public interface DropView {
    @Nullable DropPose.View tacz$dropView();

    void tacz$dropView(@Nullable DropPose.View view);
}
