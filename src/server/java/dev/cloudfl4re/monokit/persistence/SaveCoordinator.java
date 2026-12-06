package dev.cloudfl4re.monokit.persistence;

import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public final class SaveCoordinator implements AutoCloseable {
    private final ShowStorage storage;
    private final Consumer<String> failure;
    private final AtomicReference<String> pending = new AtomicReference<>();
    private final java.util.concurrent.ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("MonoKit-save").factory());

    public SaveCoordinator(ShowStorage storage, Consumer<String> failure) {
        this.storage = storage;
        this.failure = failure;
        worker.scheduleWithFixedDelay(this::flush, 1, 1, TimeUnit.SECONDS);
    }

    public void submit(String snapshot) { pending.set(snapshot); }

    private void flush() {
        String snapshot = pending.getAndSet(null);
        if (snapshot == null) return;
        try { storage.save(snapshot); }
        catch (java.io.IOException exception) { failure.accept(exception.getMessage()); }
    }

    @Override
    public void close() {
        worker.execute(this::flush);
        worker.shutdown();
        try {
            if (!worker.awaitTermination(10, TimeUnit.SECONDS)) worker.shutdownNow();
        } catch (InterruptedException exception) {
            worker.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
