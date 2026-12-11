package dev.cloudfl4re.monokit.client.audio;

import dev.cloudfl4re.monokit.items.FixturePlacement;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

public record ClientMic(
        UUID id,
        String name,
        boolean stand,
        BlockPos pos,
        String stageId,
        boolean enabled,
        boolean locked,
        boolean earMonitor,
        double gain,
        UUID activeUserId,
        String activeUserName,
        long revision) {

    public ClientMic {
        name = name == null ? "" : name;
        pos = pos == null ? BlockPos.ZERO : pos;
        stageId = stageId == null ? "" : stageId;
        gain = Double.isFinite(gain) ? Math.clamp(gain, 0.0, 2.0) : 1.0;
        activeUserName = activeUserName == null ? "" : activeUserName;
    }

    public boolean isLive() {
        return enabled && !locked && !stageId.isEmpty() && activeUserId != null;
    }

    public Vec3 badgeAnchor() {
        return new Vec3(pos.getX() + 0.5, pos.getY() + FixturePlacement.MIC_STAND_HEIGHT + 0.33, pos.getZ() + 0.5);
    }
}
