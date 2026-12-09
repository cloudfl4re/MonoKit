package dev.cloudfl4re.monokit.items;

import com.mojang.serialization.MapCodec;
import dev.cloudfl4re.monokit.model.FixtureKind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public class FixtureBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final MapCodec<FixtureBlock> CODEC = simpleCodec(props -> new FixtureBlock(FixtureKind.PROFILE, props));
    private final FixtureKind kind;

    public FixtureBlock(FixtureKind kind, Properties properties) {
        super(properties);
        this.kind = kind;
        registerDefaultState(defaultInitialState());
    }

    protected BlockState defaultInitialState() {
        return stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(FixturePlacement.MOUNT, FixturePlacement.Mount.FLOOR);
    }

    public FixtureKind kind() {
        return kind;
    }

    public Direction facing(BlockState state) {
        return state.getValue(FACING);
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, FixturePlacement.MOUNT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction clicked = context.getClickedFace();
        if (clicked.getAxis().isHorizontal()) {
            return defaultBlockState()
                    .setValue(FACING, clicked)
                    .setValue(FixturePlacement.MOUNT, FixturePlacement.Mount.WALL);
        }
        FixturePlacement.Mount mount = clicked == Direction.DOWN
                ? FixturePlacement.Mount.CEILING
                : FixturePlacement.Mount.FLOOR;
        return defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(FixturePlacement.MOUNT, mount);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return true;
    }

    @Override
    protected int getLightBlock(BlockState state, BlockGetter level, BlockPos pos) {
        return 0;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return FixturePlacement.shapeFor(kind, state.getValue(FACING), false,
                state.getValue(FixturePlacement.MOUNT), FixturePlacement.LineSlot.BOTTOM);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new FixtureBlockEntity(pos, state);
    }

    public static final class Q7 extends FixtureBlock {
        public Q7(Properties properties) {
            super(FixtureKind.Q7, properties);
        }

        @Override
        protected BlockState defaultInitialState() {
            return stateDefinition.any()
                    .setValue(FACING, Direction.NORTH)
                    .setValue(FixturePlacement.VERTICAL, false)
                    .setValue(FixturePlacement.MOUNT, FixturePlacement.Mount.FLOOR);
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING, FixturePlacement.VERTICAL, FixturePlacement.MOUNT);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            Direction clicked = context.getClickedFace();
            if (clicked.getAxis().isHorizontal()) {
                return defaultBlockState()
                        .setValue(FACING, clicked)
                        .setValue(FixturePlacement.VERTICAL, false)
                        .setValue(FixturePlacement.MOUNT, FixturePlacement.Mount.WALL);
            }
            FixturePlacement.Mount mount = clicked == Direction.DOWN
                    ? FixturePlacement.Mount.CEILING
                    : FixturePlacement.Mount.FLOOR;
            return defaultBlockState()
                    .setValue(FACING, context.getHorizontalDirection().getOpposite())
                    .setValue(FixturePlacement.VERTICAL, false)
                    .setValue(FixturePlacement.MOUNT, mount);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return FixturePlacement.shapeFor(FixtureKind.Q7, state.getValue(FACING),
                    state.getValue(FixturePlacement.VERTICAL), state.getValue(FixturePlacement.MOUNT),
                    FixturePlacement.LineSlot.BOTTOM);
        }
    }

    public static final class Line extends FixtureBlock {
        public Line(Properties properties) {
            super(FixtureKind.LINE, properties);
        }

        @Override
        protected BlockState defaultInitialState() {
            return stateDefinition.any()
                    .setValue(FACING, Direction.NORTH)
                    .setValue(FixturePlacement.VERTICAL, false)
                    .setValue(FixturePlacement.MOUNT, FixturePlacement.Mount.FLOOR)
                    .setValue(FixturePlacement.SLOT, FixturePlacement.LineSlot.BOTTOM);
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING, FixturePlacement.VERTICAL, FixturePlacement.MOUNT, FixturePlacement.SLOT);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            Direction clicked = context.getClickedFace();
            if (clicked.getAxis().isHorizontal()) {
                double localY = context.getClickLocation().y - context.getClickedPos().getY();
                FixturePlacement.LineSlot slot = localY >= (2.0 / 3.0)
                        ? FixturePlacement.LineSlot.TOP
                        : (localY <= (1.0 / 3.0) ? FixturePlacement.LineSlot.BOTTOM : FixturePlacement.LineSlot.MIDDLE);
                return defaultBlockState()
                        .setValue(FACING, clicked)
                        .setValue(FixturePlacement.VERTICAL, false)
                        .setValue(FixturePlacement.MOUNT, FixturePlacement.Mount.WALL)
                        .setValue(FixturePlacement.SLOT, slot);
            }
            boolean ceiling = clicked == Direction.DOWN;
            return defaultBlockState()
                    .setValue(FACING, context.getHorizontalDirection().getOpposite())
                    .setValue(FixturePlacement.VERTICAL, false)
                    .setValue(FixturePlacement.MOUNT, ceiling ? FixturePlacement.Mount.CEILING : FixturePlacement.Mount.FLOOR)
                    .setValue(FixturePlacement.SLOT, ceiling ? FixturePlacement.LineSlot.TOP : FixturePlacement.LineSlot.BOTTOM);
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return FixturePlacement.shapeFor(FixtureKind.LINE, state.getValue(FACING),
                    state.getValue(FixturePlacement.VERTICAL), state.getValue(FixturePlacement.MOUNT),
                    state.getValue(FixturePlacement.SLOT));
        }
    }

    public static final class Truss extends FixtureBlock {
        public Truss(FixtureKind kind, Properties properties) {
            super(kind, properties);
        }

        @Override
        protected BlockState defaultInitialState() {
            return stateDefinition.any()
                    .setValue(FixturePlacement.TRUSS_FACING, Direction.NORTH)
                    .setValue(FixturePlacement.PART, 0);
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FixturePlacement.TRUSS_FACING, FixturePlacement.PART);
        }

        @Override
        public Direction facing(BlockState state) {
            return state.getValue(FixturePlacement.TRUSS_FACING);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            return defaultBlockState().setValue(FixturePlacement.TRUSS_FACING,
                    FixturePlacement.trussFacingForClick(context.getClickedFace()));
        }

        @Override
        protected BlockState rotate(BlockState state, Rotation rotation) {
            return state.setValue(FixturePlacement.TRUSS_FACING,
                    rotation.rotate(state.getValue(FixturePlacement.TRUSS_FACING)));
        }

        @Override
        protected BlockState mirror(BlockState state, Mirror mirror) {
            return state.setValue(FixturePlacement.TRUSS_FACING,
                    mirror.mirror(state.getValue(FixturePlacement.TRUSS_FACING)));
        }

        @Override
        public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
            return new ItemStack(FixtureItemRegistry.block(kind()));
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return FixturePlacement.shapeFor(kind(), Direction.NORTH, false,
                    FixturePlacement.Mount.FLOOR, FixturePlacement.LineSlot.BOTTOM);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return state.getValue(FixturePlacement.PART) == 0 ? new FixtureBlockEntity(pos, state) : null;
        }
    }

    public static final class TrussCorner extends FixtureBlock {
        public TrussCorner(Properties properties) {
            super(FixtureKind.TRUSS_CORNER, properties);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            var level = context.getLevel();
            var pos = context.getClickedPos();
            Direction clicked = context.getClickedFace();

            boolean trussUp = isTrussAt(level, pos.above());
            boolean trussDown = isTrussAt(level, pos.below());
            boolean trussN = isTrussAt(level, pos.north());
            boolean trussE = isTrussAt(level, pos.east());
            boolean trussS = isTrussAt(level, pos.south());
            boolean trussW = isTrussAt(level, pos.west());

            if (!trussUp && !trussDown) {
                Direction horizCorner = horizontalCornerFacing(trussN, trussE, trussS, trussW);
                if (horizCorner != null) {
                    return defaultBlockState()
                            .setValue(FACING, horizCorner)
                            .setValue(FixturePlacement.MOUNT, FixturePlacement.Mount.WALL);
                }
            }

            if (clicked.getAxis().isHorizontal()) {
                FixturePlacement.Mount mount;
                if (trussUp && !trussDown) {
                    mount = FixturePlacement.Mount.CEILING;
                } else if (trussDown && !trussUp) {
                    mount = FixturePlacement.Mount.FLOOR;
                } else {
                    double localY = context.getClickLocation().y - pos.getY();
                    mount = localY >= 0.5 ? FixturePlacement.Mount.CEILING : FixturePlacement.Mount.FLOOR;
                }
                return defaultBlockState()
                        .setValue(FACING, clicked)
                        .setValue(FixturePlacement.MOUNT, mount);
            }

            FixturePlacement.Mount mount = clicked == Direction.DOWN
                    ? FixturePlacement.Mount.CEILING
                    : FixturePlacement.Mount.FLOOR;
            Direction facing = singleHorizontalNeighborOpposite(trussN, trussE, trussS, trussW);
            if (facing == null) {
                facing = context.getHorizontalDirection().getOpposite();
            }
            return defaultBlockState()
                    .setValue(FACING, facing)
                    .setValue(FixturePlacement.MOUNT, mount);
        }

        private static boolean isTrussAt(BlockGetter level, BlockPos pos) {
            return level.getBlockState(pos).getBlock() instanceof FixtureBlock fb && fb.kind().isTruss();
        }

        private static Direction horizontalCornerFacing(boolean n, boolean e, boolean s, boolean w) {
            int count = (n ? 1 : 0) + (e ? 1 : 0) + (s ? 1 : 0) + (w ? 1 : 0);
            if (count != 2) return null;
            if (w && s) return Direction.NORTH;
            if (n && w) return Direction.EAST;
            if (e && n) return Direction.SOUTH;
            if (s && e) return Direction.WEST;
            return null;
        }

        private static Direction singleHorizontalNeighborOpposite(boolean n, boolean e, boolean s, boolean w) {
            int count = (n ? 1 : 0) + (e ? 1 : 0) + (s ? 1 : 0) + (w ? 1 : 0);
            if (count != 1) return null;
            if (s) return Direction.NORTH;
            if (w) return Direction.EAST;
            if (n) return Direction.SOUTH;
            if (e) return Direction.WEST;
            return null;
        }
    }

    public static final class Speaker extends FixtureBlock {
        public Speaker(FixtureKind kind, Properties properties) {
            super(kind, properties);
        }

        @Override
        protected BlockState defaultInitialState() {
            return stateDefinition.any()
                    .setValue(FACING, Direction.NORTH)
                    .setValue(FixturePlacement.MOUNT, FixturePlacement.Mount.FLOOR)
                    .setValue(FixturePlacement.PART, 0);
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING, FixturePlacement.MOUNT, FixturePlacement.PART);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            Direction clicked = context.getClickedFace();
            Direction facing = clicked.getAxis().isHorizontal()
                    ? clicked
                    : context.getHorizontalDirection().getOpposite();
            FixturePlacement.Mount mount = kind().isHangingSpeaker()
                    && (clicked == Direction.DOWN || clicked.getAxis().isHorizontal())
                    ? FixturePlacement.Mount.CEILING
                    : FixturePlacement.Mount.FLOOR;
            return defaultBlockState()
                    .setValue(FACING, facing)
                    .setValue(FixturePlacement.MOUNT, mount)
                    .setValue(FixturePlacement.PART, 0);
        }

        @Override
        public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
            return new ItemStack(FixtureItemRegistry.block(kind()));
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return FixturePlacement.speakerShape(kind(), state.getValue(FACING), state.getValue(FixturePlacement.MOUNT),
                    state.getValue(FixturePlacement.PART));
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return state.getValue(FixturePlacement.PART) == 0 ? new FixtureBlockEntity(pos, state) : null;
        }
    }

    public static final class MicStand extends FixtureBlock {
        public MicStand(Properties properties) {
            super(FixtureKind.MIC_STAND, properties);
        }

        @Override
        protected BlockState defaultInitialState() {
            return stateDefinition.any()
                    .setValue(FACING, Direction.NORTH)
                    .setValue(FixturePlacement.PART, 0);
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING, FixturePlacement.PART);
        }

        @Override
        public BlockState getStateForPlacement(BlockPlaceContext context) {
            return defaultBlockState()
                    .setValue(FACING, context.getHorizontalDirection().getOpposite())
                    .setValue(FixturePlacement.PART, 0);
        }

        @Override
        public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
            return new ItemStack(FixtureItemRegistry.block(FixtureKind.MIC_STAND));
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return FixturePlacement.micStandShape(state.getValue(FixturePlacement.PART));
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return state.getValue(FixturePlacement.PART) == 0 ? new FixtureBlockEntity(pos, state) : null;
        }
    }
}
