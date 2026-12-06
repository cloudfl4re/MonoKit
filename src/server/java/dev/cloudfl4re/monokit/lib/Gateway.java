package dev.cloudfl4re.monokit.lib;

import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

public interface Gateway extends AutoCloseable {
    void start(String host, int port, Supplier<String> snapshot,
               BiConsumer<String, Consumer<String>> commands, Supplier<String> authSecret) throws Exception;
    void close();
}
