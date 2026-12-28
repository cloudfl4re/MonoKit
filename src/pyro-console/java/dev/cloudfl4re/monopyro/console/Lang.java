package dev.cloudfl4re.monopyro.console;

import dev.cloudfl4re.monopyro.api.DeviceKind;
import net.minecraft.client.resources.language.I18n;

final class Lang {
    static String device(DeviceKind kind) {
        return t(kind.name().toLowerCase(java.util.Locale.ROOT));
    }

    static String t(String key, Object... args) {
        return I18n.get("monopyro_console." + key, args);
    }

    static String cut(String text, int limit) {
        return text.length() > limit ? text.substring(0, limit - 1) + "…" : text;
    }

    private Lang() {}
}
