package cn.yaoguang.taczbridge.listener;

import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredListener;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Two listeners share a piston: ours for the tables, and one that keeps a match map as it is. */
class WorkbenchPistonTest {
    private static final Listener NOBODY = new Listener() { };
    private final Plugin plugin = fake(Plugin.class);
    private final Block stone = fake(Block.class);
    private final Block table = fake(Block.class);

    @Test
    void aPistonThatSomebodyElseForbadeStaysForbidden() {
        for (Event event : pistons(stone)) {
            assertTrue(after(event, true), event.getEventName() + " was allowed again");
        }
    }

    @Test
    void aPistonMovesOrdinaryBlocksWhenNobodyMinds() {
        for (Event event : pistons(stone)) assertFalse(after(event, false), event.getEventName());
    }

    @Test
    void aPistonNeverMovesATable() {
        for (Event event : pistons(table)) assertTrue(after(event, false), event.getEventName());
        for (Event event : pistons(table)) assertTrue(after(event, true), event.getEventName());
    }

    /** The guard of the maps only works when ours comes after it, or never allows anything. */
    @Test
    void ourHandlersAreRegisteredAsTheTestRunsThem() throws Exception {
        for (var method : List.of(
                WorkbenchPlaceListener.class.getMethod("onPistonExtend", BlockPistonExtendEvent.class),
                WorkbenchPlaceListener.class.getMethod("onPistonRetract", BlockPistonRetractEvent.class))) {
            assertEquals(EventPriority.HIGHEST, method.getAnnotation(EventHandler.class).priority());
        }
    }

    private List<Event> pistons(Block moved) {
        return List.of(new BlockPistonExtendEvent(stone, List.of(moved), BlockFace.EAST),
                new BlockPistonRetractEvent(stone, List.of(moved), BlockFace.EAST));
    }

    /** Runs both listeners in the order of the server and says whether the piston is forbidden in the end. */
    private boolean after(Event event, boolean guarded) {
        HandlerList handlers = new HandlerList();
        handlers.register(new RegisteredListener(NOBODY, (listener, fired) -> WorkbenchPlaceListener.keepTables(
                (Cancellable) fired, blocks(fired), block -> block == table), EventPriority.HIGHEST, plugin, false));
        if (guarded) handlers.register(new RegisteredListener(NOBODY,
                (listener, fired) -> ((Cancellable) fired).setCancelled(true), EventPriority.LOWEST, plugin, true));
        for (RegisteredListener listener : handlers.getRegisteredListeners()) {
            try {
                listener.callEvent(event);
            } catch (org.bukkit.event.EventException e) {
                throw new AssertionError(e);
            }
        }
        return ((Cancellable) event).isCancelled();
    }

    private static List<Block> blocks(Event event) {
        return event instanceof BlockPistonExtendEvent extend ? extend.getBlocks()
                : ((BlockPistonRetractEvent) event).getBlocks();
    }

    @SuppressWarnings("unchecked")
    private static <T> T fake(Class<T> type) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) ->
                switch (method.getName()) {
                    case "equals" -> self == args[0];
                    case "hashCode" -> System.identityHashCode(self);
                    case "toString" -> type.getSimpleName();
                    case "isEnabled" -> true;
                    default -> null;
                });
    }
}
