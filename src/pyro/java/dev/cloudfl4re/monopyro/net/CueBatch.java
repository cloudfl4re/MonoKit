package dev.cloudfl4re.monopyro.net;

import dev.cloudfl4re.monopyro.MonoPyro;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record CueBatch(ResourceLocation dimension, long start, List<Shot> shots, boolean sustained) implements CustomPacketPayload {
    public static final int LIMIT = 128;
    public static final int MAX_JETS = 256;

    public CueBatch(ResourceLocation dimension, long start, List<Shot> shots) {
        this(dimension, start, shots, false);
    }
    public static final Type<CueBatch> TYPE = new Type<>(MonoPyro.id("cue"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CueBatch> CODEC = StreamCodec.ofMember(CueBatch::write, CueBatch::read);

    private void write(RegistryFriendlyByteBuf buf) {
        buf.writeResourceLocation(dimension);
        buf.writeLong(start);
        buf.writeBoolean(sustained);
        buf.writeVarInt(shots.size());
        for (Shot shot : shots) shot.write(buf);
    }

    private static CueBatch read(RegistryFriendlyByteBuf buf) {
        ResourceLocation dimension = buf.readResourceLocation();
        long start = buf.readLong();
        boolean sustained = buf.readBoolean();
        int count = buf.readVarInt();
        if (count < 0 || count > (sustained ? MAX_JETS : LIMIT)) throw new IllegalArgumentException();
        List<Shot> shots = new ArrayList<>(count);
        for (int i = 0; i < count; i++) shots.add(Shot.read(buf));
        return new CueBatch(dimension, start, shots, sustained);
    }

    @Override
    public Type<CueBatch> type() { return TYPE; }
}
