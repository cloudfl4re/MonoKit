package dev.cloudfl4re.monopyro.api;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

public final class Tags {
    public static final int MAX_SELECTION = 512;

    public static ListTag ids(Collection<UUID> ids) {
        ListTag list = new ListTag();
        for (UUID id : ids) list.add(NbtUtils.createUUID(id));
        return list;
    }

    public static Set<UUID> ids(CompoundTag data, String key) {
        var ids = new LinkedHashSet<UUID>();
        for (Tag value : data.getList(key, Tag.TAG_INT_ARRAY)) ids.add(NbtUtils.loadUUID(value));
        return ids;
    }

    public static ListTag names(Collection<String> names) {
        ListTag list = new ListTag();
        for (String name : names) list.add(StringTag.valueOf(name));
        return list;
    }

    public static Set<String> names(CompoundTag data, String key) {
        var names = new LinkedHashSet<String>();
        for (Tag value : data.getList(key, Tag.TAG_STRING)) names.add(value.getAsString());
        return names;
    }

    public static CompoundTag action(String action) {
        CompoundTag data = new CompoundTag();
        data.putString("action", action);
        return data;
    }

    private Tags() {}
}
