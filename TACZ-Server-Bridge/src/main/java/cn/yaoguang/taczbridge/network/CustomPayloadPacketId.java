package cn.yaoguang.taczbridge.network;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Finds the wire id of the play-phase serverbound {@code minecraft:custom_payload}
 * packet of the running server, so {@link TaczPayloadPreDecoder} only intercepts
 * real custom-payload packets.
 *
 * <p>Two independent sources are tried:
 * <ol>
 *   <li>the server's own protocol table,
 *       {@code GameProtocols.SERVERBOUND_TEMPLATE.details().listPackets(visitor)},
 *       read by reflection;</li>
 *   <li>ProtocolLib's {@code PacketType.Play.Client.CUSTOM_PAYLOAD.getCurrentId()}.</li>
 * </ol>
 * The server's table is what its packet codec is built from, so it is the
 * authority. ProtocolLib's id can be a value hard-coded for another game version,
 * so it only serves as a cross-check: a ProtocolLib answer on its own is not
 * enough, and a disagreement makes the id unknown. Enforcing a wrong id would
 * stop every TACZ payload, while an unknown id only keeps the pre-decoder's old,
 * id-agnostic matching.
 */
public final class CustomPayloadPacketId {

    /** The id could not be determined reliably. */
    public static final int UNKNOWN = -1;

    static final String GAME_PROTOCOLS = "net.minecraft.network.protocol.game.GameProtocols";
    static final String SERVERBOUND_TEMPLATE = "SERVERBOUND_TEMPLATE";
    static final String PROTOCOLLIB_PLAY_CLIENT = "com.comphenix.protocol.PacketType$Play$Client";
    static final String CUSTOM_PAYLOAD_ID = "minecraft:custom_payload";

    private CustomPayloadPacketId() {}

    /** Outcome of a detection run; {@code problems} explains an {@link #UNKNOWN} id. */
    public record Result(int packetId, String source, List<String> problems) {
        public boolean reliable() { return packetId >= 0; }
    }

    /** Detects the id with the server's class loader (for NMS) and ProtocolLib's. */
    public static Result detect(ClassLoader serverLoader, ClassLoader pluginLoader) {
        List<String> problems = new ArrayList<>();
        int fromServer = fromServerProtocol(serverLoader, problems::add);
        int fromProtocolLib = fromProtocolLib(pluginLoader, problems::add);
        return combine(fromServer, fromProtocolLib, problems);
    }

    static Result combine(int fromServer, int fromProtocolLib, List<String> problems) {
        if (fromServer >= 0 && fromProtocolLib >= 0 && fromServer != fromProtocolLib) {
            problems.add("server protocol says " + fromServer + " but ProtocolLib says " + fromProtocolLib);
            return new Result(UNKNOWN, "none", List.copyOf(problems));
        }
        if (fromServer >= 0) {
            return new Result(fromServer, fromProtocolLib >= 0 ? "server protocol + ProtocolLib" : "server protocol",
                    List.copyOf(problems));
        }
        if (fromProtocolLib >= 0) {
            problems.add("ProtocolLib alone (id " + fromProtocolLib + ") is not trusted");
        }
        return new Result(UNKNOWN, "none", List.copyOf(problems));
    }

    static int fromServerProtocol(ClassLoader loader, Consumer<String> problems) {
        try {
            Class<?> protocols = Class.forName(GAME_PROTOCOLS, true, loader);
            Object template = protocols.getField(SERVERBOUND_TEMPLATE).get(null);
            return fromProtocolTemplate(template, problems);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            problems.accept("server protocol lookup failed: " + error);
            return UNKNOWN;
        }
    }

    /**
     * Walks {@code template.details().listPackets(visitor)} and returns the id of the
     * single serverbound {@code minecraft:custom_payload} entry.
     */
    static int fromProtocolTemplate(Object template, Consumer<String> problems) {
        try {
            Object details = publicMethod(template.getClass(), "details").invoke(template);
            Method listPackets = null;
            for (Method method : publicMethods(details.getClass())) {
                if (method.getName().equals("listPackets") && method.getParameterCount() == 1
                        && method.getParameterTypes()[0].isInterface()) {
                    listPackets = method;
                    break;
                }
            }
            if (listPackets == null) {
                problems.accept("protocol details have no listPackets(visitor)");
                return UNKNOWN;
            }
            Class<?> visitorType = listPackets.getParameterTypes()[0];
            List<Integer> matches = new ArrayList<>();
            int[] visited = {0};
            Object visitor = Proxy.newProxyInstance(visitorType.getClassLoader(), new Class<?>[]{visitorType},
                    (proxy, method, args) -> {
                        if (method.getDeclaringClass() == Object.class) {
                            return switch (method.getName()) {
                                case "hashCode" -> System.identityHashCode(proxy);
                                case "equals" -> proxy == args[0];
                                default -> "CustomPayloadPacketIdVisitor";
                            };
                        }
                        if (args != null && args.length == 2 && args[1] instanceof Integer id) {
                            visited[0]++;
                            if (isServerboundCustomPayload(args[0])) matches.add(id);
                        }
                        return null;
                    });
            listPackets.invoke(details, visitor);
            if (matches.size() == 1 && matches.get(0) >= 0) return matches.get(0);
            problems.accept("server protocol listed " + visited[0] + " packets with "
                    + matches.size() + " serverbound " + CUSTOM_PAYLOAD_ID + " entries");
            return UNKNOWN;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            problems.accept("server protocol walk failed: " + error);
            return UNKNOWN;
        }
    }

    /** True for a {@code PacketType(flow = SERVERBOUND, id = minecraft:custom_payload)}. */
    static boolean isServerboundCustomPayload(Object packetType) {
        if (packetType == null) return false;
        try {
            Object id = publicMethod(packetType.getClass(), "id").invoke(packetType);
            Object flow = publicMethod(packetType.getClass(), "flow").invoke(packetType);
            String flowName = flow instanceof Enum<?> e ? e.name() : String.valueOf(flow);
            return CUSTOM_PAYLOAD_ID.equals(String.valueOf(id)) && "SERVERBOUND".equalsIgnoreCase(flowName);
        } catch (ReflectiveOperationException | RuntimeException error) {
            return false;
        }
    }

    static int fromProtocolLib(ClassLoader loader, Consumer<String> problems) {
        try {
            Class<?> client = Class.forName(PROTOCOLLIB_PLAY_CLIENT, true, loader);
            Object customPayload = client.getField("CUSTOM_PAYLOAD").get(null);
            Object id = publicMethod(customPayload.getClass(), "getCurrentId").invoke(customPayload);
            if (id instanceof Integer value && value >= 0) return value;
            problems.accept("ProtocolLib has no current id for CUSTOM_PAYLOAD (" + id + ")");
            return UNKNOWN;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            problems.accept("ProtocolLib lookup failed: " + error);
            return UNKNOWN;
        }
    }

    /**
     * Looks a no-arg method up on a public type of {@code type}'s hierarchy, so it can be
     * invoked even when the runtime class itself is not public (lambdas, records nested in
     * package-private classes).
     */
    private static Method publicMethod(Class<?> type, String name) throws NoSuchMethodException {
        for (Method method : publicMethods(type)) {
            if (method.getName().equals(name) && method.getParameterCount() == 0) return method;
        }
        throw new NoSuchMethodException(type.getName() + "." + name + "()");
    }

    private static List<Method> publicMethods(Class<?> type) {
        List<Method> methods = new ArrayList<>();
        collect(type, methods, new java.util.HashSet<>());
        return methods;
    }

    private static void collect(Class<?> type, List<Method> out, java.util.Set<Class<?>> seen) {
        if (type == null || !seen.add(type)) return;
        if (java.lang.reflect.Modifier.isPublic(type.getModifiers())) {
            for (Method method : type.getMethods()) {
                if (method.getDeclaringClass() != Object.class) {
                    method.trySetAccessible();
                    out.add(method);
                }
            }
        } else {
            for (Method method : type.getDeclaredMethods()) {
                if (method.trySetAccessible()) out.add(method);
            }
        }
        for (Class<?> iface : type.getInterfaces()) collect(iface, out, seen);
        collect(type.getSuperclass(), out, seen);
    }
}
