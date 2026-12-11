package dev.cloudfl4re.monokit.client;

import java.net.URI;
import java.nio.file.Path;
import java.util.regex.Pattern;

public final class IterationRpCompatibility {
    private static final Pattern PACK_NAME = Pattern.compile(
            "^IterationRP(?:[. _-]+Alpha)?[. _-]+0\\.8\\.26(?:[^0-9].*)?$", Pattern.CASE_INSENSITIVE);
    private static final String ENTITY_SHADER = "shaders/Lib/Programs/Gbuffers/Entities_VS.glsl";
    private static final String SETTINGS = "shaders/Lib/Settings.glsl";
    private static final Pattern PLAYER_ID_GUARD = Pattern.compile(
            "(?m)(?<condition>^\\h*#ifdef\\h+DISABLE_PLAYER_TAA_MOTION_BLUR\\h*\\R"
                    + "\\h*if\\(\\h*entityId\\h*!=\\h*)7003(?=\\h*\\))");
    private static final Pattern PLAYER_TAA_OPTION = Pattern.compile(
            "(?m)^(?<indent>\\h*)//\\h*(?=#define\\h+DISABLE_PLAYER_TAA_MOTION_BLUR\\b)");

    private IterationRpCompatibility() {}

    public static String patchShader(Path shaderFile, String source) {
        boolean entityShader = shaderFile.endsWith(ENTITY_SHADER);
        boolean settings = shaderFile.endsWith(SETTINGS);
        if ((!entityShader && !settings) || !isIterationRpPack(shaderFile)) {
            return source;
        }
        return entityShader
                ? PLAYER_ID_GUARD.matcher(source).replaceFirst("${condition}11003")
                : PLAYER_TAA_OPTION.matcher(source).replaceFirst("${indent}");
    }

    private static boolean isIterationRpPack(Path shaderFile) {
        URI location = shaderFile.toUri();
        if ("jar".equals(location.getScheme())) {
            String archive = location.getSchemeSpecificPart();
            int separator = archive.lastIndexOf("!/");
            if (separator < 0) return false;
            String name = archive.substring(archive.lastIndexOf('/', separator - 1) + 1, separator);
            return PACK_NAME.matcher(name).matches();
        }
        for (Path parent = shaderFile.getParent(); parent != null; parent = parent.getParent()) {
            if (parent.endsWith("shaders")) {
                Path pack = parent.getParent();
                return pack != null && pack.getFileName() != null
                        && PACK_NAME.matcher(pack.getFileName().toString()).matches();
            }
        }
        return false;
    }
}
