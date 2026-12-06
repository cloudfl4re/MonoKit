package dev.cloudfl4re.monokit.persistence;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public final class ShowStorage {
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final Path file;

    public ShowStorage(Path directory) throws IOException {
        Files.createDirectories(directory);
        file = directory.resolve("show.json");
    }

    public ShowDocument load() throws IOException {
        if (!Files.exists(file)) return new ShowDocument();
        ShowDocument document = gson.fromJson(Files.readString(file, StandardCharsets.UTF_8), ShowDocument.class);
        if (document == null || document.version != 1 || document.fixtures == null || document.groups == null || document.scenes == null) {
            throw new IOException("show.json: version/format");
        }
        if (document.controllers == null) document.controllers = new java.util.LinkedHashMap<>();
        if (document.stages == null) document.stages = new java.util.ArrayList<>();
        if (document.stageControllers == null) document.stageControllers = new java.util.LinkedHashMap<>();
        return document;
    }

    public String encode(ShowDocument document) {
        return gson.toJson(document);
    }

    public void save(String snapshot) throws IOException {
        Path pending = file.resolveSibling("show.json.pending");
        Files.writeString(pending, snapshot, StandardCharsets.UTF_8);
        Files.move(pending, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
}
