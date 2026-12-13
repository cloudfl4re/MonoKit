package dev.cloudfl4re.monokit.network;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

public final class PluginWire {
    public static final String CHANNEL = "monokit:bridge";
    public static final String SYNC_CHANNEL = "monokit:sync";
    public static final byte SYNC_SESSION = 0;
    public static final byte SYNC_DIRECTORY = 1;
    public static final byte SYNC_BRIDGE_FALLBACK = 2;
    public static final byte SYNC_BRIDGE_FALLBACK_DIRECTORY = 3;
    private PluginWire() {}

    public static byte[] encode(String json) {
        byte[] text = json.getBytes(StandardCharsets.UTF_8);
        if (text.length > 30000) throw new IllegalArgumentException("payload size");
        var bytes = new ByteArrayOutputStream(text.length + 3);
        int length = text.length;
        while ((length & -128) != 0) { bytes.write(length & 127 | 128); length >>>= 7; }
        bytes.write(length);
        bytes.writeBytes(text);
        return bytes.toByteArray();
    }
}
