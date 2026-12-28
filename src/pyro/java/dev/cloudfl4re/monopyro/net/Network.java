package dev.cloudfl4re.monopyro.net;

import dev.cloudfl4re.monopyro.server.Stages;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class Network {
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("6");
        registrar.playToClient(CueBatch.TYPE, CueBatch.CODEC, (batch, context) -> ClientChannels.receive(batch));
        registrar.playBidirectional(ConsolePacket.TYPE, ConsolePacket.CODEC, (packet, context) -> {
            if (packet.data() == null) return;
            if (context.player() instanceof ServerPlayer player) {
                if (player.serverLevel().dimension().location().equals(packet.dimension())) {
                    Stages.of(player.serverLevel()).desks().handle(player, packet.data());
                }
            } else {
                ClientChannels.receive(packet);
            }
        });
    }

    private Network() {}
}
