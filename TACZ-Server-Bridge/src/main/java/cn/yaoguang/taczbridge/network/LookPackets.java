package cn.yaoguang.taczbridge.network;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Reads where a player looks out of the game's own movement packets, which the plugin API does not show one by one. */
final class LookPackets {
    enum Kind { LOOK, TICK_END, OTHER }

    private static final ClassValue<Kind> KINDS = new ClassValue<>() {
        @Override
        protected Kind computeValue(Class<?> type) {
            String name = type.getName();
            if (name.endsWith("ServerboundClientTickEndPacket")) return Kind.TICK_END;
            return name.endsWith("ServerboundMovePlayerPacket$Rot") || name.endsWith("ServerboundMovePlayerPacket$PosRot")
                    ? Kind.LOOK : Kind.OTHER;
        }
    };
    /** {@code getYRot(float)} and {@code getXRot(float)} of a packet class; null when it has none. */
    private static final ClassValue<MethodHandle[]> ANGLES = new ClassValue<>() {
        @Override
        protected MethodHandle[] computeValue(Class<?> type) {
            try {
                MethodHandle[] angles = new MethodHandle[2];
                for (int i = 0; i < 2; i++) {
                    angles[i] = MethodHandles.publicLookup().unreflect(type.getMethod(i == 0 ? "getYRot" : "getXRot", float.class))
                            .asType(MethodType.methodType(float.class, Object.class, float.class));
                }
                return angles;
            } catch (ReflectiveOperationException unknown) {
                return null;
            }
        }
    };

    private LookPackets() {}

    static Kind kindOf(Object packet) { return KINDS.get(packet.getClass()); }

    /** @return null when this server's packet is built differently */
    static ShotAim look(Object packet) {
        MethodHandle[] angles = ANGLES.get(packet.getClass());
        if (angles == null) return null;
        try {
            float yaw = (float) angles[0].invokeExact(packet, 0.0f);
            float pitch = (float) angles[1].invokeExact(packet, 0.0f);
            return Float.isFinite(yaw) && Float.isFinite(pitch) ? new ShotAim(yaw, pitch) : null;
        } catch (Throwable broken) {
            return null;
        }
    }
}
