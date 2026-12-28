package dev.cloudfl4re.monopyro.block;

import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.DeviceMount;
import dev.cloudfl4re.monopyro.api.Settings;
import dev.cloudfl4re.monopyro.net.Shot;
import dev.cloudfl4re.monopyro.server.Stages;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class DeviceEntity extends BlockEntity {
    private UUID id = UUID.randomUUID();
    private String name = "";
    private String stageId = "";
    private final DeviceKind kind;
    private Settings settings;
    private double poseTime = Double.NaN;
    private double smoothYaw;
    private double smoothTilt;

    public DeviceEntity(BlockPos pos, BlockState state) {
        super(StageBlocks.DEVICE.get(), pos, state);
        kind = ((DeviceBlock) state.getBlock()).kind();
        settings = Settings.defaults(kind);
    }

    public DeviceKind kind() { return kind; }
    public UUID id() { return id; }
    public String name() { return name; }
    public String stageId() { return stageId; }
    public Settings settings() { return settings; }
    public float smoothYaw() { return (float) smoothYaw; }
    public float smoothTilt() { return (float) smoothTilt; }

    public void updatePose(float partialTick) {
        double now = level.getGameTime() + (double) partialTick;
        if (Double.isNaN(poseTime) || now < poseTime) {
            smoothYaw = settings.yaw();
            smoothTilt = settings.tilt();
        } else if (now > poseTime && (smoothYaw != settings.yaw() || smoothTilt != settings.tilt())) {
            double weight = -Math.expm1((poseTime - now) * .85);
            smoothYaw += Mth.wrapDegrees(settings.yaw() - smoothYaw) * weight;
            smoothTilt += (settings.tilt() - smoothTilt) * weight;
            if (Math.abs(Mth.wrapDegrees(settings.yaw() - smoothYaw)) < .0001f) smoothYaw = settings.yaw();
            if (Math.abs(settings.tilt() - smoothTilt) < .0001f) smoothTilt = settings.tilt();
        }
        poseTime = now;
    }

    public void bindStage(String nextStageId) {
        String next = nextStageId == null ? "" : nextStageId;
        if (!stageId.equals(next)) {
            var stage = level instanceof ServerLevel server ? Stages.of(server) : null;
            if (stage != null) stage.release(this);
            stageId = next;
            setChanged();
            if (stage != null) stage.changed(this);
        }
        if (level instanceof ServerLevel server) {
            BlockState state = getBlockState();
            server.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_CLIENTS);
        }
    }

    public Shot shot(Settings snapshot, long seed) {
        BlockState state = getBlockState();
        return new Shot(worldPosition, kind, snapshot, seed, state.getValue(DeviceBlock.FACING), state.getValue(DeviceBlock.MOUNT));
    }

    public void reidentify() {
        id = UUID.randomUUID();
        setChanged();
    }

    public void configure(String label, Settings nextSettings) {
        name = label;
        settings = nextSettings;
        setChanged();
        if (level instanceof ServerLevel server) {
            BlockState state = getBlockState();
            BlockState nextState = state;
            if (nextSettings.mount() != state.getValue(DeviceBlock.MOUNT)) {
                nextState = state.setValue(DeviceBlock.MOUNT, nextSettings.mount());
                if (nextSettings.mount() == DeviceMount.WALL) {
                    nextState = nextState.setValue(DeviceBlock.FACING, nextSettings.facingFromYaw());
                }
                server.setBlock(worldPosition, nextState, Block.UPDATE_CLIENTS);
            }
            server.sendBlockUpdated(worldPosition, nextState, nextState, Block.UPDATE_CLIENTS);
            Stages.of(server).changed(this);
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider provider) {
        return saveWithoutMetadata(provider);
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider provider) {
        super.loadAdditional(tag, provider);
        if (tag.hasUUID("DeviceId")) id = tag.getUUID("DeviceId");
        name = tag.getString("Name");
        stageId = tag.getString("StageId");
        settings = Settings.defaults(kind).patch(kind, tag.getCompound("Settings"));
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider provider) {
        super.saveAdditional(tag, provider);
        tag.putUUID("DeviceId", id);
        tag.putString("Name", name);
        tag.putString("StageId", stageId);
        tag.put("Settings", settings.tag(kind));
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel server) Stages.of(server).loaded(this);
    }

    @Override
    public void onChunkUnloaded() {
        detach();
        super.onChunkUnloaded();
    }

    @Override
    public void setRemoved() {
        detach();
        super.setRemoved();
    }

    private void detach() {
        if (level instanceof ServerLevel server) Stages.detach(server, this);
    }
}
