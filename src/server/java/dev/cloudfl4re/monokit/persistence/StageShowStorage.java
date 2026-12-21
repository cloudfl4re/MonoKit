package dev.cloudfl4re.monokit.persistence;

import dev.cloudfl4re.monokit.show.StageShow;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

public final class StageShowStorage implements AutoCloseable {
    public static final int LIMIT = 128;
    private final Path directory;
    private final StageShowCodec codec = new StageShowCodec();

    public StageShowStorage(Path data) {
        directory = data.resolve("shows");
    }

    private Path file(StageShow.Key key) {
        var id = UUID.nameUUIDFromBytes(key.id().getBytes(StandardCharsets.UTF_8));
        return directory.resolve(key.stageId() + "-" + id + ".mkshow.gz");
    }

    public List<StageShow> load(Set<String> stages, Consumer<String> warning) throws IOException {
        var shows = new ArrayList<StageShow>();
        long budget = StageShowCodec.MAX_WEIGHT;
        Files.createDirectories(directory);
        try (var paths = Files.newDirectoryStream(directory, "*.mkshow.gz")) {
            for (var path : paths) {
                if (shows.size() == LIMIT || codec.closed()) break;
                String name = path.getFileName().toString();
                if (name.length() < 36 || !stages.contains(name.substring(0, 36))) continue;
                try {
                    if (Files.size(path) > StageShowCodec.MAX_BYTES) throw new IOException();
                    var show = codec.decode(Files.readAllBytes(path), budget);
                    if (!path.equals(file(show.key()))) throw new IOException();
                    budget -= show.weight();
                    shows.add(show);
                } catch (IOException | RuntimeException ex) {
                    if (!codec.closed()) warning.accept(name);
                }
            }
        }
        return List.copyOf(shows);
    }

    public StageShow save(StageShow.Key key, byte[] bytes, long budget, Consumer<StageShow> validate) throws IOException {
        var show = codec.decode(bytes, budget);
        if (!key.equals(show.key())) throw new IllegalArgumentException("invalid");
        validate.accept(show);
        var target = file(key);
        var pending = Files.createTempFile(directory, "upload-", ".pending");
        try {
            Files.write(pending, bytes);
            if (codec.closed()) throw new IOException();
            Files.move(pending, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(pending);
        }
        return show;
    }

    public void delete(StageShow.Key key) throws IOException {
        if (!codec.closed()) Files.deleteIfExists(file(key));
    }

    @Override public void close() { codec.close(); }
}
