package dev.cloudfl4re.monopyro.block;

import com.mojang.serialization.MapCodec;
import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.DeviceMount;
import dev.cloudfl4re.monopyro.api.Settings;
import dev.cloudfl4re.monopyro.server.StageRegistry;
import dev.cloudfl4re.monopyro.server.Stages;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class DeviceBlock extends BaseEntityBlock {
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final EnumProperty<DeviceMount> MOUNT = EnumProperty.create("mount", DeviceMount.class);
    private final Map<Direction, VoxelShape> shapes;
    private final DeviceKind kind;
    private final MapCodec<DeviceBlock> codec;

    public DeviceBlock(DeviceKind kind, Properties properties) {
        super(properties);
        this.kind = kind;
        int height = kind.blockHeight;
        shapes = Map.of(
                Direction.UP, box(1, 0, 1, 15, height, 15),
                Direction.DOWN, box(1, 16 - height, 1, 15, 16, 15),
                Direction.SOUTH, box(1, 1, 0, 15, 15, height),
                Direction.NORTH, box(1, 1, 16 - height, 15, 15, 16),
                Direction.EAST, box(0, 1, 1, height, 15, 15),
                Direction.WEST, box(16 - height, 1, 1, 16, 15, 15));
        codec = simpleCodec(props -> new DeviceBlock(kind, props));
        registerDefaultState(stateDefinition.any().setValue(POWERED, false)
                .setValue(FACING, Direction.SOUTH).setValue(MOUNT, DeviceMount.FLOOR));
    }

    @Override
    protected MapCodec<DeviceBlock> codec() {
        return codec;
    }

    public DeviceKind kind() {
        return kind;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(POWERED, FACING, MOUNT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction face = context.getClickedFace();
        DeviceMount mount = switch (face) {
            case UP -> DeviceMount.FLOOR;
            case DOWN -> DeviceMount.CEILING;
            default -> DeviceMount.WALL;
        };
        Direction facing = mount == DeviceMount.WALL ? face : context.getHorizontalDirection().getOpposite();
        return defaultBlockState().setValue(MOUNT, mount).setValue(FACING, facing)
                .setValue(POWERED, context.getLevel().hasNeighborSignal(context.getClickedPos()));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (!(level instanceof ServerLevel server) || !(server.getBlockEntity(pos) instanceof DeviceEntity device)) return;
        DeviceMount mount = state.getValue(MOUNT);
        float tilt = switch (mount) {
            case FLOOR -> kind == DeviceKind.CONFETTI ? 45 : 0;
            case WALL -> 90;
            case CEILING -> 180;
        };
        device.configure(device.name(), device.settings().withPose(mount, Settings.yawOf(state.getValue(FACING)), tilt));
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbor, BlockPos source, boolean moved) {
        if (!(level instanceof ServerLevel server)) return;
        boolean now = server.hasNeighborSignal(pos);
        if (state.getValue(POWERED) == now) return;
        server.setBlock(pos, state.setValue(POWERED, now), Block.UPDATE_CLIENTS);
        if (now && server.getBlockEntity(pos) instanceof DeviceEntity device
                && !device.stageId().isEmpty() && StageRegistry.of(server.getServer()).exists(device.stageId())) {
            Stages.of(server).cues().queue(device, device.settings());
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (!state.is(next.getBlock()) && level instanceof ServerLevel server
                && server.getBlockEntity(pos) instanceof DeviceEntity device) {
            Stages.of(server).removed(device);
        }
        super.onRemove(state, level, pos, next, moved);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        Direction normal = switch (state.getValue(MOUNT)) {
            case FLOOR -> Direction.UP;
            case CEILING -> Direction.DOWN;
            case WALL -> state.getValue(FACING);
        };
        return shapes.get(normal);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    public DeviceEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DeviceEntity(pos, state);
    }
}
