package dev.cloudfl4re.monokit.persistence;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public final class ConsoleStorage implements AutoCloseable {
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final Path file;
    private final Consumer<String> failure;
    private final AtomicReference<JsonObject> pending = new AtomicReference<>();
    private final ScheduledExecutorService worker;

    public ConsoleStorage(Path directory) throws IOException {
        this(directory, ignored -> {});
    }

    public ConsoleStorage(Path directory, Consumer<String> failure) throws IOException {
        Files.createDirectories(directory);
        this.file = directory.resolve("consoles.json");
        this.failure = failure == null ? ignored -> {} : failure;
        this.worker = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().daemon().name("MonoKit-console-save").factory());
        this.worker.scheduleWithFixedDelay(this::flush, 1, 1, TimeUnit.SECONDS);
    }

    public JsonObject load() throws IOException {
        if (!Files.exists(file)) return null;
        String raw = Files.readString(file, StandardCharsets.UTF_8);
        if (raw == null || raw.isBlank()) return null;
        var parsed = JsonParser.parseString(raw);
        return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
    }

    public void submit(JsonObject document) {
        if (document != null) pending.set(document);
    }

    private void flush() {
        JsonObject document = pending.getAndSet(null);
        if (document == null) return;
        try {
            save(document);
        } catch (IOException exception) {
            failure.accept(exception.getMessage());
        }
    }

    public synchronized void save(JsonObject document) throws IOException {
        Path pending = file.resolveSibling("consoles.json.pending");
        Files.writeString(pending, gson.toJson(document), StandardCharsets.UTF_8);
        try {
            Files.move(pending, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(pending, file, StandardCopyOption.REPLACE_EXISTING);
        }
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
