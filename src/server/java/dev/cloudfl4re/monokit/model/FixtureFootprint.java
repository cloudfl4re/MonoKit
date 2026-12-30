package dev.cloudfl4re.monokit.model;

import java.util.List;

public final class FixtureFootprint {
    private FixtureFootprint() {}

    public static List<Cell> cells(String kind, String facing) {
        return cells(kind, facing, "floor");
    }

    public static List<Cell> cells(String kind, String facing, String mount) {
        if ("truss_vertical".equals(kind)) {
            return spanCells(4, "down".equals(facing) ? "down" : "up");
        }
        if ("short_speaker".equals(kind)) {
            return spanCells(3, "ceiling".equalsIgnoreCase(mount) ? "down" : "up");
        }
        if ("long_speaker".equals(kind)) {
            return spanCells(5, "ceiling".equalsIgnoreCase(mount) ? "down" : "up");
        }
        if ("stack_speaker".equals(kind)) {
            return spanCells(3, "up");
        }
        if ("sub_speaker".equals(kind)) {
            return spanCells(2, facing);
        }
        if ("speaker".equals(kind)) {
            return List.of(new Cell(0, 0, 0));
        }
        if ("mic_stand".equals(kind)) {
            return spanCells(2, "up");
        }
        int len = switch (kind == null ? "" : kind) {
            case "truss_1" -> 1;
            case "truss_2" -> 2;
            case "truss_3" -> 3;
            case "truss" -> 4;
            default -> 0;
        };
        if (len <= 1) return List.of(new Cell(0, 0, 0));
        return spanCells(len, facing);
    }

    private static List<Cell> spanCells(int length, String facing) {
        int dx, dy, dz;
        if ("up".equals(facing)) {
            dx = 0; dy = 1; dz = 0;
        } else if ("down".equals(facing)) {
            dx = 0; dy = -1; dz = 0;
        } else {
            dy = 0;
            dx = switch (facing == null ? "north" : facing) { case "south" -> -1; case "east", "west" -> 0; default -> 1; };
            dz = switch (facing == null ? "north" : facing) { case "east" -> 1; case "west" -> -1; default -> 0; };
        }
        var out = new java.util.ArrayList<Cell>(length);
        for (int i = 0; i < length; i++) {
            out.add(new Cell(dx * i, dy * i, dz * i));
        }
        return List.copyOf(out);
    }

    public static boolean contains(FixtureRecord fixture, int x, int y, int z) {
        return cells(fixture.kind, fixture.facing, fixture.mount).stream()
                .anyMatch(c -> fixture.x + c.x() == x && fixture.y + c.y() == y && fixture.z + c.z() == z);
    }

    public record Cell(int x, int y, int z) {}
}
