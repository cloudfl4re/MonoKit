package dev.cloudfl4re.monokit.client;

import dev.cloudfl4re.monokit.model.FixtureKind;
import java.util.UUID;
import net.minecraft.core.BlockPos;

public record ClientFixture(UUID id, BlockPos pos, FixtureKind kind, String facing, String followTarget) {
    public ClientFixture {
        followTarget = followTarget == null ? "" : followTarget;
    }

    public ClientFixture(UUID id, BlockPos pos, FixtureKind kind, String facing) {
        this(id, pos, kind, facing, "");
    }

    public ClientFixture withFollowTarget(String target) {
        String normalized = target == null ? "" : target;
        if (normalized.equals(followTarget)) return this;
        return new ClientFixture(id, pos, kind, facing, normalized);
    }
}
