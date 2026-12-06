package dev.cloudfl4re.monokit.client;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;

public final class ClientFixtures {
    private static volatile Map<UUID, ClientFixture> fixtures = Map.of();
    private static volatile Map<BlockPos, ClientFixture> byPos = Map.of();

    private ClientFixtures() {}

    public static Collection<ClientFixture> all() { return fixtures.values(); }

    public static ClientFixture byId(UUID id) { return id == null ? null : fixtures.get(id); }

    public static ClientFixture byPos(BlockPos pos) { return byPos.get(pos); }

    public static void setFollowTarget(UUID id, String target) {
        if (id == null) return;
        var current = fixtures.get(id);
        if (current == null) return;
        var updated = current.withFollowTarget(target);
        if (updated == current) return;
        var next = new HashMap<UUID, ClientFixture>(fixtures);
        next.put(id, updated);
        fixtures = Map.copyOf(next);
        var posMap = new HashMap<BlockPos, ClientFixture>(byPos);
        posMap.put(updated.pos(), updated);
        byPos = Map.copyOf(posMap);
        if (updated.followTarget().isEmpty()) {
            FixtureAnimation.clearFollowSmooth(id);
        }
    }

    public static void replace(Map<UUID, ClientFixture> next) {
        for (var id : fixtures.keySet()) if (!next.containsKey(id)) FixtureAnimation.remove(id);
        fixtures = Map.copyOf(next);
        var posMap = new HashMap<BlockPos, ClientFixture>(next.size() * 2);
        for (var f : next.values()) posMap.put(f.pos(), f);
        byPos = Map.copyOf(posMap);
    }

    public static void clear() {
        fixtures = Map.of();
        byPos = Map.of();
        FixtureAnimation.clear();
        BeamOcclusion.clear();
        PanelWashMeshes.clear();
    }
}
