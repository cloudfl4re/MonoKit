package dev.cloudfl4re.monokit.network;

import dev.cloudfl4re.monokit.client.ClientBridge;
import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class NetworkRegistration {
    private NetworkRegistration(){}
    public static void register(RegisterPayloadHandlersEvent event){
        event.registrar("3").optional().playToClient(BridgePayload.TYPE,BridgePayload.CODEC,(payload,context) -> ClientBridge.accept(payload.json()));
        event.registrar("youer:neomessaging").optional().playToServer(ViewerSyncPayload.TYPE,
                ByteBufCodecs.BOOL.map(ViewerSyncPayload::new, ViewerSyncPayload::directory), (payload, context) -> {});
    }
}
