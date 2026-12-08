package dev.cloudfl4re.monokit.console.region;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

public final class MkcSelectionState {
    public static final long MAX_VOLUME = 1_000_000L;

    private static boolean toolActive;
    private static ResourceLocation dimension;
    private static BlockPos pos1;
    private static BlockPos pos2;

    private MkcSelectionState() {}

    public static boolean isToolActive() {
        return toolActive;
    }

    public static boolean toggleTool() {
        toolActive = !toolActive;
        return toolActive;
    }

    public static void setToolActive(boolean active) {
        toolActive = active;
    }

    public static ResourceLocation dimension() {
        return dimension;
    }

    public static BlockPos pos1() {
        return pos1;
    }

    public static BlockPos pos2() {
        return pos2;
    }

    public static void setPos1(ResourceLocation dim, BlockPos pos) {
        if (dim == null || pos == null) return;
        if (dimension != null && !dimension.equals(dim)) {
            pos2 = null;
        }
        dimension = dim;
        pos1 = pos.immutable();
    }

    public static void setPos2(ResourceLocation dim, BlockPos pos) {
        if (dim == null || pos == null) return;
        if (dimension != null && !dimension.equals(dim)) {
            pos1 = null;
        }
        dimension = dim;
        pos2 = pos.immutable();
    }

    public static boolean hasBoth() {
        return dimension != null && pos1 != null && pos2 != null;
    }

    public static BlockPos minPos() {
        if (!hasBoth()) return null;
        return new BlockPos(
                Math.min(pos1.getX(), pos2.getX()),
                Math.min(pos1.getY(), pos2.getY()),
                Math.min(pos1.getZ(), pos2.getZ()));
    }

    public static BlockPos maxPos() {
        if (!hasBoth()) return null;
        return new BlockPos(
                Math.max(pos1.getX(), pos2.getX()),
                Math.max(pos1.getY(), pos2.getY()),
                Math.max(pos1.getZ(), pos2.getZ()));
    }

    public static long sizeX() {
        return hasBoth() ? Math.abs((long) pos2.getX() - pos1.getX()) + 1L : 0L;
    }

    public static long sizeY() {
        return hasBoth() ? Math.abs((long) pos2.getY() - pos1.getY()) + 1L : 0L;
    }

    public static long sizeZ() {
        return hasBoth() ? Math.abs((long) pos2.getZ() - pos1.getZ()) + 1L : 0L;
    }

    public static long volume() {
        return hasBoth() ? sizeX() * sizeY() * sizeZ() : 0L;
    }

    public static void clear() {
        toolActive = false;
        dimension = null;
        pos1 = null;
        pos2 = null;
    }
}
