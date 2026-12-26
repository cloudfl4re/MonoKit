package dev.cloudfl4re.monokit.service;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class BinderSelections {
    private final Map<UUID, Corner> starts = new ConcurrentHashMap<>();

    public void start(UUID player, Corner corner) {
        starts.put(player, corner);
    }

    public Corner take(UUID player) {
        return starts.remove(player);
    }

    public void clear() {
        starts.clear();
    }

    public record Corner(UUID world, UUID stage, int x, int y, int z) {}
}
