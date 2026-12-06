package dev.cloudfl4re.monokit.config;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

public final class MessageCatalog {
    private final Path file;
    private final Map<String, String> defaults;
    private volatile Map<String, String> entries;

    public MessageCatalog(Path directory) throws IOException {
        Files.createDirectories(directory);
        file = directory.resolve("messages.json");
        try (var input = getClass().getResourceAsStream("/monokit-messages.json");
             var reader = new java.io.InputStreamReader(java.util.Objects.requireNonNull(input), StandardCharsets.UTF_8)) {
            defaults = new Gson().fromJson(reader, new TypeToken<Map<String, String>>() {}.getType());
        }
        if (!Files.exists(file)) {
            try (var input = getClass().getResourceAsStream("/monokit-messages.json")) {
                Files.copy(java.util.Objects.requireNonNull(input), file);
            }
        }
        reload();
    }

    public void reload() throws IOException {
        var value = new Gson().<Map<String, String>>fromJson(Files.readString(file, StandardCharsets.UTF_8),
                new TypeToken<Map<String, String>>() {}.getType());
        if (value == null) throw new IOException("messages.json");
        entries = Map.copyOf(value);
    }

    public String text(String key, Object... args) {
        String template = entries.getOrDefault(key, defaults.getOrDefault(key, key));
        try {
            return template.formatted(args);
        } catch (java.util.IllegalFormatException ignored) {
            return defaults.getOrDefault(key, key).formatted(args);
        }
    }
}
