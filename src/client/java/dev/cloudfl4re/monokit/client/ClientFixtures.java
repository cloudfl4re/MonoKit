package dev.cloudfl4re.monokit.client;

import dev.cloudfl4re.monokit.model.FixtureKind;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;

public final class ClientFixtures {
    private static final Directory EMPTY = new Directory(Map.of(), Map.of(), List.of(), Map.of());
    private static volatile Directory directory = EMPTY;

    private ClientFixtures() {}

    public static Collection<ClientFixture> all() { return directory.fixtures.values(); }

    public static ClientFixture byId(UUID id) { return id == null ? null : directory.fixtures.get(id); }

    public static ClientFixture byPos(BlockPos pos) { return directory.byPos.get(pos); }

    static List<ClientFixture> beams() { return directory.beams; }

    static Map<UUID, ClientFixture> panels() { return directory.panels; }

    public static void setFollowTarget(UUID id, String target) {
        if (id == null) return;
        var previous = directory;
        var current = previous.fixtures.get(id);
        if (current == null) return;
        var updated = current.withFollowTarget(target);
        if (updated == current) return;
        var next = new HashMap<UUID, ClientFixture>(previous.fixtures);
        next.put(id, updated);
        var posMap = new HashMap<BlockPos, ClientFixture>(previous.byPos);
        posMap.put(updated.pos(), updated);
        directory = index(next, posMap);
        if (updated.followTarget().isEmpty()) {
            FixtureAnimation.clearFollowSmooth(id);
        }
    }

    public static void replace(Map<UUID, ClientFixture> next) {
        for (var id : directory.fixtures.keySet()) if (!next.containsKey(id)) FixtureAnimation.remove(id);
        var posMap = new HashMap<BlockPos, ClientFixture>(next.size() * 2);
        for (var f : next.values()) posMap.put(f.pos(), f);
        directory = index(next, posMap);
    }

    private static Directory index(Map<UUID, ClientFixture> next, Map<BlockPos, ClientFixture> positions) {
        var fixtures = Map.copyOf(next);
        var beams = new ArrayList<ClientFixture>();
        var panels = new LinkedHashMap<UUID, ClientFixture>();
        for (var fixture : fixtures.values()) {
            if (fixture.kind().emitsBeam()) beams.add(fixture);
            if (fixture.kind() == FixtureKind.Q7 || fixture.kind() == FixtureKind.LINE) {
                panels.put(fixture.id(), fixture);
            }
        }
        return new Directory(fixtures, Map.copyOf(positions), List.copyOf(beams), Collections.unmodifiableMap(panels));
    }

    public static void clear() {
        directory = EMPTY;
        FixtureAnimation.clear();
        BeamOcclusion.clear();
        PanelWashMeshes.clear();
    }

    private record Directory(Map<UUID, ClientFixture> fixtures, Map<BlockPos, ClientFixture> byPos,
                             List<ClientFixture> beams, Map<UUID, ClientFixture> panels) {}
}
