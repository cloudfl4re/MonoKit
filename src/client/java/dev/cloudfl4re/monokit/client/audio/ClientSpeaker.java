package dev.cloudfl4re.monokit.client.audio;

import dev.cloudfl4re.monokit.items.FixturePlacement;
import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.model.SpeakerChannel;
import dev.cloudfl4re.monokit.model.SpeakerState;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

public record ClientSpeaker(
        UUID id,
        String name,
        BlockPos pos,
        FixtureKind kind,
        String facing,
        String mount,
        String stageId,
        boolean enabled,
        SpeakerChannel channel,
        double gain,
        double maxDistance,
        String videoTarget,
        long revision) {

    public ClientSpeaker {
        name = name == null ? "" : name;
        facing = facing == null ? "north" : facing.toLowerCase(Locale.ROOT);
        mount = mount == null ? "floor" : mount.toLowerCase(Locale.ROOT);
        stageId = stageId == null ? "" : stageId;
        channel = channel == null ? SpeakerChannel.MONO : channel;
        gain = Double.isFinite(gain) ? Math.clamp(gain, SpeakerState.MIN_GAIN, SpeakerState.MAX_GAIN) : 1.0;
        maxDistance = Double.isFinite(maxDistance) && maxDistance > 0
                ? Math.clamp(maxDistance, SpeakerState.MIN_DISTANCE, SpeakerState.MAX_DISTANCE)
                : SpeakerState.defaultMaxDistance(kind);
        videoTarget = SpeakerState.sanitizeVideoTarget(videoTarget);
    }

    public boolean isCeilingMounted() {
        return kind != null && kind.isHangingSpeaker() && "ceiling".equalsIgnoreCase(mount);
    }

    public float physicalHeight() {
        if (kind == null) return 3.0f;
        return switch (kind) {
            case LONG_SPEAKER -> FixturePlacement.LONG_SPEAKER_HEIGHT;
            case STACK_SPEAKER -> FixturePlacement.STACK_SPEAKER_HEIGHT;
            case SHORT_SPEAKER -> FixturePlacement.SHORT_SPEAKER_HEIGHT;
            case SUB_SPEAKER -> FixturePlacement.SUB_SPEAKER_HEIGHT;
            case SPEAKER -> FixturePlacement.SPEAKER_HEIGHT;
            default -> 1.0f;
        };
    }

    public boolean isSubwoofer() {
        return kind != null && kind.isSubwoofer();
    }

    private int lateralDx() {
        return switch (facing) {
            case "south" -> -1;
            case "east", "west" -> 0;
            default -> 1;
        };
    }

    private int lateralDz() {
        return switch (facing) {
            case "east" -> 1;
            case "west" -> -1;
            default -> 0;
        };
    }

    public Vec3 acousticOrigin() {
        float h = physicalHeight();
        double y = isCeilingMounted()
                ? pos.getY() + 1.0 - h * 0.5
                : pos.getY() + h * 0.5;
        if (kind != null && kind.speakerWidth() > 1) {
            double halfSpan = (kind.speakerWidth() - 1) * 0.5;
            return new Vec3(pos.getX() + 0.5 + lateralDx() * halfSpan, y, pos.getZ() + 0.5 + lateralDz() * halfSpan);
        }
        return new Vec3(pos.getX() + 0.5, y, pos.getZ() + 0.5);
    }

    public Vec3 emissionPoint() {
        return emissionPoint(acousticOrigin());
    }

    Vec3 emissionPoint(Vec3 center) {
        double frontOffset = kind != null && kind.isRoomSpeaker() ? 0.42
                : (kind != null && kind.isSubwoofer() ? 0.52 : 0.56);
        Vec3 direction = facingVector();
        return center.add(direction.x * frontOffset, 0.0, direction.z * frontOffset);
    }

    public Vec3 facingVector() {
        return switch (facing) {
            case "east" -> new Vec3(1.0, 0.0, 0.0);
            case "south" -> new Vec3(0.0, 0.0, 1.0);
            case "west" -> new Vec3(-1.0, 0.0, 0.0);
            default -> new Vec3(0.0, 0.0, -1.0);
        };
    }

    public Vec3 badgeAnchor() {
        Vec3 origin = acousticOrigin();
        Vec3 dir = facingVector();
        if (kind != null && kind.isRoomSpeaker()) {
            return new Vec3(origin.x + dir.x * 0.48, origin.y + 0.35, origin.z + dir.z * 0.48);
        }
        if (kind != null && kind.isSubwoofer()) {
            return new Vec3(origin.x + dir.x * 0.60, origin.y + 0.55, origin.z + dir.z * 0.60);
        }
        return new Vec3(origin.x + dir.x * 0.78, origin.y, origin.z + dir.z * 0.78);
    }

    public List<BlockPos> footprintPositions() {
        if (kind != null && kind.speakerWidth() > 1) {
            int width = kind.speakerWidth();
            int dx = lateralDx();
            int dz = lateralDz();
            var result = new ArrayList<BlockPos>(width);
            for (int i = 0; i < width; i++) {
                result.add(pos.offset(dx * i, 0, dz * i));
            }
            return List.copyOf(result);
        }
        int count = kind == null ? 1 : Math.max(1, kind.speakerHeight());
        int step = isCeilingMounted() ? -1 : 1;
        var result = new ArrayList<BlockPos>(count);
        for (int i = 0; i < count; i++) {
            result.add(pos.offset(0, i * step, 0));
        }
        return List.copyOf(result);
    }

    public double referenceDistance() {
        return SpeakerState.defaultReferenceDistance(kind);
    }

    public float innerConeAngle() {
        return SpeakerState.defaultInnerConeAngle(kind);
    }

    public float outerConeAngle() {
        return SpeakerState.defaultOuterConeAngle(kind);
    }

    public float outerConeGain() {
        return SpeakerState.defaultOuterConeGain(kind);
    }
}
