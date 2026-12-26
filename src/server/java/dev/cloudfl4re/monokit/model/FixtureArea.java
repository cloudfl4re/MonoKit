package dev.cloudfl4re.monokit.model;

public record FixtureArea(String dimension, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
    public static FixtureArea between(String dimension, int x1, int y1, int z1, int x2, int y2, int z2) {
        return new FixtureArea(dimension, Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
                Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2));
    }

    public boolean contains(int x, int y, int z) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    public boolean intersects(FixtureRecord record) {
        if (!dimension.equals(record.dimension)) return false;
        if (contains(record.x, record.y, record.z)) return true;
        for (var cell : FixtureFootprint.cells(record.kind, record.facing, record.mount)) {
            if (contains(record.x + cell.x(), record.y + cell.y(), record.z + cell.z())) return true;
        }
        return false;
    }
}
