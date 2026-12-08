package dev.cloudfl4re.monokit.console.region;

import dev.cloudfl4re.monokit.console.ConsoleHost;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;

public final class MkcAppDirResolver {
    private MkcAppDirResolver() {}

    public static ResolvedDir resolve() {
        String override = ConsoleHost.exportDirOverride();
        if (override != null && !override.isBlank()) {
            return new ResolvedDir(Path.of(override.trim()), "override");
        }
        Path pointer = pointerFile();
        if (pointer != null && Files.isRegularFile(pointer)) {
            try {
                String raw = Files.readString(pointer, StandardCharsets.UTF_8).trim();
                if (!raw.isEmpty()) {
                    Path appDir = Path.of(raw);
                    if (Files.isDirectory(appDir)) {
                        return new ResolvedDir(appDir.resolve("scenes"), "desktop_app");
                    }
                }
            } catch (Exception ignored) {
            }
        }
        Path fallback = Minecraft.getInstance().gameDirectory.toPath().resolve("monokit-scenes");
        return new ResolvedDir(fallback, "fallback");
    }

    private static Path pointerFile() {
        String appData = System.getenv("APPDATA");
        if (appData != null && !appData.isBlank()) {
            return Path.of(appData).resolve("MonoKitConsole").resolve("app-dir.txt");
        }
        String home = System.getProperty("user.home", "");
        if (!home.isBlank()) {
            return Path.of(home).resolve(".monokit-console").resolve("app-dir.txt");
        }
        return null;
    }

    public record ResolvedDir(Path path, String source) {}
}
