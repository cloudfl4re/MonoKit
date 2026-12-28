package dev.cloudfl4re.monopyro.net;

import dev.cloudfl4re.monopyro.MonoPyro;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record ConsolePacket(ResourceLocation dimension, CompoundTag data) implements CustomPacketPayload {
    public static final Type<ConsolePacket> TYPE = new Type<>(MonoPyro.id("desk"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ConsolePacket> CODEC = StreamCodec.ofMember(
            ConsolePacket::write, buf -> new ConsolePacket(buf.readResourceLocation(), buf.readNbt()));

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeResourceLocation(dimension);
        buf.writeNbt(data);
    }

    @Override
    public Type<ConsolePacket> type() { return TYPE; }
}
