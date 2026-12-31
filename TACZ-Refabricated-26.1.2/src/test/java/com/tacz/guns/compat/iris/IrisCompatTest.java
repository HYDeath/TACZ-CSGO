package com.tacz.guns.compat.iris;

import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IrisCompatTest {
    public static class OldHandRenderer {
        public static final OldHandRenderer INSTANCE = new OldHandRenderer();
        boolean active;
        boolean solid;

        public boolean isActive() {
            return active;
        }

        public boolean isRenderingSolid() {
            return solid;
        }

        public boolean isHandTranslucent(ItemStack stack) {
            return stack == null;
        }
    }

    /** Iris 1.12.3 的样子：没有 INSTANCE，对象可能中途换掉。 */
    public static class NewHandRenderer extends HandState {
        static NewHandRenderer current = new NewHandRenderer();

        public static NewHandRenderer getInstance() {
            return current;
        }
    }

    public static class HandState {
        boolean active;
        boolean solid;

        public boolean isActive() {
            return active;
        }

        public boolean isRenderingSolid() {
            return solid;
        }

        public boolean isHandTranslucent(ItemStack stack) {
            return stack == null;
        }
    }

    @Test
    void readsTheFieldOfOlderIris() throws Exception {
        IrisCompat.HandRendererHandle handle = IrisCompat.HandRendererHandle.of(OldHandRenderer.class);
        assertFalse(handle.active());
        OldHandRenderer.INSTANCE.active = true;
        assertTrue(handle.active());
        assertFalse(handle.renderingSolid());
        OldHandRenderer.INSTANCE.solid = true;
        assertTrue(handle.renderingSolid());
        assertTrue(handle.translucent(null));
    }

    @Test
    void followsNewerIrisWhenItReplacesTheObject() throws Exception {
        IrisCompat.HandRendererHandle handle = IrisCompat.HandRendererHandle.of(NewHandRenderer.class);
        NewHandRenderer.current.active = true;
        assertTrue(handle.active());
        NewHandRenderer.current = new NewHandRenderer();
        assertFalse(handle.active());
        NewHandRenderer.current.solid = true;
        assertTrue(handle.renderingSolid());
    }

    @Test
    void anUnknownShapeIsAnErrorNotASilentNo() {
        assertThrows(ReflectiveOperationException.class, () -> IrisCompat.HandRendererHandle.of(String.class));
    }
}
