package com.tacz.guns.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;

public class GunSmithTableBlockA extends AbstractGunSmithTableBlock {
   private static final MapCodec<GunSmithTableBlockA> CODEC = simpleCodec(GunSmithTableBlockA::new);

   public GunSmithTableBlockA(Properties properties) {
      super(properties);
   }

   protected MapCodec<? extends BaseEntityBlock> codec() {
      return CODEC;
   }

   public BlockState getStateForPlacement(BlockPlaceContext context) {
      Direction direction = context.getHorizontalDirection().getOpposite();
      return (BlockState)this.defaultBlockState().setValue(FACING, direction);
   }

   @Override
   public boolean isRoot(BlockState blockState) {
      return true;
   }

   @Override
   public BlockPos getRootPos(BlockPos pos, BlockState blockState) {
      return pos;
   }
}
