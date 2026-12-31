package cn.sh1rocu.tacz.client;

import net.minecraft.client.Minecraft;

/** What {@link TestCode} finds when the tests are there. */
public final class TaczDevCode extends TestCode {
    @Override
    protected void tick(Minecraft client) {
        TaczDevWorld.tick(client);
        TaczDevPerf.tick(client);
        TaczDevSelfCheck.tick(client);
    }

    @Override
    protected boolean locked() { return TaczDevInputLock.locked(); }

    @Override
    protected boolean scripted() { return TaczDevInputLock.ON; }
}
