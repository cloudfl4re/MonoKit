package dev.cloudfl4re.monokit.service;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Bukkit;

public final class VoiceBridgeClient {
    private static final String TARGET_CLASS = String.join(".", "dev", "cloudfl4re", "monokit", "voice", "VoiceBridge");
    private final Method updateMethod;
    private final Method clearMethod;
    private int lastFingerprint = Integer.MIN_VALUE;

    public VoiceBridgeClient(Logger logger) {
        Method update = null;
        Method clear = null;
        Class<?> bridge = resolveBridgeClass();
        if (bridge != null) {
            try {
                update = bridge.getMethod("update", Map.class, Map.class);
                clear = bridge.getMethod("clear");
            } catch (Throwable t) {
                if (logger != null) {
                    logger.warning("MonoKit voice bridge init failed: " + t.getMessage());
                }
            }
        }
        this.updateMethod = update;
        this.clearMethod = clear;
    }

    private static Class<?> resolveBridgeClass() {
        try {
            return Class.forName(TARGET_CLASS);
        } catch (Throwable ignored) {
        }
        try {
            if (Bukkit.getServer() != null) {
                return Bukkit.getServer().getClass().getClassLoader().loadClass(TARGET_CLASS);
            }
        } catch (Throwable ignored) {
        }
        try {
            ClassLoader cl = Thread.currentThread().getContextClassLoader();
            if (cl != null) {
                return cl.loadClass(TARGET_CLASS);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public boolean available() {
        return updateMethod != null;
    }

    public void sync(Map<UUID, Object[]> sessions, Map<String, List<Object[]>> stageSpeakers, int fingerprint) {
        if (updateMethod == null) return;
        if (fingerprint == lastFingerprint) return;
        lastFingerprint = fingerprint;
        try {
            updateMethod.invoke(null, sessions, stageSpeakers);
        } catch (Throwable ignored) {
        }
    }

    public void clear() {
        lastFingerprint = Integer.MIN_VALUE;
        if (clearMethod == null) return;
        try {
            clearMethod.invoke(null);
        } catch (Throwable ignored) {
        }
    }
}
