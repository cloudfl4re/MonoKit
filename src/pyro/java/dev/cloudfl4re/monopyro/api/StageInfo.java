package dev.cloudfl4re.monopyro.api;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

public record StageInfo(UUID id, String name, long createdAt) {
    public static final int LIMIT = 64;

    public StageInfo {
        Objects.requireNonNull(id);
        name = validateName(name);
    }

    public static String validateName(String name) {
        if (name == null || name.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException();
        String stripped = name.strip();
        if (stripped.isEmpty() || stripped.length() > 64) throw new IllegalArgumentException();
        return stripped;
    }

    public CompoundTag encode() {
        var tag = new CompoundTag();
        tag.putUUID("id", id);
        tag.putString("name", name);
        tag.putLong("createdAt", createdAt);
        return tag;
    }

    public static StageInfo read(CompoundTag tag) {
        return new StageInfo(tag.getUUID("id"), tag.getString("name"), tag.getLong("createdAt"));
    }
}
