package dev.cloudfl4re.monokit.items;

import dev.cloudfl4re.monokit.model.FixtureKind;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class FixturePlacement {
    public static final BooleanProperty VERTICAL = BooleanProperty.create("vertical");
    public static final EnumProperty<Mount> MOUNT = EnumProperty.create("mount", Mount.class);
    public static final EnumProperty<LineSlot> SLOT = EnumProperty.create("slot", LineSlot.class);
    public static final DirectionProperty TRUSS_FACING = BlockStateProperties.FACING;
    public static final IntegerProperty PART = IntegerProperty.create("part", 0, 4);

    public static final float SHORT_SPEAKER_HEIGHT = 2.753f;
    public static final float LONG_SPEAKER_HEIGHT = 4.816f;
    public static final float STACK_SPEAKER_HEIGHT = 2.375f;
    public static final float SUB_SPEAKER_HEIGHT = 0.96875f;
    public static final float SPEAKER_HEIGHT = 0.9375f;
    public static final float MIC_STAND_HEIGHT = 1.525f;

    public static final float LASER_PIVOT_Y = 0.35f;
    public static final float LASER_WALL_DY = 0.15f;
    public static final float LASER_WALL_DZ = 0.0470f;
    public static final float LASER_CEILING_DY = 0.1970f;

    public static final float Q7_CENTER_Y = 0.2852f;
    public static final float Q7_PIVOT_Y = 0.3750f;
    public static final float Q7_WALL_DY = 0.1250f;
    public static final float Q7_WALL_DZ = 0.1016f;
    public static final float Q7_CEILING_DY = 0.2500f;

    public static final float LINE_CENTER_Y = 0.1319f;
    public static final float LINE_PIVOT_Y = 0.141544f;
    public static final float LINE_MIDDLE_DY = 0.3585f;
    public static final float LINE_TOP_DY = 0.7426f;
    public static final float LINE_WALL_DZ = 0.3649f;
    public static final float LINE_CEILING_DY = 0.7233f;
    public static final float LINE_VERT_SHIFT = 0.3585f;

    private static final VoxelShape[][] PROFILE_SHAPES = new VoxelShape[3][4];
    private static final VoxelShape[][] LASER_SHAPES = new VoxelShape[3][4];
    private static final VoxelShape[][][] Q7_SHAPES = new VoxelShape[2][3][4];
    private static final VoxelShape[][][][] LINE_SHAPES = new VoxelShape[2][3][3][4];
    private static final VoxelShape[][] TRUSS_CORNER_SHAPES = new VoxelShape[3][4];
    private static final VoxelShape SHORT_SPEAKER_CAP_FLOOR = Block.box(0.0, 0.0, 0.0, 16.0, 12.05, 16.0);
    private static final VoxelShape SHORT_SPEAKER_CAP_CEILING = Block.box(0.0, 3.95, 0.0, 16.0, 16.0, 16.0);
    private static final VoxelShape LONG_SPEAKER_CAP_FLOOR = Block.box(0.0, 0.0, 0.0, 16.0, 13.06, 16.0);
    private static final VoxelShape LONG_SPEAKER_CAP_CEILING = Block.box(0.0, 2.94, 0.0, 16.0, 16.0, 16.0);
    private static final VoxelShape STACK_SPEAKER_CAP_FLOOR = Block.box(0.0, 0.0, 0.0, 16.0, 6.0, 16.0);
    private static final VoxelShape[] SUB_SPEAKER_SHAPES = rotatedShapes(0.0, 0.0, 0.03125, 1.0, 0.96875, 0.96875);
    private static final VoxelShape[] SPEAKER_SHAPES = rotatedShapes(0.15, 0.0, 0.15, 0.85, 0.94, 0.85);
    private static final VoxelShape MIC_STAND_BASE_SHAPE = Block.box(4.0, 0.0, 4.0, 12.0, 16.0, 12.0);
    private static final VoxelShape MIC_STAND_TOP_SHAPE = Block.box(4.5, 0.0, 4.5, 11.5, (MIC_STAND_HEIGHT - 1.0) * 16.0, 11.5);

    static {
        PROFILE_SHAPES[Mount.FLOOR.ordinal()] = rotatedShapes(0.20, 0.00, 0.09, 0.80, 0.94, 0.75);
        PROFILE_SHAPES[Mount.WALL.ordinal()] = rotatedShapes(0.20, 0.18, 0.06, 0.80, 0.82, 1.00);
        PROFILE_SHAPES[Mount.CEILING.ordinal()] = rotatedShapes(0.20, 0.06, 0.09, 0.80, 1.00, 0.75);

        LASER_SHAPES[Mount.FLOOR.ordinal()] = rotatedShapes(0.03, 0.00, 0.08, 0.97, 0.81, 0.91);
        LASER_SHAPES[Mount.WALL.ordinal()] = rotatedShapes(0.03, 0.15, 0.13, 0.97, 0.79, 1.00);
        LASER_SHAPES[Mount.CEILING.ordinal()] = rotatedShapes(0.03, 0.19, 0.08, 0.97, 1.00, 0.91);

        for (int v = 0; v < 2; v++) {
            boolean vert = v == 1;
            for (var mount : Mount.values()) {
                double minX, maxX, minY, maxY, minZ, maxZ;
                if (mount == Mount.WALL) {
                    minZ = 0.531;
                    maxZ = 1.000;
                    if (vert) {
                        minX = 0.305;
                        maxX = 0.695;
                        minY = 0.046;
                        maxY = 0.954;
                    } else {
                        minX = 0.046;
                        maxX = 0.954;
                        minY = 0.311;
                        maxY = 0.696;
                    }
                } else if (mount == Mount.CEILING) {
                    minZ = 0.432;
                    maxZ = 0.638;
                    if (vert) {
                        minX = 0.215;
                        maxX = 0.785;
                        minY = 0.046;
                        maxY = 0.954;
                    } else {
                        minX = 0.046;
                        maxX = 0.954;
                        minY = 0.436;
                        maxY = 1.000;
                    }
                } else {
                    minZ = 0.409;
                    maxZ = 0.598;
                    if (vert) {
                        minX = 0.215;
                        maxX = 0.785;
                        minY = 0.046;
                        maxY = 0.954;
                    } else {
                        minX = 0.046;
                        maxX = 0.954;
                        minY = 0.000;
                        maxY = 0.571;
                    }
                }
                Q7_SHAPES[v][mount.ordinal()] = rotatedShapes(minX, minY, minZ, maxX, maxY, maxZ);
            }
        }

        for (int v = 0; v < 2; v++) {
            boolean vert = v == 1;
            for (var mount : Mount.values()) {
                double minZ = mount == Mount.WALL ? 0.774 : 0.410;
                double maxZ = mount == Mount.WALL ? 1.000 : 0.578;
                for (var slot : LineSlot.values()) {
                    double minX, maxX, minY, maxY;
                    if (vert) {
                        double dx = switch (slot) {
                            case BOTTOM -> -LINE_VERT_SHIFT;
                            case TOP -> LINE_VERT_SHIFT;
                            case MIDDLE -> 0.0;
                        };
                        minX = Math.clamp(0.5 + dx - 0.126, 0.0, 1.0);
                        maxX = Math.clamp(0.5 + dx + 0.126, 0.0, 1.0);
                        minY = 0.010;
                        maxY = 0.990;
                    } else if (mount == Mount.CEILING) {
                        minX = 0.010;
                        maxX = 0.990;
                        minY = 0.749;
                        maxY = 1.000;
                    } else {
                        double dy = switch (slot) {
                            case BOTTOM -> 0.0;
                            case MIDDLE -> LINE_MIDDLE_DY;
                            case TOP -> LINE_TOP_DY;
                        };
                        minX = 0.010;
                        maxX = 0.990;
                        minY = Math.clamp((mount == Mount.WALL ? 0.025 : 0.006) + dy, 0.0, 1.0);
                        maxY = Math.clamp(0.258 + dy, 0.0, 1.0);
                    }
                    LINE_SHAPES[v][mount.ordinal()][slot.ordinal()] = rotatedShapes(minX, minY, minZ, maxX, maxY, maxZ);
                }
            }
        }

        TRUSS_CORNER_SHAPES[Mount.FLOOR.ordinal()] = rotatedMultiShapes(new double[][] {
                {0.02, 0.00, 0.00, 0.98, 0.34, 1.00},
                {0.02, 0.34, 0.34, 0.98, 0.67, 1.00},
                {0.02, 0.67, 0.67, 0.98, 1.00, 1.00}
        });
        TRUSS_CORNER_SHAPES[Mount.CEILING.ordinal()] = rotatedMultiShapes(new double[][] {
                {0.02, 0.66, 0.00, 0.98, 1.00, 1.00},
                {0.02, 0.33, 0.34, 0.98, 0.66, 1.00},
                {0.02, 0.00, 0.67, 0.98, 0.33, 1.00}
        });
        TRUSS_CORNER_SHAPES[Mount.WALL.ordinal()] = rotatedMultiShapes(new double[][] {
                {0.00, 0.02, 0.66, 1.00, 0.98, 1.00},
                {0.00, 0.02, 0.33, 0.66, 0.98, 0.66},
                {0.00, 0.02, 0.00, 0.33, 0.98, 0.33}
        });
    }

    private FixturePlacement() {}

    public static float facingYawDegrees(Direction facing) {
        return switch (facing) {
            case EAST -> -90f;
            case SOUTH -> 180f;
            case WEST -> 90f;
            default -> 0f;
        };
    }

    public static Direction trussFacingForClick(Direction clicked) {
        return switch (clicked) {
            case UP -> Direction.UP;
            case DOWN -> Direction.DOWN;
            case EAST -> Direction.NORTH;
            case SOUTH -> Direction.EAST;
            case WEST -> Direction.SOUTH;
            case NORTH -> Direction.WEST;
        };
    }

    public static int facingIndex(Direction facing) {
        return switch (facing) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
    }

    public static VoxelShape shapeFor(FixtureKind kind, Direction facing, boolean vertical, Mount mount, LineSlot slot) {
        int dir = facingIndex(facing);
        return switch (kind) {
            case PROFILE, FOLLOW -> PROFILE_SHAPES[mount.ordinal()][dir];
            case LASER -> LASER_SHAPES[mount.ordinal()][dir];
            case Q7 -> Q7_SHAPES[vertical ? 1 : 0][mount.ordinal()][dir];
            case LINE -> LINE_SHAPES[vertical ? 1 : 0][mount.ordinal()][slot.ordinal()][dir];
            case TRUSS_CORNER -> TRUSS_CORNER_SHAPES[mount.ordinal()][dir];
            case TRUSS_1, TRUSS_2, TRUSS_3, TRUSS, TRUSS_VERTICAL,
                 SHORT_SPEAKER, LONG_SPEAKER, STACK_SPEAKER -> Shapes.block();
            case SUB_SPEAKER -> SUB_SPEAKER_SHAPES[dir];
            case SPEAKER -> SPEAKER_SHAPES[dir];
            case MIC_STAND -> MIC_STAND_BASE_SHAPE;
            case HANDHELD_MIC -> Shapes.block();
        };
    }

    public static VoxelShape speakerShape(FixtureKind kind, Direction facing, Mount mount, int part) {
        if (kind == FixtureKind.SPEAKER) {
            return SPEAKER_SHAPES[facingIndex(facing)];
        }
        if (kind == FixtureKind.SUB_SPEAKER) {
            return SUB_SPEAKER_SHAPES[facingIndex(facing)];
        }
        return speakerShape(kind, mount, part);
    }

    public static VoxelShape micStandShape(int part) {
        return part == 0 ? MIC_STAND_BASE_SHAPE : MIC_STAND_TOP_SHAPE;
    }

    public static VoxelShape speakerShape(FixtureKind kind, Mount mount, int part) {
        int last = kind.speakerHeight() - 1;
        if (part < last) return Shapes.block();
        boolean ceiling = kind.isHangingSpeaker() && mount == Mount.CEILING;
        return switch (kind) {
            case SHORT_SPEAKER -> ceiling ? SHORT_SPEAKER_CAP_CEILING : SHORT_SPEAKER_CAP_FLOOR;
            case LONG_SPEAKER -> ceiling ? LONG_SPEAKER_CAP_CEILING : LONG_SPEAKER_CAP_FLOOR;
            case STACK_SPEAKER -> STACK_SPEAKER_CAP_FLOOR;
            default -> Shapes.block();
        };
    }

    private static VoxelShape[] rotatedMultiShapes(double[][] boxes) {
        VoxelShape[] out = new VoxelShape[] { Shapes.empty(), Shapes.empty(), Shapes.empty(), Shapes.empty() };
        for (double[] b : boxes) {
            VoxelShape[] part = rotatedShapes(b[0], b[1], b[2], b[3], b[4], b[5]);
            for (int i = 0; i < 4; i++) {
                out[i] = Shapes.or(out[i], part[i]);
            }
        }
        return out;
    }

    private static VoxelShape[] rotatedShapes(double x0, double y0, double z0, double x1, double y1, double z1) {
        VoxelShape[] out = new VoxelShape[4];
        out[0] = Block.box(x0 * 16.0, y0 * 16.0, z0 * 16.0, x1 * 16.0, y1 * 16.0, z1 * 16.0);
        out[1] = Block.box((1.0 - z1) * 16.0, y0 * 16.0, x0 * 16.0, (1.0 - z0) * 16.0, y1 * 16.0, x1 * 16.0);
        out[2] = Block.box((1.0 - x1) * 16.0, y0 * 16.0, (1.0 - z1) * 16.0, (1.0 - x0) * 16.0, y1 * 16.0, (1.0 - z0) * 16.0);
        out[3] = Block.box(z0 * 16.0, y0 * 16.0, (1.0 - x1) * 16.0, z1 * 16.0, y1 * 16.0, (1.0 - x0) * 16.0);
        return out;
    }

    public enum Mount implements StringRepresentable {
        FLOOR("floor"),
        WALL("wall"),
        CEILING("ceiling");

        private final String serialized;

        Mount(String serialized) {
            this.serialized = serialized;
        }

        @Override
        public String getSerializedName() {
            return serialized;
        }

        public Mount next() {
            return switch (this) {
                case FLOOR -> WALL;
                case WALL -> CEILING;
                case CEILING -> FLOOR;
            };
        }
    }

    public enum LineSlot implements StringRepresentable {
        BOTTOM("bottom"),
        MIDDLE("middle"),
        TOP("top");

        private final String serialized;

        LineSlot(String serialized) {
            this.serialized = serialized;
        }

        @Override
        public String getSerializedName() {
            return serialized;
        }

        public LineSlot next() {
            return switch (this) {
                case BOTTOM -> MIDDLE;
                case MIDDLE -> TOP;
                case TOP -> BOTTOM;
            };
        }
    }
}
