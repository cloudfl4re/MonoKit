package dev.cloudfl4re.monokit.lib;

public interface TextFormatter {
    String json(String message);
    String legacy(String message);
    String gradient(String text, String... colors);
}
