package dev.cloudfl4re.monokit.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

public final class ServerSettings {
    private static final String SECRET_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final int SECRET_LENGTH = 8;
    private static final SecureRandom RANDOM = new SecureRandom();
    private final Path file;
    private final Path secretFile;
    public ServerSettings(JavaPlugin plugin) {
        plugin.saveDefaultConfig();
        Path folder = plugin.getDataFolder().toPath();
        file = folder.resolve("config.yml");
        secretFile = folder.resolve("data").resolve("console-key.txt");
    }
    public Snapshot read() throws IOException {
        var yaml = new YamlConfiguration();
        try { yaml.load(file.toFile()); }
        catch (org.bukkit.configuration.InvalidConfigurationException exception) { throw new IOException(exception); }
        String bind = yaml.getString("websocket.bind", "0.0.0.0");
        String endpoint = yaml.getString("websocket.public-url", "ws://127.0.0.1:2500/ws");
        var uri = java.net.URI.create(endpoint);
        if (!("ws".equals(uri.getScheme()) || "wss".equals(uri.getScheme())) || uri.getHost() == null || !"/ws".equals(uri.getPath())) throw new IOException("websocket.public-url");
        String secret = resolveSecret(yaml.getString("websocket.secret", ""), secretFile);
        boolean udpEnabled = yaml.getBoolean("udp.enabled", true);
        String publicHost = yaml.getString("udp.public-host", "");
        if (publicHost == null) publicHost = "";
        int udpPort = udpEnabled ? bounded(yaml, "udp.port", 2300, 1024, 65535) : bounded(yaml, "udp.port", 0, 0, 65535);
        int publicPort = udpEnabled ? bounded(yaml, "udp.public-port", 2300, 1, 65535) : bounded(yaml, "udp.public-port", 0, 0, 65535);
        return new Snapshot(bind, bounded(yaml, "websocket.port", 2500, 1024, 65535), endpoint,
                udpEnabled, yaml.getString("udp.bind", "0.0.0.0"), udpPort,
                publicHost.trim(), publicPort,
                bounded(yaml, "fixtures.view-range", 128, 16, 256), bounded(yaml, "fixtures.limit", 4096, 256, 4096),
                secret);
    }
    public static String resolveSecret(String configured, Path secretFile) throws IOException {
        if (configured != null && !configured.trim().isEmpty()) {
            String trimmed = configured.trim();
            if (trimmed.length() > 64) throw new IOException("websocket.secret");
            for (int i = 0; i < trimmed.length(); i++) {
                char c = trimmed.charAt(i);
                if (Character.isWhitespace(c) || Character.isISOControl(c)) throw new IOException("websocket.secret");
            }
            return trimmed;
        }
        if (secretFile != null && Files.exists(secretFile)) {
            String existing = Files.readString(secretFile, StandardCharsets.UTF_8).trim();
            if (!existing.isEmpty() && existing.length() <= 64) return existing;
        }
        var chars = new char[SECRET_LENGTH];
        for (int i = 0; i < SECRET_LENGTH; i++) {
            chars[i] = SECRET_ALPHABET.charAt(RANDOM.nextInt(SECRET_ALPHABET.length()));
        }
        String generated = new String(chars);
        if (secretFile != null) {
            Path parent = secretFile.getParent();
            if (parent != null) Files.createDirectories(parent);
            Path pending = secretFile.resolveSibling(secretFile.getFileName() + ".pending");
            Files.writeString(pending, generated + System.lineSeparator(), StandardCharsets.UTF_8);
            try {
                Files.move(pending, secretFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(pending, secretFile, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        return generated;
    }
    public Snapshot reload() throws IOException { return read(); }
    private int bounded(YamlConfiguration yaml, String key, int value, int min, int max) throws IOException {
        int result = yaml.getInt(key, value);
        if (result < min || result > max) throw new IOException(key);
        return result;
    }
    public record Snapshot(String webBind, int webPort, String wsEndpoint, boolean udpEnabled, String udpBind, int udpPort,
                           String advertisedHost, int advertisedPort, int viewRange, int fixtureLimit,
                           String wsSecret) {
        public Snapshot(String webBind, int webPort, String wsEndpoint, String udpBind, int udpPort,
                        String advertisedHost, int advertisedPort, int viewRange, int fixtureLimit,
                        String wsSecret) {
            this(webBind, webPort, wsEndpoint, true, udpBind, udpPort, advertisedHost, advertisedPort, viewRange, fixtureLimit, wsSecret);
        }

        public Snapshot(String webBind, int webPort, String wsEndpoint, String udpBind, int udpPort,
                        String advertisedHost, int advertisedPort, int viewRange, int fixtureLimit) {
            this(webBind, webPort, wsEndpoint, true, udpBind, udpPort, advertisedHost, advertisedPort, viewRange, fixtureLimit, "");
        }
    }
}
