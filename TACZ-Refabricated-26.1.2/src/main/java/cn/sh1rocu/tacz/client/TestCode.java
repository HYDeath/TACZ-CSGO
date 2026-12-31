package cn.sh1rocu.tacz.client;

import net.minecraft.client.Minecraft;

/**
 * The way to the scripted tests of the project (the TaczDev classes), which can walk, aim and shoot by themselves. The
 * jar for players does not have them; the Gradle task devJar puts them into a jar of its own, to lie next to it.
 */
public abstract class TestCode {
    private static final TestCode THERE = find();

    protected abstract void tick(Minecraft client);

    /** Whether real keys and the mouse do nothing now. */
    protected abstract boolean locked();

    /** Whether this client is played by a script, without a grabbed mouse. */
    protected abstract boolean scripted();

    private static TestCode find() {
        try {
            return (TestCode) Class.forName("cn.sh1rocu.tacz.client.TaczDevCode").getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException none) {
            return null;
        }
    }

    static void tickAll(Minecraft client) {
        if (THERE != null) THERE.tick(client);
    }

    public static boolean locksInput() { return THERE != null && THERE.locked(); }

    public static boolean plays() { return THERE != null && THERE.scripted(); }
}
