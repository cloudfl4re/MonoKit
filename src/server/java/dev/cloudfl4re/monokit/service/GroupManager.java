package dev.cloudfl4re.monokit.service;

import dev.cloudfl4re.monokit.model.FixtureGroup;
import dev.cloudfl4re.monokit.persistence.ShowDocument;
import java.util.List;
import java.util.UUID;

public final class GroupManager {
    private final ShowDocument document;
    private final FixtureManager fixtures;

    public GroupManager(ShowDocument document, FixtureManager fixtures) {
        this.document = document;
        this.fixtures = fixtures;
    }

    public void save(UUID id, String name, List<UUID> members) {
        if (members.size() > 4096 || members.stream().distinct().count() != members.size()) throw new IllegalArgumentException("invalid");
        members.forEach(fixtures::require);
        if (id != null && document.groups.stream().noneMatch(group -> group.id().equals(id))) throw new IllegalArgumentException("not_found");
        if (id == null && document.groups.size() >= 256) throw new IllegalArgumentException("invalid");
        UUID groupId = id == null ? UUID.randomUUID() : id;
        var group = new FixtureGroup(groupId, Names.validate(name), members);
        document.groups.removeIf(value -> value.id().equals(groupId));
        document.groups.add(group);
    }

    public void delete(UUID id) {
        if (!document.groups.removeIf(group -> group.id().equals(id))) throw new IllegalArgumentException("not_found");
    }
}
