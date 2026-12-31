package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.bridge.BridgeBallisticTrailClient;
import com.tacz.guns.client.gameplay.KnifeGunClient;
import com.tacz.guns.csgo.client.CsgoWalkKey;
import com.tacz.guns.cs2data.Cs2DamagePipeline;
import com.tacz.guns.cs2data.Cs2Match;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import com.tacz.guns.api.entity.GunHitZone;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * A shooting range in a team deathmatch where all guns are free: one stands, the other shoots, gun after gun, against the
 * numbers of CS2. The test plugin takes the harm out of every hit and writes down how much it was (maptest dummy).
 * Roles range and botrange, or range2 and botrange2 without the guns one by one.
 */
final class TaczDevRange {
    private static final String ROOM = "rangeroom";
    private static final String HOST = "TaczSelfCheck";
    private static final String ENEMY = "TaczBot";
    private static final int KNIFE = 2;
    private static final String AK = "cs2_wt:ak47";
    private static final String AWP = "cs2_wt:awp";
    private static final String SCOUT = "cs2_wt:ssg08";
    private static final String DEAGLE = "cs2_wt:deagle";
    private static final String[] T_GUNS = {"", "lradd:p250", DEAGLE, "cs2_wt:cz75", AK, "cs2_wt:galilar", "lradd:sg553", SCOUT, AWP, "cs2_wt:g3sg1", "cs2_wt:mac10",
            "zyadd:ump45_fushe", "zyadd:mp5_tanyuan", "lradd:p90", "lradd:pp19", "tacz:m249", "cs2_wt:nova", "cs2_wt:xm1014", "cs2_wt:sawedoff"};
    private static final String[] CT_GUNS = {"", "cs2_wt:m4a1", "lradd:famas", "cs2guns:m4a4_fcjy", "lradd:aug", "cs2_wt:scar_20", "cs2_wt:mp9", "cs2_wt:mag7"};
    private static final double BLOCKS = 0.0254;

    private static boolean counting;
    private static int fired;
    private static long firstFired;
    private static long lastFired;
    private static final List<Vec3> eyes = new ArrayList<>();
    private static final List<Vec3> looks = new ArrayList<>();
    private static final Map<Object, Vec3> ends = new java.util.LinkedHashMap<>();

    private static String gun = "";
    private static int slot;
    private static int mark;
    private static int rounds;
    private static int reserve;
    private static long clock;
    private static double open;
    private static long wasReady;
    private static double fastest;
    private static double wayFrom;
    private static int wayTicks;
    private static float slowest;
    private static final Map<String, Double> angles = new HashMap<>();

    private TaczDevRange() {}

    private static IClientPlayerGunOperator hands(Minecraft client) { return IClientPlayerGunOperator.fromLocalPlayer(client.player); }

    private static Cs2WeaponDefinition held(Minecraft client) {
        IGun one = IGun.getIGunOrNull(client.player.getMainHandItem());
        return one == null ? null : Cs2Match.weapon(one.getGunId(client.player.getMainHandItem()));
    }

    private static int reserve(Minecraft client) {
        IGun one = IGun.getIGunOrNull(client.player.getMainHandItem());
        return one == null ? -1 : one.getDummyAmmoAmount(client.player.getMainHandItem());
    }

    private static void hold(boolean down) { com.tacz.guns.client.input.ShootKey.SHOOT_KEY.setDown(down); }

    private static void step(List<Step> steps, long delay, java.util.function.Consumer<Minecraft> action) { steps.add(new Step(delay, action)); }

    /** Goes on when it is so, or after this time: the check behind it says what was missing. */
    private static void upTo(List<Step> steps, long most, java.util.function.Predicate<Minecraft> gate) {
        long[] from = {0L};
        steps.add(new Step(0L, client -> from[0] = 0L, "range-wait", client -> {
            if (from[0] == 0L) from[0] = System.currentTimeMillis();
            return gate.test(client) || System.currentTimeMillis() - from[0] > most;
        }, most + 5_000L, null));
    }

    private static void place(List<Step> steps, String who, double x, double z, int yaw) {
        steps.add(new Step(50L, client -> consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %d 0", who, baseX + x, (double) baseY, baseZ + z, yaw))));
    }

    private static Player player(Minecraft client, String who) {
        for (Player one : client.level.players()) if (one.getScoreboardName().equals(who)) return one;
        return null;
    }

    private static boolean stands(Minecraft client, String who, double x, double z) {
        Player one = player(client, who);
        return one != null && Math.hypot(one.getX() - baseX - x, one.getZ() - baseZ - z) < 0.6;
    }

    private static void aim(Minecraft client, String who, double height, double beside) {
        Player one = player(client, who);
        if (one == null) return;
        double dx = one.getX() + beside - client.player.getX();
        double dy = one.getY() + height - client.player.getEyeY();
        double dz = one.getZ() - client.player.getZ();
        client.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        client.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
    }

    /** What the server wrote down about hits on this player so far. */
    private static List<Double> hits(String who) {
        List<Double> all = new ArrayList<>();
        try {
            Path file = Path.of("cs2sync").resolve("hits-" + who);
            if (Files.exists(file)) for (String line : Files.readAllLines(file)) all.add(Double.parseDouble(line.split(" ")[0]));
        } catch (IOException | NumberFormatException half) {
            return all;
        }
        return all;
    }

    private static double since(String who) {
        List<Double> all = hits(who);
        return all.subList(Math.min(mark, all.size()), all.size()).stream().mapToDouble(Double::doubleValue).sum();
    }

    private static void begin(String who) {
        mark = hits(who).size();
        fired = 0;
        eyes.clear();
        looks.clear();
        ends.clear();
    }

    private static void count(List<Step> steps) {
        step(steps, 0L, client -> {
            if (counting) return;
            counting = true;
            GunFireEvent.CALLBACK.register(event -> {
                var me = Minecraft.getInstance().player;
                if (event.getShooter() != me) return;
                if (fired++ == 0) firstFired = System.currentTimeMillis();
                lastFired = System.currentTimeMillis();
                eyes.add(me.getEyePosition());
                var recoil = (com.tacz.guns.cs2data.Cs2Recoil) secret(com.tacz.guns.client.event.Cs2ViewRecoil.class, null, "RECOIL");
                looks.add(Vec3.directionFromRotation((float) (me.getXRot() + recoil.pitch()), (float) (me.getYRot() - recoil.yaw())));
            });
        });
    }

    private static void watch(Minecraft client) {
        for (Object bullet : (Iterable<?>) secret(BridgeBallisticTrailClient.class, null, "TRAILS")) {
            if ((int) secret(bullet.getClass(), bullet, "shooterEntityId") == client.player.getId()) ends.computeIfAbsent(bullet, key -> (Vec3) secret(key.getClass(), key, "terminalEnd"));
        }
    }

    private static boolean playing(Minecraft client, String start) {
        boolean[] found = {false};
        TimelessAPI.getGunDisplay(client.player.getMainHandItem()).ifPresent(display -> {
            var controller = display.getAnimationStateMachine().getAnimationController();
            for (int track = 0; track < 64; track++) {
                var runner = controller.getAnimation(track);
                if (runner != null && runner.getTransitionTo() != null) runner = runner.getTransitionTo();
                if (runner != null && runner.getAnimation().name.startsWith(start) && runner.isRunning()) found[0] = true;
            }
        });
        return found[0];
    }

    /** @return this hit with and without a vest or helmet, for what the other one wears changes from shot to shot */
    private static double[] wanted(Cs2WeaponDefinition weapon, GunHitZone zone, double distance) {
        double bare = Cs2DamagePipeline.rangeDamage(weapon, distance) * Cs2DamagePipeline.hitboxMultiplier(weapon, zone) * Math.max(1, weapon.pellets);
        double worn = Cs2DamagePipeline.armorApplies(zone, true, true) ? Cs2DamagePipeline.applyArmor(bare, zone, true, true, weapon, 100.0).healthDamage() : bare;
        return new double[]{bare, worn};
    }

    private static void hit(List<Step> steps, String other, String what, GunHitZone zone, double height) {
        step(steps, 200L, client -> { if (held(client) != null && held(client).scoped) hands(client).aim(true); });
        long[] ready = {0L};
        step(steps, 0L, client -> ready[0] = 0L);
        upTo(steps, 4_000L, client -> {
            aim(client, other, height, 0.0);
            var weapon = held(client);
            boolean now = weapon != null && System.currentTimeMillis() - lastFired > Math.max(750L, weapon.cycleTimeMillis() + 150L) && (!weapon.scoped || hands(client).getClientAimingProgress(1.0f) >= 1.0f);
            if (!now) ready[0] = 0L;
            else if (ready[0] == 0L) ready[0] = System.currentTimeMillis();
            return now && System.currentTimeMillis() - ready[0] > 450L;
        });
        step(steps, 0L, client -> { begin(other); aim(client, other, height, 0.0); hands(client).shoot(); });
        upTo(steps, 1_500L, client -> since(other) > 0.0);
        step(steps, 150L, client -> {
            var weapon = held(client);
            if (weapon == null || player(client, other) == null) { check(gun + "-" + what, false, "no gun or nobody there"); return; }
            double distance = client.player.getEyePosition().distanceTo(player(client, other).position().add(0.0, height, 0.0)) - 0.2;
            double[] full = wanted(weapon, zone, distance);
            double got = since(other);
            // A load of pellets spreads: some of them hit another part or nothing
            boolean good = weapon.pellets > 1 ? got > full[1] * 0.25 && got <= full[0] * 1.3 : Math.abs(got - full[0]) <= 1.5 || Math.abs(got - full[1]) <= 1.5;
            check(gun + "-" + what, good, String.format(Locale.ROOT, "%.1f, CS2 %.1f bare, %.1f with armour, %.1f blocks", got, full[0], full[1], distance));
        });
    }

    private static void miss(List<Step> steps, String other, String name, double height, double beside) {
        step(steps, 900L, client -> { begin(other); aim(client, other, height, beside); hands(client).shoot(); });
        step(steps, 700L, client -> check(name, fired == 1 && since(other) == 0.0, fired + " shots, " + since(other) + " taken off"));
    }

    private static void oneGun(List<Step> steps, String id, String other, boolean damage) {
        String name = id.isEmpty() ? "range-first-pistol" : "range-" + id.substring(id.indexOf(':') + 1).replace('_', '-');
        step(steps, 100L, client -> {
            gun = name;
            hold(false);
            if (!id.isEmpty()) arenaAction("buy_item", id);
            arenaSelect(client, KNIFE);
        });
        upTo(steps, 6_000L, client -> (slot = id.isEmpty() ? (gunIdAt(client, 1).isEmpty() ? -1 : 1) : slotOf(client, id)) >= 0);
        // A bought gun comes into the hand by itself
        step(steps, 200L, client -> arenaSelect(client, KNIFE));
        // Held down from the moment it comes out: the first shot is there when CS2 says so
        step(steps, 1_100L, client -> {
            check(name + "-is-there", slot >= 0, "slot " + slot);
            begin(other);
            client.player.setXRot(-70.0f);
            if (slot >= 0) arenaSelect(client, slot);
            clock = System.currentTimeMillis();
            hold(true);
        });
        upTo(steps, 4_000L, client -> fired > 0);
        step(steps, 0L, client -> {
            hold(false);
            var weapon = held(client);
            long deploy = weapon == null ? 0L : Math.round(weapon.deploySeconds * 1000.0);
            long waited = firstFired - clock;
            check(name + "-first-shot-after-the-deploy-time", weapon != null && fired > 0 && waited >= deploy - 20L && waited <= deploy + 300L, waited + " ms, CS2 " + deploy);
        });
        // Looking at it, and a shot ends that
        step(steps, 900L, client -> hands(client).inspect());
        upTo(steps, 700L, client -> playing(client, "inspect"));
        step(steps, 0L, client -> check(name + "-can-be-looked-at", playing(client, "inspect"), ""));
        upTo(steps, 1_600L, client -> held(client) != null && System.currentTimeMillis() - lastFired > held(client).cycleTimeMillis() + 60L);
        step(steps, 0L, client -> { fired = 0; hands(client).shoot(); });
        upTo(steps, 600L, client -> !playing(client, "inspect"));
        step(steps, 0L, client -> check(name + "-a-shot-ends-that", fired == 1 && !playing(client, "inspect"), fired + " shots"));
        if (damage) {
            hit(steps, other, "chest", GunHitZone.CHEST_ARMS, 1.25);
            hit(steps, other, "leg", GunHitZone.LEGS, 0.30);
        }
        if (damage || id.equals(SCOUT) || id.equals(AK)) hit(steps, other, "head", GunHitZone.HEAD, 1.65);
        if (id.equals(AK)) {
            miss(steps, other, "range-air-over-the-head-is-no-hit", 2.05, 0.0);
            miss(steps, other, "range-air-beside-the-body-is-no-hit", 1.0, 0.75);
        }
        if (id.equals(SCOUT)) step(steps, 300L, client -> check("range-ssg08-leaves-the-scope-after-the-shot", !hands(client).isAim() || hands(client).getClientAimingProgress(1.0f) < 1.0f, "aims " + hands(client).isAim()));
        // As fast as CS2: the trigger held down for 1.2 s
        if (damage) step(steps, 1_600L, client -> {
            hands(client).aim(false);
            client.player.setXRot(-70.0f);
            begin(other);
            rounds = heldRounds(client);
            hold(held(client) != null && held(client).automatic);
            clock = System.currentTimeMillis();
        });
        if (damage) step(steps, 1_200L, client -> hold(false));
        if (damage) step(steps, 900L, client -> {
            var weapon = held(client);
            if (weapon == null || !weapon.automatic) return;
            long span = lastFired - firstFired;
            long most = weapon.cycleTimeMillis() * (fired - 1);
            check(name + "-as-fast-as-cs2", fired > 1 && Math.abs(span - most) <= 60L + most / 10L && rounds - heldRounds(client) == fired,
                    fired + " shots in " + span + " ms, CS2 " + most + ", " + (rounds - heldRounds(client)) + " rounds gone");
        });
        // The reload: a shot is there as soon as CS2 says, and what was left in the magazine is gone
        step(steps, 600L, client -> {
            hands(client).aim(false);
            client.player.setXRot(-70.0f);
            begin(other);
            rounds = heldRounds(client);
            reserve = reserve(client);
            hands(client).reload();
            clock = System.currentTimeMillis();
            hold(true);
        });
        // The animation is as far as the time that has gone
        step(steps, 900L, client -> {
            var weapon = held(client);
            if (weapon == null || weapon.singleShell) return;
            double gone = (double) (System.currentTimeMillis() - clock) / weapon.reloadMillis(rounds);
            double[] done = {-1.0};
            String[] seen = {"none"};
            TimelessAPI.getGunDisplay(client.player.getMainHandItem()).ifPresent(display -> {
                var controller = display.getAnimationStateMachine().getAnimationController();
                for (int track = 0; track < 64; track++) {
                    var runner = controller.getAnimation(track);
                    if (runner != null && runner.getTransitionTo() != null) runner = runner.getTransitionTo();
                    if (runner == null || !runner.getAnimation().name.startsWith("reload")) continue;
                    seen[0] = runner.getAnimation().name;
                    done[0] = runner.getProgressNs() / 1e9 / runner.getAnimation().getMaxEndTimeS();
                }
            });
            check(name + "-the-animation-fits-the-reload", Math.abs(done[0] - gone) < 0.12, String.format(Locale.ROOT, "%s %.2f done, reload %.2f done", seen[0], done[0], gone));
        });
        upTo(steps, 9_000L, client -> fired > 0);
        step(steps, 0L, client -> {
            hold(false);
            var weapon = held(client);
            if (weapon == null) return;
            long waited = firstFired - clock;
            long reload = weapon.singleShell ? Math.round((weapon.firstShellSeconds > 0 ? weapon.firstShellSeconds : weapon.reloadSeconds) * 1000.0) : weapon.reloadMillis(rounds);
            check(name + "-first-shot-after-the-reload-time", fired > 0 && (weapon.singleShell ? waited < 2_500L : waited >= reload - 20L && waited <= reload + 450L), waited + " ms, CS2 " + reload + ", " + rounds + " rounds before");
        });
        step(steps, 700L, client -> {
            var weapon = held(client);
            if (weapon == null || weapon.singleShell) return;
            log(name + " reserve " + reserve + " -> " + reserve(client) + ", rounds " + rounds + " -> " + heldRounds(client) + " of " + weapon.magazine);
        });
    }

    private static int slotOf(Minecraft client, String id) {
        for (int i = 0; i < 9; i++) if (gunIdAt(client, i).equals(id)) return i;
        return -1;
    }

    private enum Way { STILL, CROUCH, RUN, JUMP, LAND, STOP, SCOPED, HIP }

    private static void keys(Minecraft client, boolean forward, boolean back, boolean crouch, boolean jump) {
        client.options.keyUp.setDown(forward);
        client.options.keyDown.setDown(back);
        client.options.keyShift.setDown(crouch);
        client.options.keyJump.setDown(jump);
    }

    private static boolean wasGround = true;
    private static boolean stopping;
    private static boolean toTheEnd = true;

    /** How far the bullets of this gun fly from where the crosshair is, on the average of so many shots. */
    private static void spread(List<Step> steps, String id, Way way, int shots, String other) {
        String name = id.substring(id.indexOf(':') + 1) + " " + way;
        step(steps, 200L, client -> {
            if (heldRounds(client) < shots + 1) hands(client).reload();
            stopping = false;
        });
        upTo(steps, 6_000L, client -> heldRounds(client) >= shots + 1);
        step(steps, 900L, client -> {
            hands(client).aim(way == Way.SCOPED);
            client.player.setYRot(0.0f);
            client.player.setXRot(0.0f);
            begin(other);
            clock = System.currentTimeMillis();
        });
        upTo(steps, shots * 2_600L + 3_000L, client -> {
            watch(client);
            var weapon = held(client);
            var me = client.player;
            if (weapon == null) return true;
            long now = System.currentTimeMillis();
            boolean ground = me.onGround();
            double speed = Math.hypot(me.getX() - me.xo, me.getZ() - me.zo) * 20.0 / BLOCKS / weapon.maxSpeedCs(false);
            if (me.getZ() > baseZ + 6.0) toTheEnd = false;
            if (me.getZ() < baseZ - 11.0) toTheEnd = true;
            boolean runs = way == Way.RUN || way == Way.STOP && !stopping;
            keys(client, runs && toTheEnd || stopping && !toTheEnd, runs && !toTheEnd || stopping && toTheEnd, way == Way.CROUCH, way == Way.JUMP || way == Way.LAND);
            boolean due = now - lastFired > Math.max(way == Way.CROUCH || way == Way.STILL ? 800L : 650L, weapon.cycleTimeMillis() + 60L) && now - clock > 700L;
            boolean good = switch (way) {
                case STILL, HIP -> true;
                case CROUCH -> me.isCrouching();
                case RUN -> speed > 0.93;
                case JUMP -> !ground && !wasGround;
                case LAND -> ground && !wasGround;
                case SCOPED -> hands(client).getClientAimingProgress(1.0f) >= 1.0f && now - lastFired > 1_000L;
                case STOP -> stopping && speed < 0.30;
            };
            if (way == Way.STOP && !stopping && due && speed > 0.93) { stopping = true; good = false; }
            wasGround = ground;
            if (due && good && fired < shots) {
                hands(client).shoot();
                stopping = false;
            }
            if (way == Way.SCOPED && !hands(client).isAim() && now - lastFired > 400L) hands(client).aim(true);
            return fired >= shots && now - lastFired > 500L;
        });
        step(steps, 0L, client -> {
            watch(client);
            keys(client, false, false, false, false);
            double sum = 0.0;
            int n = Math.min(Math.min(eyes.size(), looks.size()), ends.size());
            var all = new ArrayList<>(ends.values());
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < n; i++) {
                double apart = Math.toDegrees(Math.acos(Math.clamp(all.get(i).subtract(eyes.get(i)).normalize().dot(looks.get(i)), -1.0, 1.0)));
                sum += apart;
                text.append(String.format(Locale.ROOT, " %.2f", apart));
            }
            angles.put(name, n < Math.max(3, shots - 2) ? Double.NaN : sum / n);
            log("spread " + name + ": " + fired + " shots, " + ends.size() + " lines," + text);
        });
    }

    private static double angle(String id, Way way) { return angles.getOrDefault(id.substring(id.indexOf(':') + 1) + " " + way, Double.NaN); }

    private static void compare(List<Step> steps, String name, java.util.function.BooleanSupplier good, String id, Way... ways) {
        step(steps, 0L, client -> {
            StringBuilder text = new StringBuilder();
            for (Way way : ways) text.append(String.format(Locale.ROOT, "%s %.2f degrees, ", way, angle(id, way)));
            check(name, good.getAsBoolean(), text.toString());
        });
    }

    /** The speed over a second of running, crouching, walking or looking through the scope. */
    private static void speed(List<Step> steps, String what, java.util.function.ToIntFunction<Minecraft> which, boolean crouch, boolean walk, boolean scope, double share) {
        place(steps, HOST, 0.5, -13.0, 0);
        upTo(steps, 6_000L, client -> stands(client, HOST, 0.5, -13.0));
        step(steps, 100L, client -> { int at = which.applyAsInt(client); if (at >= 0) arenaSelect(client, at); client.player.setYRot(0.0f); client.player.setXRot(0.0f); });
        step(steps, 1_400L, client -> hands(client).aim(scope));
        step(steps, 700L, client -> {
            keys(client, true, false, crouch, false);
            CsgoWalkKey.WALK_KEY.setDown(walk);
            wayTicks = 0;
        });
        steps.add(new Step(0L, client -> {
            keys(client, false, false, false, false);
            CsgoWalkKey.WALK_KEY.setDown(false);
            double max = held(client) == null ? 250.0 : held(client).maxSpeedCs(scope);
            double wanted = max * share * BLOCKS;
            check("range-speed-" + what, Math.abs(fastest - wanted) <= Math.max(0.12, wanted * 0.06), String.format(Locale.ROOT, "%.2f blocks a second, CS2 %.2f", fastest, wanted));
            hands(client).aim(false);
        }, "range-ran", client -> {
            wayTicks++;
            if (wayTicks == 12) wayFrom = client.player.getZ();
            if (wayTicks == 32) fastest = client.player.getZ() - wayFrom;
            return wayTicks >= 32;
        }, 8_000L, null));
    }

    private static void block(List<Step> steps, String what) {
        steps.add(new Step(300L, client -> { for (int y = 0; y < 2; y++) consoleNow("setblock " + baseX + " " + (baseY + y) + " " + (baseZ - 9) + " minecraft:" + what); }));
    }

    private static void through(List<Step> steps, String what, boolean goes) {
        block(steps, what);
        upTo(steps, 4_000L, client -> client.level.getBlockState(new net.minecraft.core.BlockPos(baseX, baseY + 1, baseZ - 9)).getBlock().getDescriptionId().endsWith(what));
        step(steps, 900L, client -> { begin(ENEMY); aim(client, ENEMY, 1.25, 0.0); hands(client).shoot(); });
        step(steps, 800L, client -> {
            double got = since(ENEMY);
            if (what.equals("air")) open = got;
            check("range-an-ak-shot-" + (what.equals("air") ? "with-nothing-between" : (goes ? "goes-through-" : "stops-at-") + what.replace('_', '-')),
                    fired == 1 && (what.equals("air") ? got > 0.0 : goes ? got > 0.0 && got < open : got == 0.0), got + " taken off, " + open + " with nothing between");
        });
    }

    private static void stab(List<Step> steps, String name, double z, float yaw, int action, long rest, double bare, double worn) {
        // The one who is hit looks to +z: from -z it is his back
        place(steps, HOST, 0.5, z, z > -4.0 ? 180 : 0);
        upTo(steps, 6_000L, client -> stands(client, HOST, 0.5, z));
        step(steps, rest, client -> { begin(ENEMY); aim(client, ENEMY, 1.2, 0.0); client.player.setYRot(client.player.getYRot() + yaw); log(name + " swings " + KnifeGunClient.swing(action)); });
        step(steps, 900L, client -> {
            double got = since(ENEMY);
            check(name, bare == 0.0 ? got == 0.0 : Math.abs(got - bare) <= 1.5 || Math.abs(got - worn) <= 1.5, String.format(Locale.ROOT, "%.1f, CS2 %.1f bare, %.1f with a vest", got, bare, worn));
        });
    }

    private static void slowed(List<Step> steps, String id) {
        String short_ = id.isEmpty() ? "pistol" : id.substring(id.indexOf(':') + 1);
        step(steps, 100L, client -> { if (!id.isEmpty()) arenaAction("buy_item", id); });
        upTo(steps, 6_000L, client -> (slot = id.isEmpty() ? 1 : slotOf(client, id)) >= 0);
        step(steps, 200L, client -> { if (slot >= 0) arenaSelect(client, slot); });
        step(steps, 1_900L, client -> tell("range-runs-" + short_, ""));
        upTo(steps, 9_000L, client -> !told("range-is-fast-" + short_).isEmpty());
        // One hit only, and with an AWP into the legs: he has to live
        boolean scoped = id.equals(AWP);
        long[] until = {0L};
        float[] whole = {0.0f};
        step(steps, 0L, client -> {
            begin(ENEMY);
            hands(client).aim(scoped);
            until[0] = System.currentTimeMillis() + 5_000L;
            var one = player(client, ENEMY);
            whole[0] = one == null ? 0.0f : one.getHealth();
        });
        upTo(steps, 5_500L, client -> {
            aim(client, ENEMY, scoped ? 0.4 : 1.1, 0.0);
            var one = player(client, ENEMY);
            boolean hurt = one != null && one.getHealth() < whole[0] - 0.5f;
            if (!hurt && fired == 0 && (!scoped || hands(client).getClientAimingProgress(1.0f) >= 1.0f)) hands(client).shoot();
            else if (!hurt && fired > 0 && System.currentTimeMillis() - lastFired > (scoped ? 1_700L : 900L)) fired = 0;
            return hurt || System.currentTimeMillis() > until[0];
        });
        step(steps, 200L, client -> { hands(client).aim(false); tell("range-shot-" + short_, "yes"); });
        waitMark(steps, "range-ran-" + short_, 20_000L);
    }

    private static final String[] SLOWING = {AK, AWP, "cs2_wt:mac10", ""};

    /** @param damage also how much each gun takes off and how fast it fires; without that a gun is only drawn, looked at and loaded again */
    static List<Step> hostSteps(boolean damage) {
        List<Step> steps = new ArrayList<>();
        hostOpens(steps);
        guns(steps, damage);
        slowing(steps, false);
        return steps;
    }

    /** Only the end of it, how a hit slows down, and footsteps. */
    static List<Step> slowHostSteps() {
        List<Step> steps = new ArrayList<>();
        hostOpens(steps);
        TaczDevSteps.host(steps);
        slowing(steps, true);
        return steps;
    }

    /** Both play over a slow line (lagproxy.py): one shoots where he sees the other one, who runs across, crouches while he goes, or crouches and stands still. */
    static List<Step> laggedHostSteps() {
        List<Step> steps = new ArrayList<>();
        hostOpens(steps);
        step(steps, 100L, client -> arenaAction("buy_item", AK));
        upTo(steps, 6_000L, client -> (slot = slotOf(client, AK)) >= 0);
        step(steps, 200L, client -> { if (slot >= 0) arenaSelect(client, slot); });
        step(steps, 2_000L, client -> {
            var me = client.getConnection().getPlayerInfo(client.player.getUUID());
            check("lagged-the-line-is-slow", me != null && me.getLatency() > 100, me == null ? "?" : me.getLatency() + " ms there and back");
        });
        across(steps, "running", 1.1, 0.24, 12);
        across(steps, "crouching", 0.9, 0.07, 12);
        still(steps, "over-his-head", 1.7, 4, 0.0, 0.0);
        still(steps, "in-his-head", 1.3, 4, 3.5, 100.0);
        mark(steps, "lagged-over");
        waitMark(steps, "botlagged-done", 30_000L);
        command(steps, 500L, "csgo admin close " + ROOM);
        return steps;
    }

    private static void across(List<Step> steps, String how, double height, double least, int shots) {
        long[] steady = {0L};
        double[] way = {0.0, 0.0};
        mark(steps, "lagged-" + how);
        step(steps, 3_000L, client -> { begin(ENEMY); lastFired = 0L; });
        upTo(steps, 45_000L, client -> {
            Player one = player(client, ENEMY);
            long now = System.currentTimeMillis();
            if (one == null) return false;
            double dx = one.getX() - way[1];
            if (Math.abs(dx) < least || dx * way[0] < 0.0) steady[0] = now;
            way[0] = dx;
            way[1] = one.getX();
            aim(client, ENEMY, height, 0.0);
            // At the ends he turns round, and that nobody could see in time
            if (fired < shots && now - lastFired > 1_300L && now - steady[0] > 450L && Math.abs(one.getX() - baseX) < 6.0) hands(client).shoot();
            return fired >= shots;
        });
        step(steps, 1_500L, client -> {
            int met = hits(ENEMY).size() - mark;
            check("lagged-" + how + "-is-hit-where-he-is-seen", fired >= shots && met >= shots * 5 / 6, met + " of " + fired);
        });
        mark(steps, "lagged-" + how + "-over");
    }

    private static void still(List<Step> steps, String where, double height, int shots, double least, double damage) {
        mark(steps, "lagged-" + where);
        step(steps, 2_500L, client -> { begin(ENEMY); lastFired = 0L; });
        upTo(steps, 15_000L, client -> {
            aim(client, ENEMY, height, 0.0);
            if (fired < shots && System.currentTimeMillis() - lastFired > 1_300L) hands(client).shoot();
            return fired >= shots;
        });
        step(steps, 1_500L, client -> {
            List<Double> all = hits(ENEMY);
            all = all.subList(Math.min(mark, all.size()), all.size());
            boolean good = damage == 0.0 ? all.isEmpty() : all.size() >= least && all.stream().allMatch(one -> one > damage);
            Player one = player(client, ENEMY);
            check("lagged-crouching-" + where, fired >= shots && good && one != null && one.isCrouching(), all + " of " + fired + " shots, crouching " + (one != null && one.isCrouching()));
        });
        mark(steps, "lagged-" + where + "-over");
    }

    static List<Step> laggedEnemySteps() {
        List<Step> steps = new ArrayList<>();
        enemyOpens(steps);
        for (String how : new String[]{"running", "crouching", "over-his-head", "in-his-head"}) {
            boolean goes = !how.contains("head");
            waitMark(steps, "lagged-" + how, 120_000L);
            step(steps, 0L, client -> consoleNow(String.format(Locale.ROOT, "tp %s %.2f %d %.2f %d 0", ENEMY, baseX + (goes ? -6.0 : 0.5), baseY, baseZ - 4.5, goes ? -90 : 180)));
            step(steps, 700L, client -> {
                arenaSelect(client, KNIFE);
                client.player.setYRot(goes ? -90.0f : 180.0f);
                client.player.setXRot(0.0f);
                client.options.keyShift.setDown(!how.equals("running"));
                client.options.keyUp.setDown(goes);
            });
            upTo(steps, 70_000L, client -> {
                if (goes && client.player.getX() > baseX + 7.0) client.player.setYRot(90.0f);
                if (goes && client.player.getX() < baseX - 7.0) client.player.setYRot(-90.0f);
                return !told("lagged-" + how + "-over").isEmpty();
            });
            step(steps, 0L, client -> { client.options.keyShift.setDown(false); client.options.keyUp.setDown(false); });
        }
        waitMark(steps, "lagged-over", 60_000L);
        mark(steps, "botlagged-done");
        return steps;
    }

    private static void hostOpens(List<Step> steps) {
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        command(steps, 500L, "gamemode survival");
        waitMark(steps, "botrange-online", 400_000L);
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|TEAM_DEATHMATCH|2|30|50|0|false|false|true|selftest");
        act(steps, 1_500L, "team_t", "");
        mark(steps, "range-room");
        waitMark(steps, "botrange-ready", 90_000L);
        hostStart(steps, "range-runs");
        steps.add(new Step(6_000L, client -> { }, "range-live", tdmGate("LIVE"), 90_000L, client -> arenaAction("refresh", "")));
        count(steps);
        for (String who : new String[]{HOST, ENEMY}) steps.add(new Step(200L, client -> consoleNow("maptest dummy " + who)));
        place(steps, HOST, 0.5, -12.5, 0);
        place(steps, ENEMY, 0.5, -4.5, 180);
        upTo(steps, 9_000L, client -> stands(client, HOST, 0.5, -12.5) && stands(client, ENEMY, 0.5, -4.5));
    }

    private static void guns(List<Step> steps, boolean damage) {
        for (String id : T_GUNS) oneGun(steps, id, ENEMY, damage);

        // Walls
        step(steps, 100L, client -> arenaAction("buy_item", AK));
        upTo(steps, 6_000L, client -> (slot = slotOf(client, AK)) >= 0);
        step(steps, 100L, client -> { if (slot >= 0) arenaSelect(client, slot); });
        step(steps, 1_500L, client -> { });
        through(steps, "air", true);
        through(steps, "oak_planks", true);
        through(steps, "stone", false);
        through(steps, "glass", true);
        block(steps, "air");

        // The other one shoots
        mark(steps, "range-your-turn");
        waitMark(steps, "range-my-turn", 400_000L);

        // How far the bullets fly off
        place(steps, ENEMY, 12.5, -12.5, 0);
        for (String id : new String[]{AK, DEAGLE, AWP}) {
            step(steps, 100L, client -> arenaAction("buy_item", id));
            upTo(steps, 6_000L, client -> (slot = slotOf(client, id)) >= 0);
            step(steps, 100L, client -> { if (slot >= 0) arenaSelect(client, slot); });
            place(steps, HOST, 0.5, -10.5, 0);
            upTo(steps, 6_000L, client -> stands(client, HOST, 0.5, -10.5));
            for (Way way : id.equals(AK) ? new Way[]{Way.STILL, Way.CROUCH, Way.RUN, Way.STOP, Way.JUMP, Way.LAND} : id.equals(DEAGLE) ? new Way[]{Way.STILL, Way.JUMP} : new Way[]{Way.HIP, Way.SCOPED})
                spread(steps, id, way, id.equals(AWP) ? 4 : 6, ENEMY);
        }
        compare(steps, "range-standing-is-exact", () -> angle(AK, Way.STILL) < 1.0, AK, Way.STILL);
        compare(steps, "range-crouching-is-as-exact", () -> angle(AK, Way.CROUCH) < angle(AK, Way.STILL) * 1.4 + 0.1, AK, Way.CROUCH, Way.STILL);
        compare(steps, "range-running-is-not", () -> angle(AK, Way.RUN) > angle(AK, Way.STILL) * 2.5, AK, Way.RUN, Way.STILL);
        compare(steps, "range-exact-again-in-the-moment-of-the-stop", () -> angle(AK, Way.STOP) < angle(AK, Way.RUN) * 0.5, AK, Way.STOP, Way.RUN, Way.STILL);
        compare(steps, "range-in-the-air-is-not", () -> angle(AK, Way.JUMP) > angle(AK, Way.STILL) * 2.5, AK, Way.JUMP, Way.STILL);
        compare(steps, "range-in-the-moment-of-landing-is-not", () -> angle(AK, Way.LAND) > angle(AK, Way.STILL) * 1.5, AK, Way.LAND, Way.STILL);
        compare(steps, "range-a-deagle-in-the-air-is-not", () -> angle(DEAGLE, Way.JUMP) > angle(DEAGLE, Way.STILL) * 4.0, DEAGLE, Way.JUMP, Way.STILL);
        compare(steps, "range-an-awp-without-the-scope-is-not", () -> angle(AWP, Way.HIP) > angle(AWP, Way.SCOPED) * 4.0, AWP, Way.HIP, Way.SCOPED);
        // A long time in the scope changes nothing
        step(steps, 500L, client -> hands(client).aim(true));
        step(steps, 9_000L, client -> { angles.put("long", angle(AWP, Way.SCOPED)); });
        spread(steps, AWP, Way.SCOPED, 3, ENEMY);
        step(steps, 0L, client -> check("range-an-awp-stays-exact-in-the-scope", angle(AWP, Way.SCOPED) < Math.max(0.4, angles.get("long") * 2.0), String.format(Locale.ROOT, "%.2f, then %.2f degrees", angles.get("long"), angle(AWP, Way.SCOPED))));

        // Speeds
        speed(steps, "with-the-knife", client -> KNIFE, false, false, false, 1.0);
        speed(steps, "with-an-awp", client -> slotOf(client, AWP), false, false, false, 1.0);
        speed(steps, "in-the-scope-of-an-awp", client -> slotOf(client, AWP), false, false, true, 1.0);
        step(steps, 100L, client -> arenaAction("buy_item", AK));
        speed(steps, "with-an-ak", client -> slotOf(client, AK), false, false, false, 1.0);
        speed(steps, "crouching-with-an-ak", client -> slotOf(client, AK), true, false, false, 0.34);
        speed(steps, "walking-with-an-ak", client -> slotOf(client, AK), false, true, false, 0.52);

        // Knives: 40 and 25, 65, 90 and 180
        place(steps, ENEMY, 0.5, -4.5, 0);
        upTo(steps, 6_000L, client -> stands(client, ENEMY, 0.5, -4.5));
        step(steps, 100L, client -> arenaSelect(client, KNIFE));
        stab(steps, "range-knife-light", -3.2, 0.0f, KnifeGunClient.LIGHT, 1_800L, 40.0, 34.0);
        stab(steps, "range-knife-heavy", -3.2, 0.0f, KnifeGunClient.HEAVY, 1_800L, 65.0, 55.25);
        stab(steps, "range-knife-light-in-the-back", -5.8, 0.0f, KnifeGunClient.LIGHT, 1_800L, 90.0, 76.5);
        stab(steps, "range-knife-heavy-in-the-back", -5.8, 0.0f, KnifeGunClient.HEAVY, 1_800L, 180.0, 153.0);
        stab(steps, "range-knife-too-far", -1.2, 0.0f, KnifeGunClient.HEAVY, 1_800L, 0.0, 0.0);
        stab(steps, "range-knife-looking-away", -3.2, 100.0f, KnifeGunClient.HEAVY, 1_800L, 0.0, 0.0);
        steps.add(new Step(300L, client -> { for (int y = 0; y < 2; y++) consoleNow("setblock " + baseX + " " + (baseY + y) + " " + (baseZ - 4) + " minecraft:stone"); }));
        stab(steps, "range-knife-through-a-wall", -2.6, 0.0f, KnifeGunClient.HEAVY, 1_800L, 0.0, 0.0);
        steps.add(new Step(300L, client -> { for (int y = 0; y < 2; y++) consoleNow("setblock " + baseX + " " + (baseY + y) + " " + (baseZ - 4) + " minecraft:air"); }));
    }

    private static void slowing(List<Step> steps, boolean silence) {
        for (String who : new String[]{HOST, ENEMY}) steps.add(new Step(200L, client -> consoleNow("maptest dummy " + who + " off")));
        place(steps, HOST, 0.5, -14.0, 0);
        upTo(steps, 6_000L, client -> stands(client, HOST, 0.5, -14.0));
        for (String id : SLOWING) slowed(steps, id);

        mark(steps, "range-end");
        if (silence) TaczDevSilence.host(steps);
        waitMark(steps, "botrange-done", 60_000L);
        command(steps, 500L, "csgo admin close " + ROOM);
    }

    static List<Step> enemySteps(boolean damage) {
        List<Step> steps = new ArrayList<>();
        enemyOpens(steps);
        waitMark(steps, "range-your-turn", 900_000L);
        for (String id : CT_GUNS) oneGun(steps, id, HOST, damage);
        mark(steps, "range-my-turn");
        runs(steps, false);
        return steps;
    }

    static List<Step> slowEnemySteps() {
        List<Step> steps = new ArrayList<>();
        enemyOpens(steps);
        TaczDevSteps.other(steps);
        runs(steps, true);
        return steps;
    }

    private static void enemyOpens(List<Step> steps) {
        mark(steps, "botrange-online");
        waitMark(steps, "range-room", 400_000L);
        sameBase(steps);
        act(steps, 1_000L, "join_ct", ROOM);
        act(steps, 3_000L, "ready", "");
        mark(steps, "botrange-ready");
        steps.add(new Step(3_500L, client -> { }, "range-live", tdmGate("LIVE"), 200_000L, client -> arenaAction("refresh", "")));
        count(steps);
    }

    /** Runs across the line of fire and says how slow the hit made him. */
    private static void runs(List<Step> steps, boolean silence) {
        for (String id : SLOWING) {
            String short_ = id.isEmpty() ? "pistol" : id.substring(id.indexOf(':') + 1);
            waitMark(steps, "range-runs-" + short_, 600_000L);
            steps.add(new Step(0L, client -> consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f -90 0", ENEMY, baseX - 10.0, (double) baseY, baseZ - 5.0))));
            steps.add(new Step(0L, client -> consoleNow("maptest heal " + ENEMY)));
            upTo(steps, 6_000L, client -> stands(client, ENEMY, -10.0, -5.0));
            step(steps, 200L, client -> { arenaSelect(client, KNIFE); client.player.setYRot(-90.0f); client.player.setXRot(0.0f); slowest = 99.0f; wayTicks = 0; });
            long[] healthAt = {0L};
            float[] health = {0.0f};
            double[] back = {0.0};
            step(steps, 900L, client -> { client.options.keyUp.setDown(true); healthAt[0] = 0L; health[0] = client.player.getHealth(); back[0] = 0.0; });
            upTo(steps, 9_000L, client -> {
                var me = client.player;
                double now = Math.hypot(me.getX() - me.xo, me.getZ() - me.zo) * 20.0;
                if (++wayTicks == 9) tell("range-is-fast-" + short_, "yes");
                if (me.getX() > baseX + 9.0) me.setYRot(90.0f);
                if (me.getX() < baseX - 9.0) me.setYRot(-90.0f);
                if (healthAt[0] == 0L && me.getHealth() < health[0] - 0.5f) healthAt[0] = System.currentTimeMillis();
                if (healthAt[0] != 0L) {
                    // Later he turns round at the end of the way
                    if (System.currentTimeMillis() - healthAt[0] < 600L) slowest = Math.min(slowest, (float) now);
                    if (System.currentTimeMillis() - healthAt[0] > 900L) back[0] = Math.max(back[0], now);
                }
                // He may have to turn round just then: as long as it takes to get there and be fast again
                return healthAt[0] != 0L && (back[0] > 6.2 || System.currentTimeMillis() - healthAt[0] > 3_500L);
            });
            step(steps, 0L, client -> {
                client.options.keyUp.setDown(false);
                check("range-a-hit-slows-" + short_.replace('_', '-'), healthAt[0] != 0L && slowest < 5.4f && slowest > 6.35f * 0.3f, String.format(Locale.ROOT, "%.2f blocks a second after the hit, 6.35 before", slowest));
                check("range-and-that-passes-" + short_.replace('_', '-'), back[0] > 5.9, String.format(Locale.ROOT, "%.2f blocks a second again", back[0]));
            });
            mark(steps, "range-ran-" + short_);
        }
        waitMark(steps, "range-end", 60_000L);
        if (silence) TaczDevSilence.other(steps);
        mark(steps, "botrange-done");
    }
}
