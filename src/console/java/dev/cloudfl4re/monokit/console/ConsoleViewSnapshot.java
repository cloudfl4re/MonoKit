package dev.cloudfl4re.monokit.console;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.Map;

public final class ConsoleViewSnapshot {
    private static final Map<String, JsonElement> DEFAULTS = Map.of(
            "stages", new JsonArray(), "fixtures", new JsonArray(), "scenes", new JsonArray(), "shows", new JsonArray(),
            "players", new JsonArray(), "clients", new JsonArray(), "stageControllers", new JsonObject());

    private final long version;
    private final String raw;
    private final int protocolVersion;
    private final Map<String, Section> sections;

    private ConsoleViewSnapshot(long version, String raw, int protocolVersion, Map<String, Section> sections) {
        this.version = version;
        this.raw = raw;
        this.protocolVersion = protocolVersion;
        this.sections = Map.copyOf(sections);
    }

    static ConsoleViewSnapshot from(ConsoleViewSnapshot previous, String raw, JsonObject snapshot) {
        long version = previous == null ? 1 : previous.version + 1;
        var protocol = snapshot.get("version");
        int protocolVersion = protocol != null && protocol.isJsonPrimitive() && protocol.getAsJsonPrimitive().isNumber()
                ? protocol.getAsInt() : 1;
        var sections = new HashMap<String, Section>();
        for (var entry : DEFAULTS.entrySet()) {
            String name = entry.getKey();
            JsonElement fallback = entry.getValue();
            JsonElement value = snapshot.get(name);
            if (value == null || !fallback.getClass().isInstance(value)) value = fallback;
            Section old = previous == null ? null : previous.sections.get(name);
            sections.put(name, old != null && old.contents.equals(value) ? old : new Section(version, value));
        }
        return new ConsoleViewSnapshot(version, raw, protocolVersion, sections);
    }

    public long version() { return version; }
    public int protocolVersion() { return protocolVersion; }
    public long sectionVersion(String name) { return sections.get(name).version; }
    JsonElement section(String name) { return sections.get(name).contents; }
    String raw() { return raw; }

    private record Section(long version, JsonElement contents) {}
}
