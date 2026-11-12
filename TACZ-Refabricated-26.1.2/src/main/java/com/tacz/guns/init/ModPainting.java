package com.tacz.guns.init;

/**
 * Compatibility initializer retained for the common bootstrap sequence.
 *
 * <p>Painting variants are data-driven in 26.1.2. TACZ's blood_strike_1 definition is present at
 * {@code data/tacz/painting_variant/blood_strike_1.json} and included in Minecraft's placeable tag,
 * so no Java registry action is required.</p>
 */
public class ModPainting {
    public static void init() {
    }

    // 26.1.2: PaintingVariant 改为数据驱动注册表，已通过
    // data/tacz/painting_variant/blood_strike_1.json 注册，placeable 标签才能正确绑定。
}
