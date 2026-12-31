package cn.yaoguang.taczbridge.network;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Set;
import java.util.UUID;

/** The game's own requests of a spectator to look through somebody else. */
final class CameraPackets {
    /** The menu with the names of the players. */
    private static final String MENU = "ServerboundTeleportToEntityPacket";
    /** A click on somebody, by the names of 26.1 and 26.3. */
    private static final Set<String> CLICK = Set.of("ServerboundSpectateEntityPacket", "ServerboundSpectatorActionPacket");

    private static final ClassValue<Boolean> ONE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return MENU.equals(type.getSimpleName()) || CLICK.contains(type.getSimpleName());
        }
    };
    /** Where a packet of the menu keeps the player; null for every other one. */
    private static final ClassValue<Field[]> PLAYER = new ClassValue<>() {
        @Override
        protected Field[] computeValue(Class<?> type) {
            if (!MENU.equals(type.getSimpleName())) return new Field[0];
            for (Field field : type.getDeclaredFields()) {
                if (field.getType() != UUID.class || Modifier.isStatic(field.getModifiers())) continue;
                try {
                    field.setAccessible(true);
                    return new Field[]{field};
                } catch (RuntimeException closed) {
                    return new Field[0];
                }
            }
            return new Field[0];
        }
    };

    private CameraPackets() {}

    static boolean isOne(Object packet) { return ONE.get(packet.getClass()); }

    /** @return the player who was picked in the menu, null when the packet names none */
    static UUID wanted(Object packet) {
        Field[] player = PLAYER.get(packet.getClass());
        if (player.length == 0) return null;
        try {
            return (UUID) player[0].get(packet);
        } catch (IllegalAccessException closed) {
            return null;
        }
    }
}
