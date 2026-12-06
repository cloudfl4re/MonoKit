package dev.cloudfl4re.monokit.lib;

import com.google.gson.Gson;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;

public final class DependencyLoader extends URLClassLoader {
    private static final String IMPLEMENTATIONS = DependencyLoader.class.getPackageName() + ".impl.";

    private DependencyLoader(URL[] urls) {
        super(urls, DependencyLoader.class.getClassLoader());
    }

    public static DependencyLoader open(Path directory) throws IOException {
        Files.createDirectories(directory);
        Artifact[] artifacts;
        try (var stream = DependencyLoader.class.getResourceAsStream("/monokit-libraries.json")) {
            if (stream == null) throw new IOException("monokit-libraries.json");
            artifacts = new Gson().fromJson(new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8), Artifact[].class);
        }
        var urls = new ArrayList<URL>();
        for (Artifact artifact : artifacts) {
            Path jar = directory.resolve(artifact.file());
            Path partial = jar.resolveSibling(jar.getFileName() + ".part");
            try (var input = DependencyLoader.class.getResourceAsStream("/" + artifact.path())) {
                if (input == null) throw new IOException(artifact.path());
                Files.copy(input, partial, StandardCopyOption.REPLACE_EXISTING);
                if (!Files.exists(jar) || Files.mismatch(partial, jar) != -1) Files.move(partial, jar, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(partial);
            }
            urls.add(jar.toUri().toURL());
        }
        return new DependencyLoader(urls.toArray(URL[]::new));
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            if (!name.startsWith(IMPLEMENTATIONS)) return super.loadClass(name, resolve);
            Class<?> loaded = findLoadedClass(name);
            if (loaded == null) {
                try (var stream = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                    if (stream == null) throw new ClassNotFoundException(name);
                    byte[] bytes = stream.readAllBytes();
                    loaded = defineClass(name, bytes, 0, bytes.length);
                } catch (IOException exception) {
                    throw new ClassNotFoundException(name, exception);
                }
            }
            if (resolve) resolveClass(loaded);
            return loaded;
        }
    }

    public Gateway gateway() throws ReflectiveOperationException {
        return (Gateway) loadClass(IMPLEMENTATIONS + "HttpGateway").getConstructor().newInstance();
    }

    public TextFormatter formatter() throws ReflectiveOperationException {
        return (TextFormatter) loadClass(IMPLEMENTATIONS + "MiniMessageFormatter").getConstructor().newInstance();
    }

    private record Artifact(String file, String path) {}
}
