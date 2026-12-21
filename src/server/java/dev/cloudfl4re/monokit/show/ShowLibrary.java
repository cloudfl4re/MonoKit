package dev.cloudfl4re.monokit.show;

import com.google.gson.JsonObject;
import dev.cloudfl4re.monokit.persistence.StageShowCodec;
import dev.cloudfl4re.monokit.persistence.StageShowStorage;
import dev.cloudfl4re.monokit.util.TaskScheduler;
import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class ShowLibrary implements AutoCloseable {
    private final TaskScheduler scheduler;
    private final StageShowStorage storage;
    private final Predicate<String> stageExists;
    private final ShowUploads uploads = new ShowUploads();
    private final Map<StageShow.Key, StageShow> shows = new LinkedHashMap<>();
    private volatile Runnable completion;
    private volatile boolean closed;
    private boolean loading;
    private StageShow.Key pending;

    public ShowLibrary(TaskScheduler scheduler, StageShowStorage storage, Predicate<String> stageExists) {
        this.scheduler = scheduler;
        this.storage = storage;
        this.stageExists = stageExists;
    }

    public void load(Set<String> stages, Consumer<String> warning) {
        loading = true;
        scheduler.async(() -> {
            try {
                var loaded = storage.load(stages, warning);
                complete(() -> {
                    for (var show : loaded) {
                        if (stageExists.test(show.key().stageId())) shows.put(show.key(), show);
                    }
                    loading = false;
                });
            } catch (IOException | RuntimeException ex) {
                warning.accept(ex.getMessage());
                complete(() -> loading = false);
            }
        });
    }

    public Collection<StageShow> all() { return List.copyOf(shows.values()); }

    public StageShow require(StageShow.Key key) {
        if (loading || key.equals(pending)) throw new IllegalArgumentException("show_busy");
        var show = shows.get(key);
        if (show == null) throw new IllegalArgumentException("not_found");
        return show;
    }

    public void upload(String session, StageShow.Key key, JsonObject data,
                       Supplier<StageTargets> targets, Consumer<String> reply) {
        if (loading || pending != null) throw new IllegalArgumentException("show_busy");
        if (!shows.containsKey(key) && shows.size() >= StageShowStorage.LIMIT) throw new IllegalArgumentException("show_limit");
        var bytes = uploads.append(session, key, data);
        if (bytes == null) {
            reply.accept(null);
            return;
        }
        var stage = targets.get();
        long budget = StageShowCodec.MAX_WEIGHT - shows.values().stream()
                .filter(show -> !show.key().equals(key)).mapToLong(StageShow::weight).sum();
        pending = key;
        scheduler.async(() -> {
            try {
                var show = storage.save(key, bytes, budget, stage::validate);
                finish(reply, null, () -> shows.put(key, show));
            } catch (IOException | RuntimeException ex) {
                String error = ex.getMessage();
                if (!"show_limit".equals(error) && !"show_targets".equals(error)
                        && !"direction_locked".equals(error) && !"parameter".equals(error)) error = "show_upload_failed";
                finish(reply, error, null);
            }
        });
    }

    public void delete(StageShow.Key key, Consumer<String> reply) {
        if (pending != null) throw new IllegalArgumentException("show_busy");
        require(key);
        pending = key;
        scheduler.async(() -> {
            try {
                storage.delete(key);
                finish(reply, null, () -> shows.remove(key));
            } catch (IOException | RuntimeException ex) {
                finish(reply, "show_delete_failed", null);
            }
        });
    }

    private void finish(Consumer<String> reply, String error, Runnable update) {
        complete(() -> {
            String stageId = pending.stageId();
            pending = null;
            if (!stageExists.test(stageId)) {
                reply.accept("stage_not_found");
                return;
            }
            if (update != null) update.run();
            reply.accept(error);
        });
    }

    private void complete(Runnable task) {
        completion = task;
        if (closed) completion = null;
    }

    public void tick(long now) {
        var task = completion;
        if (task != null) {
            completion = null;
            task.run();
        }
        uploads.expire(now);
    }

    public void disconnect(String session) { uploads.disconnect(session); }

    public void removeStage(String stageId) {
        uploads.removeStage(stageId);
        shows.keySet().removeIf(key -> key.stageId().equals(stageId));
    }

    @Override public void close() {
        closed = true;
        storage.close();
        completion = null;
        uploads.clear();
        shows.clear();
    }

    public record StageTargets(Set<UUID> fixtures, Set<UUID> scenes, Set<UUID> pyroDevices) {
        public StageTargets(Set<UUID> fixtures, Set<UUID> scenes) {
            this(fixtures, scenes, Set.of());
        }

        void validate(StageShow show) {
            if (!fixtures.containsAll(show.tracks().keySet()) || !pyroDevices.containsAll(show.pyroDevices())
                    || show.scenes().stream().anyMatch(cue -> !scenes.contains(cue.id()))) {
                throw new IllegalArgumentException("show_targets");
            }
        }
    }
}
