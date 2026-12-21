package dev.cloudfl4re.monokit.server;

import dev.cloudfl4re.monokit.config.ServerSettings;
import dev.cloudfl4re.monokit.lib.DependencyLoader;
import dev.cloudfl4re.monokit.lib.Gateway;
import dev.cloudfl4re.monokit.lib.TextFormatter;
import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class WebService implements AutoCloseable {
    private volatile String status = "starting";
    private volatile TextFormatter formatter;
    private DependencyLoader libraries;
    private volatile Gateway gateway;
    private boolean closed;

    public void start(Path directory, ServerSettings.Snapshot settings, Supplier<String> snapshot,
                      BiConsumer<String, Consumer<String>> commands, Supplier<String> authSecret, Consumer<String> failure) {
        Thread.ofPlatform().daemon().name("MonoKit-web-start").start(() -> {
            DependencyLoader loaded = null;
            Gateway created = null;
            try {
                loaded = DependencyLoader.open(directory);
                synchronized (this) {
                    if (closed) { loaded.close(); return; }
                    libraries = loaded;
                    formatter = loaded.formatter();
                    created = loaded.gateway();
                    gateway = created;
                }
                created.start(settings.webBind(), settings.webPort(), snapshot, commands, authSecret);
                synchronized (this) { if (!closed) status = "ready"; }
            } catch (Exception | LinkageError exception) {
                synchronized (this) {
                    if (!closed) { status = "failed"; failure.accept(exception.toString()); }
                }
                if (created != null) created.close();
                if (loaded != null) try { loaded.close(); } catch (java.io.IOException ignored) {}
            }
        });
    }

    public String status() { return status; }
    public boolean connected(String sessionId) {
        var current = gateway;
        return current != null && current.connected(sessionId);
    }
    public TextFormatter formatter() { return formatter; }

    @Override
    public synchronized void close() {
        closed = true;
        status = "stopped";
        formatter = null;
        if (gateway != null) gateway.close();
        if (libraries != null) try { libraries.close(); } catch (java.io.IOException ignored) {}
        gateway = null;
        libraries = null;
    }
}
