package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.csgo.client.CsgoMatchHudState;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static cn.sh1rocu.tacz.client.TaczDevRounds.*;
import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/** Two of one side at a spawn with stone all around: nobody is put into it. Roles wall, matewall1 and botwall. */
final class TaczDevSpawnWall {
    private static final String MATE = TaczDevSelfCheck.mate("matewall1");
    private static final int LAST = 6;

    private TaczDevSpawnWall() {}

    /** Two by two blocks are free, the spawn is in the west of them. */
    private static void stone(boolean there) {
        consoleNow(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:%s", baseX - 2, baseY, baseZ - 13, baseX + 3, baseY + 2, baseZ - 8, there ? "stone" : "air"));
        if (there) consoleNow(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", baseX, baseY, baseZ - 11, baseX + 1, baseY + 2, baseZ - 10));
    }

    private static void looks(List<Step> steps, String who, int round) {
        phase(steps, round, "FREEZE");
        step(steps, 2_500L, client -> {
            double x = client.player.getX() - baseX, y = client.player.getY() - baseY, z = client.player.getZ() - baseZ;
            check("wall-" + who + "-stands-free-in-round-" + round, client.level.noCollision(client.player, client.player.getBoundingBox().deflate(0.01))
                    && Math.hypot(x - 0.5, z + 10.0) < 2.1 && Math.abs(y) < 0.1, String.format(Locale.ROOT, "%.2f %.2f %.2f, phase %s", x, y, z, CsgoMatchHudState.phase()));
        });
    }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        prepare(steps, "wall", new String[]{"matewall1", "botwall"}, new String[]{MATE, ENEMY}, new double[][]{{3.5, 0, 0.5}, {-2.5, 0, 0.5}});
        create(steps, "DEFUSAL", 13, 0);
        mark(steps, "wall-room");
        waitMark(steps, "matewall1-in", 60_000L);
        waitMark(steps, "botwall-in", 60_000L);
        hostStart(steps, "wall-runs");
        for (int round = 1; round <= LAST; round++) {
            if (round > 1) looks(steps, "host", round);
            phase(steps, round, "LIVE");
            if (round == 1) {
                put(steps, HOST, 9.5, 0, 0.5, 0, 0);
                put(steps, MATE, 9.5, 0, 2.5, 0, 0);
                step(steps, 4_000L, client -> stone(true));
                step(steps, 1_500L, client -> check("wall-stands", client.level.getBlockState(new net.minecraft.core.BlockPos(baseX - 1, baseY, baseZ - 10)).is(net.minecraft.world.level.block.Blocks.STONE), ""));
            }
            if (round < LAST) console(steps, 700L, "kill " + ENEMY);
        }
        mark(steps, "wall-over");
        step(steps, 500L, client -> stone(false));
        command(steps, 1_500L, "csgo admin close " + ROOM);
        waitMark(steps, "matewall1-end", 60_000L);
        waitMark(steps, "botwall-end", 60_000L);
        return steps;
    }

    static List<Step> mateSteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "matewall1", "wall");
        waitMark(steps, "wall-room", 120_000L);
        sit(steps, "join_t");
        mark(steps, "matewall1-in");
        for (int round = 2; round <= LAST; round++) looks(steps, "mate", round);
        waitMark(steps, "wall-over", 200_000L);
        mark(steps, "matewall1-end");
        return steps;
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "botwall", "wall");
        waitMark(steps, "wall-room", 120_000L);
        sit(steps, "join_ct");
        mark(steps, "botwall-in");
        waitMark(steps, "wall-over", 500_000L);
        mark(steps, "botwall-end");
        return steps;
    }
}
