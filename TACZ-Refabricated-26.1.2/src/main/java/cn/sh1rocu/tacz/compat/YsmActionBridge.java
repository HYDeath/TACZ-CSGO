package cn.sh1rocu.tacz.compat;

import cn.sh1rocu.tacz.util.ItemNbt;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.compat.lrtactical.MeleeCompatItem;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Lightweight client-side action timeline exposed to the optional YSM integration.
 *
 * <p>Each {@link #mark} creates a new action with a monotonic sequence, a local start time, a nominal
 * duration and the gun it was started with. YSM reads it through reflection
 * ({@code rip.ysm.compat.gun.tacz.fabric.TacCompatImpl}); the original {@link #getAction(LivingEntity)}
 * entry point is kept so older OpenYSM builds keep working.
 *
 * <p>Three sources feed it: local input ({@link #mark}), the legacy fixed-duration server markers
 * ({@link #markRemote}) and the authoritative {@code tacz:s2c_action_timeline} packet ({@link #markTimeline},
 * {@link #endTimeline}). Once a server has sent one timeline packet on this connection, legacy remote markers
 * are ignored, because the Bridge sends the timeline before every legacy packet it covers. An action never
 * survives a gun switch, death or removal of the entity, and a newer action always gets a newer sequence so
 * YSM restarts the animation exactly once per action.
 */
public final class YsmActionBridge {
    private static final Map<UUID, Action> ACTIONS = new ConcurrentHashMap<>();
    /** Aim and draw are states that run alongside a body action, so they are kept apart from {@link #ACTIONS}. */
    private static final Map<UUID, State> AIMS = new ConcurrentHashMap<>();
    private static final Map<UUID, State> DRAWS = new ConcurrentHashMap<>();
    /**
     * Upper bound for an aim with no END: the client only reports aim changes and rate-limits them, so a lost
     * "aim off" must not freeze an observer in the aim pose. A longer aim ends early on observers, which is the
     * lesser error.
     */
    static final long AIM_SAFETY_MILLIS = 60_000L;
    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static final boolean DIAGNOSTICS = YsmTaczDiagnostics.ENABLED;
    /** Set by the first timeline packet on this connection; cleared on disconnect. */
    private static volatile boolean timelineProtocolActive;

    private YsmActionBridge() {
    }

    /** Local action started by this client (first-person path). */
    public static void mark(LivingEntity entity, String action, long durationMillis) {
        mark(entity, action, durationMillis, false);
    }

    /** Legacy fixed-duration marker from a server packet for another entity (observer path). */
    public static void markRemote(LivingEntity entity, String action, long durationMillis) {
        if (timelineProtocolActive) {
            if (DIAGNOSTICS && entity != null) {
                GunMod.LOGGER.info("[YsmTaczDiag] phase=bridgeLegacyIgnored entity={} action={} reason=timelineActive",
                        entity.getUUID(), action);
            }
            return;
        }
        mark(entity, action, durationMillis, Source.REMOTE, 0L, 0L);
    }

    /**
     * Authoritative START from {@code tacz:s2c_action_timeline}. {@code elapsedMillis} is the server-side elapsed
     * time plus the estimated one-way latency, so the action is back-dated to its real start. A repeated START
     * for the same server sequence never restarts the action.
     */
    public static void markTimeline(LivingEntity entity, String action, long serverSequence, long elapsedMillis,
                                    long durationMillis) {
        timelineProtocolActive = true;
        if (entity == null || action == null) return;
        Action current = ACTIONS.get(entity.getUUID());
        if (current != null && current.serverSequence() == serverSequence) return;
        long elapsed = Math.max(0L, Math.min(elapsedMillis, Math.max(0L, durationMillis)));
        mark(entity, action, durationMillis, Source.TIMELINE, serverSequence, elapsed);
    }

    /** Authoritative END. Only clears the action it belongs to, never a newer one. */
    public static void endTimeline(LivingEntity entity, long serverSequence, String reason) {
        timelineProtocolActive = true;
        if (entity == null) return;
        Action current = ACTIONS.get(entity.getUUID());
        if (current == null || current.serverSequence() != serverSequence) {
            if (DIAGNOSTICS) {
                GunMod.LOGGER.info("[YsmTaczDiag] phase=bridgeTimelineEndIgnored entity={} serverSeq={} reason={} current={}",
                        entity.getUUID(), serverSequence, reason,
                        current == null ? "none" : current.name() + "#" + current.serverSequence());
            }
            return;
        }
        if (ACTIONS.remove(entity.getUUID(), current) && DIAGNOSTICS) {
            GunMod.LOGGER.info("[YsmTaczDiag] phase=bridgeClear entity={} seq={} serverSeq={} action={} elapsedMs={} reason=timeline:{}",
                    entity.getUUID(), current.sequence(), serverSequence, current.name(),
                    System.currentTimeMillis() - current.start(), reason);
        }
    }

    /** Timeline AIM START: the entity aims with its current gun until the matching END or a gun switch. */
    public static void markAimTimeline(LivingEntity entity, long serverSequence) {
        timelineProtocolActive = true;
        if (entity == null) return;
        State current = AIMS.get(entity.getUUID());
        if (current != null && current.serverSequence() == serverSequence) return;
        State next = new State(serverSequence, System.currentTimeMillis(), AIM_SAFETY_MILLIS, gunKey(entity.getMainHandItem()));
        AIMS.put(entity.getUUID(), next);
        if (DIAGNOSTICS) {
            GunMod.LOGGER.info("[YsmTaczDiag] phase=bridgeAim entity={} serverSeq={} event=start gun={}",
                    entity.getUUID(), serverSequence, next.gunKey());
        }
    }

    /** Timeline AIM END. Only clears the aim it belongs to. */
    public static void endAimTimeline(LivingEntity entity, long serverSequence) {
        timelineProtocolActive = true;
        if (entity == null) return;
        State current = AIMS.get(entity.getUUID());
        if (current != null && current.serverSequence() == serverSequence && AIMS.remove(entity.getUUID(), current)
                && DIAGNOSTICS) {
            GunMod.LOGGER.info("[YsmTaczDiag] phase=bridgeAim entity={} serverSeq={} event=end elapsedMs={}",
                    entity.getUUID(), serverSequence, System.currentTimeMillis() - current.start());
        }
    }

    /** Timeline DRAW START for another entity; a draw also ends that entity's aim. */
    public static void markDrawTimeline(LivingEntity entity, long serverSequence, long elapsedMillis, long durationMillis) {
        timelineProtocolActive = true;
        markDraw(entity, serverSequence, elapsedMillis, durationMillis, "timeline");
    }

    /** Local draw of this client's own player (first-person path), with the gun's own draw time. */
    public static void markLocalDraw(LivingEntity entity, long durationMillis) {
        markDraw(entity, 0L, 0L, durationMillis, "local");
    }

    private static void markDraw(LivingEntity entity, long serverSequence, long elapsedMillis, long durationMillis,
                                 String source) {
        if (entity == null) return;
        long duration = Math.max(1L, durationMillis);
        long start = System.currentTimeMillis() - Math.max(0L, Math.min(elapsedMillis, duration));
        // Not bound to a gun: the equipment update for the new gun may arrive after this packet.
        DRAWS.put(entity.getUUID(), new State(serverSequence, start, duration, null));
        AIMS.remove(entity.getUUID());
        if (DIAGNOSTICS) {
            GunMod.LOGGER.info("[YsmTaczDiag] phase=bridgeDraw entity={} source={} serverSeq={} durationMs={} backdatedMs={}",
                    entity.getUUID(), source, serverSequence, duration, System.currentTimeMillis() - start);
        }
    }

    /** True while the entity aims according to the server timeline (observers). */
    public static boolean isAiming(LivingEntity entity) {
        return activeState(AIMS, entity, "aim") != null;
    }

    /** True while the entity's draw is running (server timeline for observers, local input for this player). */
    public static boolean isDrawing(LivingEntity entity) {
        return activeState(DRAWS, entity, "draw") != null;
    }

    private static State activeState(Map<UUID, State> states, LivingEntity entity, String name) {
        if (entity == null) return null;
        UUID id = entity.getUUID();
        State state = states.get(id);
        if (state == null) return null;
        String reason = null;
        if (System.currentTimeMillis() >= state.start() + state.duration()) {
            reason = "expired";
        } else if (entity.isRemoved() || entity.isDeadOrDying()) {
            reason = "deadOrRemoved";
        } else if (state.gunKey() != null && !state.gunKey().equals(gunKey(entity.getMainHandItem()))) {
            reason = "gunChanged";
        }
        if (reason == null) return state;
        if (states.remove(id, state) && DIAGNOSTICS) {
            GunMod.LOGGER.info("[YsmTaczDiag] phase=bridgeClear entity={} serverSeq={} state={} elapsedMs={} reason={}",
                    id, state.serverSequence(), name, System.currentTimeMillis() - state.start(), reason);
        }
        return null;
    }

    /** True once the server has sent a timeline packet on this connection. */
    public static boolean isTimelineProtocolActive() {
        return timelineProtocolActive;
    }

    private static void mark(LivingEntity entity, String action, long durationMillis, boolean remote) {
        mark(entity, action, durationMillis, remote ? Source.REMOTE : Source.LOCAL, 0L, 0L);
    }

    private static void mark(LivingEntity entity, String action, long durationMillis, Source source,
                             long serverSequence, long elapsedMillis) {
        if (entity == null || action == null) return;
        long now = System.currentTimeMillis();
        long start = now - Math.max(0L, elapsedMillis);
        long duration = Math.max(1L, durationMillis);
        String gunKey = gunKey(entity.getMainHandItem());
        Action previous = ACTIONS.get(entity.getUUID());
        Action next = new Action(SEQUENCE.incrementAndGet(), action, start, duration, source, serverSequence, gunKey);
        ACTIONS.put(entity.getUUID(), next);
        if (DIAGNOSTICS) {
            GunMod.LOGGER.info("[YsmTaczDiag] phase=bridgeMark entity={} source={} seq={} serverSeq={} action={} startMs={} backdatedMs={} durationMs={} gun={} replaces={}",
                    entity.getUUID(), source.id, next.sequence(), serverSequence, action, start, now - start, duration, gunKey,
                    previous == null ? "none" : previous.name() + "#" + previous.sequence()
                            + (now < previous.until() ? "(active)" : "(expired)"));
        }
    }

    public static String getAction(LivingEntity entity) {
        Action action = active(entity);
        return action == null ? null : action.name();
    }

    /** Sequence of the active action, or 0 when there is none. */
    public static long getActionSequence(LivingEntity entity) {
        Action action = active(entity);
        return action == null ? 0L : action.sequence();
    }

    /** Milliseconds since the active action was marked on this client, or -1 when there is none. */
    public static long getActionElapsedMillis(LivingEntity entity) {
        Action action = active(entity);
        return action == null ? -1L : Math.max(0L, System.currentTimeMillis() - action.start());
    }

    /** Nominal duration of the active action, or -1 when there is none. */
    public static long getActionDurationMillis(LivingEntity entity) {
        Action action = active(entity);
        return action == null ? -1L : action.duration();
    }

    /** True when the active action came from a server packet rather than local input. */
    public static boolean isActionRemote(LivingEntity entity) {
        Action action = active(entity);
        return action != null && action.source() != Source.LOCAL;
    }

    /** "local", "remote" (legacy fixed-duration marker) or "timeline"; null when there is no action. */
    public static String getActionSource(LivingEntity entity) {
        Action action = active(entity);
        return action == null ? null : action.source().id;
    }

    public static void clear(LivingEntity entity) {
        if (entity == null) return;
        Action removed = ACTIONS.remove(entity.getUUID());
        if (DIAGNOSTICS && removed != null) {
            GunMod.LOGGER.info("[YsmTaczDiag] phase=bridgeClear entity={} seq={} action={} elapsedMs={} reason=explicit",
                    entity.getUUID(), removed.sequence(), removed.name(), System.currentTimeMillis() - removed.start());
        }
    }

    /** Clears an action only if it is still the named one, e.g. a cancelled reload must not clear a newer fire. */
    public static void clear(LivingEntity entity, String actionName) {
        if (entity == null || actionName == null) return;
        Action current = ACTIONS.get(entity.getUUID());
        if (current != null && actionName.equals(current.name())) {
            if (ACTIONS.remove(entity.getUUID(), current) && DIAGNOSTICS) {
                GunMod.LOGGER.info("[YsmTaczDiag] phase=bridgeClear entity={} seq={} action={} elapsedMs={} reason=cancel",
                        entity.getUUID(), current.sequence(), current.name(), System.currentTimeMillis() - current.start());
            }
        }
    }

    /** Drops every action, used when the client leaves a server. */
    public static void clearAll() {
        ACTIONS.clear();
        AIMS.clear();
        DRAWS.clear();
        timelineProtocolActive = false;
    }

    private static Action active(LivingEntity entity) {
        if (entity == null) return null;
        UUID id = entity.getUUID();
        Action action = ACTIONS.get(id);
        if (action == null) return null;
        String reason = null;
        if (System.currentTimeMillis() >= action.until()) {
            reason = "expired";
        } else if (entity.isRemoved() || entity.isDeadOrDying()) {
            reason = "deadOrRemoved";
        } else if (action.gunKey() != null && !action.gunKey().equals(gunKey(entity.getMainHandItem()))) {
            reason = "gunChanged";
        }
        if (reason == null) return action;
        if (ACTIONS.remove(id, action) && DIAGNOSTICS) {
            GunMod.LOGGER.info("[YsmTaczDiag] phase=bridgeClear entity={} seq={} action={} elapsedMs={} reason={}",
                    id, action.sequence(), action.name(), System.currentTimeMillis() - action.start(), reason);
        }
        return null;
    }

    /**
     * Identity of the held gun that survives ammo/NBT updates: the TACZ gun id for real or proxy guns and the
     * item id for anything else. Reads the proxy tag in place so it is cheap enough for per-frame use.
     */
    static String gunKey(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return "empty";
        try {
            if (stack.getItem() instanceof IGun gun) {
                Identifier id = gun.getGunId(stack);
                if (id != null) return id.toString();
            } else if (stack.getItem() instanceof MeleeCompatItem melee) {
                Identifier id = melee.getGunId(stack);
                if (id != null) return id.toString();
            } else if (ItemNbt.isVanillaProxy(stack)) {
                CompoundTag tag = ItemNbt.readTag(stack);
                if (tag != null) {
                    String id = tag.getString("GunId").orElse("");
                    if (!id.isEmpty()) return id;
                }
            }
        } catch (Throwable ignored) {
            // fall through to the item id
        }
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private enum Source {
        LOCAL("local"), REMOTE("remote"), TIMELINE("timeline");

        private final String id;

        Source(String id) {
            this.id = id;
        }
    }

    /** A timed or open-ended state; {@code gunKey == null} means it is not bound to the held gun. */
    private record State(long serverSequence, long start, long duration, String gunKey) {
    }

    private record Action(long sequence, String name, long start, long duration, Source source,
                          long serverSequence, String gunKey) {
        long until() {
            return start + duration;
        }
    }
}
