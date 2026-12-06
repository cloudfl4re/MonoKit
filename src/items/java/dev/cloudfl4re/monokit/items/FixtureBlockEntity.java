package dev.cloudfl4re.monokit.items;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class FixtureBlockEntity extends BlockEntity {
    public FixtureBlockEntity(BlockPos pos, BlockState state) {
        super(FixtureItemRegistry.blockEntityType(), pos, state);
    }
}
