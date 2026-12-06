package dev.cloudfl4re.monokit.network;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record ViewerSyncPayload(boolean directory) implements CustomPacketPayload {
    public static final Type<ViewerSyncPayload> TYPE = new Type<>(ResourceLocation.parse(PluginWire.SYNC_CHANNEL));

    @Override
    public Type<ViewerSyncPayload> type() {
        return TYPE;
    }
}
