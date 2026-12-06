package dev.cloudfl4re.monokit.lib.impl;

import dev.cloudfl4re.monokit.lib.TextFormatter;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;

public final class MiniMessageFormatter implements TextFormatter {
    private final MiniMessage parser = MiniMessage.miniMessage();

    @Override
    public String legacy(String message) {
        return net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.builder().hexColors().useUnusualXRepeatedCharacterHexFormat().build().serialize(parser.deserialize(message));
    }

    @Override
    public String json(String message) {
        return GsonComponentSerializer.gson().serialize(parser.deserialize(message));
    }

    @Override
    public String gradient(String text, String... colors) {
        String[] palette = colors.length < 2 ? new String[]{"#dfbd70", "#eef0ed"} : colors;
        return "<gradient:" + String.join(":", palette) + ">" + parser.escapeTags(text) + "</gradient>";
    }
}
