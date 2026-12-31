package com.tacz.guns.csgo.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * In a match nothing of the map can be used but its doors, and those only where the server allows it. The server
 * decides that; here it keeps a door from opening for a moment and springing back, and gives the use key to doors.
 */
public final class CsgoMapUse {
    private CsgoMapUse() {}

    /** Whether a click on this block may do something to it. */
    public static boolean usable(BlockState state) { return !MatchHud.active() || doors() && isDoor(state); }

    /** Frames, stands and the like. */
    public static boolean usableEntities() { return !MatchHud.active(); }

    private static boolean doors() {
        CsgoRadar.State state = CsgoRadar.state();
        return state != null && state.doors();
    }

    private static boolean isDoor(BlockState state) {
        return state.getBlock() instanceof DoorBlock || state.getBlock() instanceof TrapDoorBlock || state.getBlock() instanceof FenceGateBlock;
    }

    /** The use key on a door. */
    static void open(Minecraft client, LocalPlayer player) {
        if (!doors() || player.isSpectator() || player.isDeadOrDying() || client.gameMode == null || !(client.hitResult instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK || !isDoor(player.level().getBlockState(hit.getBlockPos()))) return;
        client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
    }

    /** The way from one place to another past invisible blocks: they stop players and nobody's eyes or hands. */
    static ClipContext pastBarriers(Vec3 from, Vec3 to, ClipContext.Block shapes, Entity viewer) {
        return new ClipContext(from, to, shapes, ClipContext.Fluid.NONE, viewer) {
            @Override
            public VoxelShape getBlockShape(BlockState state, BlockGetter level, BlockPos at) {
                return state.is(Blocks.BARRIER) ? Shapes.empty() : super.getBlockShape(state, level, at);
            }
        };
    }
}
