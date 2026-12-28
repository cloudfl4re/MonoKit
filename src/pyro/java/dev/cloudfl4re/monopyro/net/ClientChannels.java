package dev.cloudfl4re.monopyro.net;

import java.util.function.Consumer;

public final class ClientChannels {
    private static Consumer<CueBatch> cues;
    private static Consumer<ConsolePacket> console;

    public static void registerEffects(Consumer<CueBatch> listener) { cues = listener; }
    public static void registerConsole(Consumer<ConsolePacket> listener) { console = listener; }
    static void receive(CueBatch batch) {
        if (cues != null) cues.accept(batch);
    }
    static void receive(ConsolePacket packet) {
        if (console != null) console.accept(packet);
    }

    private ClientChannels() {}
}
