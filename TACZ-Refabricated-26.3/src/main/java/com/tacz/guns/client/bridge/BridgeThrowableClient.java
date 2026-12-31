package com.tacz.guns.client.bridge;

import com.tacz.guns.compat.lrtactical.ThrowableCompatData;
import com.tacz.guns.entity.ThrowableCompatEntity;
import com.tacz.guns.resource.CommonAssetsManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

public final class BridgeThrowableClient {
    private static final int MAX_ACTIVE = 256;
    private static final Map<Integer, ThrowableCompatEntity> ACTIVE = new HashMap<>();
    /**
     * 这里造的投掷物只有本客户端有，编号也得自己给：26.3 起，没编号就加进世界会直接抛错，谁都看不见投掷物。
     *
     * <p>用负数，服务器只发正数。不能用数据包里的编号，那是服务器上一个隐形盔甲架，这边已经有它了。</p>
     */
    private static int nextId = -1_000_000;

    private BridgeThrowableClient() {}

    /** 进出服务器时清掉：断线时还在飞的那些，会把整个旧世界留在内存里。 */
    public static void clear() {
        ACTIVE.clear();
    }

    public static void update(int entityId, Identifier id, double x, double y, double z,
                              double vx, double vy, double vz, boolean alive) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            LocalPlayer player = minecraft.player;
            if (player == null || minecraft.level == null) return;
            ThrowableCompatEntity current = ACTIVE.get(entityId);
            // Entries from an earlier world or connection: entity ids are reused by the next server.
            if (current != null && (current.isRemoved() || current.level() != minecraft.level)) {
                ACTIVE.remove(entityId);
                current = null;
            }
            if (!alive) {
                if (current != null) current.discard();
                ACTIVE.remove(entityId);
                return;
            }
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                    || !Double.isFinite(vx) || !Double.isFinite(vy) || !Double.isFinite(vz)) return;
            if (current == null) {
                if (ACTIVE.size() >= MAX_ACTIVE) {
                    ACTIVE.values().removeIf(entity -> entity.isRemoved() || entity.level() != minecraft.level);
                    if (ACTIVE.size() >= MAX_ACTIVE) return;
                }
                ThrowableCompatData data = CommonAssetsManager.get().getThrowableIndex(id);
                if (data == null) return;
                current = new ThrowableCompatEntity(minecraft.level, player, id, data,
                        Math.max(1, data.data().entity().lifeTime()));
                current.setNoGravity(true);
                current.setId(nextId--);
                current.snapTo(x, y, z); // 连同上一刻的位置，不然第一帧会从别处滑过来
                minecraft.level.addEntity(current);
                ACTIVE.put(entityId, current);
            }
            current.keepAlive();
            current.setPos(x, y, z);
            current.setDeltaMovement(new Vec3(vx, vy, vz));
        });
    }
}
