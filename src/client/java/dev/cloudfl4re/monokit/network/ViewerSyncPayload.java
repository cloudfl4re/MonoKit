package dev.cloudfl4re.monokit.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record ViewerSyncPayload(byte mode, long clientTime) implements CustomPacketPayload {
    public static final Type<ViewerSyncPayload> TYPE = new Type<>(ResourceLocation.parse(PluginWire.SYNC_CHANNEL));
    public static final StreamCodec<RegistryFriendlyByteBuf, ViewerSyncPayload> CODEC = new StreamCodec<>() {
        @Override
        public ViewerSyncPayload decode(RegistryFriendlyByteBuf buffer) {
            byte mode = buffer.readByte();
            long time = (mode == PluginWire.SYNC_BRIDGE_FALLBACK || mode == PluginWire.SYNC_BRIDGE_FALLBACK_DIRECTORY)
                    && buffer.readableBytes() >= 8 ? buffer.readLong() : 0L;
            return new ViewerSyncPayload(mode, time);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buffer, ViewerSyncPayload value) {
            buffer.writeByte(value.mode());
            if (value.mode() == PluginWire.SYNC_BRIDGE_FALLBACK
                    || value.mode() == PluginWire.SYNC_BRIDGE_FALLBACK_DIRECTORY) {
                buffer.writeLong(value.clientTime());
            }
        }
    };

    public static ViewerSyncPayload sync(boolean directory) {
        return new ViewerSyncPayload(directory ? PluginWire.SYNC_DIRECTORY : PluginWire.SYNC_SESSION, 0L);
    }

    public static ViewerSyncPayload bridgeFallback(boolean directory, long clientTime) {
        return new ViewerSyncPayload(
                directory ? PluginWire.SYNC_BRIDGE_FALLBACK_DIRECTORY : PluginWire.SYNC_BRIDGE_FALLBACK,
                clientTime);
    }

    @Override
    public Type<ViewerSyncPayload> type() {
        return TYPE;
    }
}
