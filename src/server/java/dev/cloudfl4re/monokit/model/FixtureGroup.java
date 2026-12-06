package dev.cloudfl4re.monokit.model;

import java.util.List;
import java.util.UUID;

public record FixtureGroup(UUID id, String name, List<UUID> fixtures) {
    public FixtureGroup {
        fixtures = List.copyOf(fixtures);
    }
}
