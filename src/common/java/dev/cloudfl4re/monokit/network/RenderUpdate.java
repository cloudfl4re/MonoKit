package dev.cloudfl4re.monokit.network;

import dev.cloudfl4re.monokit.model.LightingState;
import java.util.UUID;

public record RenderUpdate(UUID id, LightingState state) {}
