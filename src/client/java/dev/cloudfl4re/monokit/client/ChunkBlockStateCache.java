package dev.cloudfl4re.monokit.client;

import it.unimi.dsi.fastutil.HashCommon;
import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

final class ChunkBlockStateCache {
    private static final int CAPACITY = 4096;

    private final long[] positions = new long[CAPACITY];
    private final BlockState[] states = new BlockState[CAPACITY];

    BlockState get(LevelChunkSection section, int x, int y, int z) {
        long position = BlockPos.asLong(x, y, z);
        int slot = (int) HashCommon.mix(position) & (CAPACITY - 1);
        BlockState state = states[slot];
        if (state != null && positions[slot] == position) {
            return state;
        }
        state = section.getBlockState(x & 15, y & 15, z & 15);
        positions[slot] = position;
        states[slot] = state;
        return state;
    }

    void clear() {
        Arrays.fill(states, null);
    }
}
