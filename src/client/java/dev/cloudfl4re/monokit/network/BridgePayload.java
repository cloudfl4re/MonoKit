package dev.cloudfl4re.monokit.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record BridgePayload(String json) implements CustomPacketPayload {
    public static final Type<BridgePayload> TYPE=new Type<>(ResourceLocation.parse(PluginWire.CHANNEL));
    public static final StreamCodec<RegistryFriendlyByteBuf,BridgePayload> CODEC=new StreamCodec<>(){
        public BridgePayload decode(RegistryFriendlyByteBuf buffer){return new BridgePayload(buffer.readUtf(30000));}
        public void encode(RegistryFriendlyByteBuf buffer,BridgePayload value){buffer.writeUtf(value.json(),30000);}
    };
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
