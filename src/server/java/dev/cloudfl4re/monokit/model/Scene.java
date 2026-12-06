package dev.cloudfl4re.monokit.model;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record Scene(UUID id, String name, String stageId, long savedAt, Map<UUID, LightingState> states,
                    List<FixtureGroup> groups) {
    public Scene {
        if (stageId == null) stageId = "";
        states = states == null ? Map.of() : Map.copyOf(states);
        groups = groups == null ? List.of() : List.copyOf(groups);
    }
}
