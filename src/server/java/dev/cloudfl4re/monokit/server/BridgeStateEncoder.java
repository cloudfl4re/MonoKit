package dev.cloudfl4re.monokit.server;

import com.google.gson.JsonObject;
import dev.cloudfl4re.monokit.network.RenderUpdate;
import dev.cloudfl4re.monokit.network.UdpCodec;
import java.util.Base64;
import java.util.List;

final class BridgeStateEncoder {
    private BridgeStateEncoder() {}

    static JsonObject encodeStates(List<RenderUpdate> batch, long serverTime) {
        var message = new JsonObject();
        message.addProperty("type", "states");
        message.addProperty("time", serverTime);
        message.addProperty("data", Base64.getEncoder().encodeToString(UdpCodec.statesExt(batch)));
        return message;
    }

    static JsonObject encodeClock(long serverTime, long echoClientTime) {
        var message = new JsonObject();
        message.addProperty("type", "clock");
        message.addProperty("time", serverTime);
        if (echoClientTime > 0) {
            message.addProperty("echo", echoClientTime);
        }
        return message;
    }
}
