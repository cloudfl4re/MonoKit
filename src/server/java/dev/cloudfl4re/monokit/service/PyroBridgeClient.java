package dev.cloudfl4re.monokit.service;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.logging.Logger;
import org.bukkit.Bukkit;

public final class PyroBridgeClient implements AutoCloseable {
    private static final String TARGET_CLASS = String.join(".", "dev", "cloudfl4re", "monopyro", "bridge", "MonoPyroBridge");
    private final Logger logger;
    private final Set<String> liveSessions = new HashSet<>();
    private volatile Map<Endpoint, Method> methods = Map.of();
    private Function<Object[], Object[]> stageMutator;
    private long retryAt;
    private boolean disabled;
    private List<List<Object>> lastFingerprint;

    public PyroBridgeClient(Logger logger) {
        this.logger = logger;
        resolve();
        retryAt = System.nanoTime();
    }

    private static Class<?> resolveBridgeClass() {
        try {
            return Class.forName(TARGET_CLASS);
        } catch (ClassNotFoundException | LinkageError | SecurityException ignored) {
        }
        try {
            if (Bukkit.getServer() != null) {
                return Bukkit.getServer().getClass().getClassLoader().loadClass(TARGET_CLASS);
            }
        } catch (ClassNotFoundException | LinkageError | SecurityException ignored) {
        }
        try {
            ClassLoader cl = Thread.currentThread().getContextClassLoader();
            if (cl != null) return cl.loadClass(TARGET_CLASS);
        } catch (ClassNotFoundException | LinkageError | SecurityException ignored) {
        }
        return null;
    }

    private void resolve() {
        Class<?> bridge = resolveBridgeClass();
        if (bridge == null) return;
        var bound = new EnumMap<Endpoint, Method>(Endpoint.class);
        try {
            for (var endpoint : Endpoint.values()) {
                Method method = bridge.getMethod(endpoint.name(), endpoint.parameters);
                if (!Modifier.isStatic(method.getModifiers()) || method.getReturnType() != endpoint.result) {
                    throw new NoSuchMethodException(endpoint.name());
                }
                bound.put(endpoint, method);
            }
        } catch (ReflectiveOperationException | LinkageError | SecurityException failure) {
            disabled = true;
            if (logger != null) logger.warning("MonoPyroBridge: " + failure.getMessage());
            return;
        }
        methods = Map.copyOf(bound);
        if (stageMutator != null) invoke(Endpoint.registerStageMutator, null, stageMutator);
    }

    public boolean available() {
        if (methods.isEmpty() && !disabled && System.nanoTime() - retryAt >= 0) {
            retryAt = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            resolve();
        }
        return !methods.isEmpty();
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(Endpoint endpoint, T unavailable, Object... args) {
        Method method = methods.get(endpoint);
        if (method == null) return unavailable;
        try {
            return (T) method.invoke(null, args);
        } catch (ReflectiveOperationException | LinkageError failure) {
            return unavailable;
        }
    }

    private String command(Endpoint endpoint, Object... args) {
        return invoke(endpoint, "pyro_unavailable", args);
    }

    public void syncStages(List<Object[]> stages) {
        var fingerprint = stages.stream().map(row -> List.copyOf(Arrays.asList(row))).toList();
        if (fingerprint.equals(lastFingerprint)) return;
        if (invoke(Endpoint.syncStages, Boolean.FALSE, stages) == null) lastFingerprint = fingerprint;
    }

    public void onStageDeleted(String stageId) {
        invoke(Endpoint.onStageDeleted, null, stageId);
    }

    public void registerStageMutator(Function<Object[], Object[]> mutator) {
        stageMutator = mutator;
        invoke(Endpoint.registerStageMutator, null, mutator);
    }

    public List<Map<String, Object>> snapshotDevices() {
        return invoke(Endpoint.snapshotDevices, List.of());
    }

    public Map<String, Map<String, Map<String, Object>>> snapshotChannels() {
        return invoke(Endpoint.snapshotChannels, Map.of());
    }

    public Set<String> deviceIdsInStage(String stageId) {
        return invoke(Endpoint.deviceIdsInStage, Set.of(), stageId);
    }

    public int countDevicesInStage(String stageId) {
        return invoke(Endpoint.countDevicesInStage, 0, stageId);
    }

    public String patchDevices(String stageId, List<String> ids, Map<String, String> patch) {
        PyroPatch.validate(patch);
        return command(Endpoint.patchDevices, stageId, ids, patch);
    }

    public String fireDevices(String stageId, List<String> ids, Map<String, String> tempPatch) {
        PyroPatch.validate(tempPatch);
        return command(Endpoint.fireDevices, stageId, ids, tempPatch);
    }

    public String setLiveHold(String sessionId, String stageId, List<String> ids, boolean active, Map<String, String> tempPatch) {
        PyroPatch.validate(tempPatch);
        if (active) liveSessions.add(sessionId);
        return command(Endpoint.setLiveHold, sessionId, stageId, ids, active, tempPatch);
    }

    public void clearLiveSession(String sessionId) {
        liveSessions.remove(sessionId);
        invoke(Endpoint.clearLiveSession, null, sessionId);
    }

    public void clearDisconnectedSessions(Predicate<String> connected) {
        if (liveSessions.isEmpty()) return;
        liveSessions.removeIf(session -> {
            if (connected.test(session)) return false;
            invoke(Endpoint.clearLiveSession, null, session);
            return true;
        });
    }

    public String performChannel(String stageId, String kind, String op, String mode, boolean enabled) {
        return command(Endpoint.performChannel, stageId, kind, op, mode, enabled);
    }

    public String setTiming(String stageId, String kind, String op, int value) {
        return command(Endpoint.setTiming, stageId, kind, op, value);
    }

    public String renameDevice(String stageId, String id, String name) {
        return command(Endpoint.renameDevice, stageId, id, name);
    }

    public String setGroup(String stageId, List<String> ids, String group) {
        return command(Endpoint.setGroup, stageId, ids, group);
    }

    public String giveBinder(String stageId, String stageName, String playerName) {
        return command(Endpoint.giveBinder, stageId, stageName, playerName);
    }

    public void showFire(String stageId, List<String> ids, Map<String, String> patch) {
        PyroPatch.validate(patch);
        invoke(Endpoint.showFire, null, stageId, ids, patch);
    }

    public void showHolds(String stageId, Map<String, Map<String, String>> activeHolds) {
        activeHolds.values().forEach(PyroPatch::validate);
        invoke(Endpoint.showHolds, null, stageId, activeHolds);
    }

    public void showClear(String stageId) {
        invoke(Endpoint.showClear, null, stageId);
    }

    @Override public void close() {
        disabled = true;
        registerStageMutator(null);
        for (String session : Set.copyOf(liveSessions)) clearLiveSession(session);
        lastFingerprint = null;
        methods = Map.of();
    }

    private enum Endpoint {
        syncStages(void.class, List.class),
        onStageDeleted(void.class, String.class),
        registerStageMutator(void.class, Function.class),
        snapshotDevices(List.class),
        snapshotChannels(Map.class),
        deviceIdsInStage(Set.class, String.class),
        countDevicesInStage(int.class, String.class),
        patchDevices(String.class, String.class, List.class, Map.class),
        fireDevices(String.class, String.class, List.class, Map.class),
        setLiveHold(String.class, String.class, String.class, List.class, boolean.class, Map.class),
        clearLiveSession(void.class, String.class),
        performChannel(String.class, String.class, String.class, String.class, String.class, boolean.class),
        setTiming(String.class, String.class, String.class, String.class, int.class),
        renameDevice(String.class, String.class, String.class, String.class),
        setGroup(String.class, String.class, List.class, String.class),
        giveBinder(String.class, String.class, String.class, String.class),
        showFire(void.class, String.class, List.class, Map.class),
        showHolds(void.class, String.class, Map.class),
        showClear(void.class, String.class);

        private final Class<?> result;
        private final Class<?>[] parameters;

        Endpoint(Class<?> result, Class<?>... parameters) {
            this.result = result;
            this.parameters = parameters;
        }
    }
}
