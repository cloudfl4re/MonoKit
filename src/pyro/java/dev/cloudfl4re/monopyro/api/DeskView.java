package dev.cloudfl4re.monopyro.api;

import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

public record DeskView(int tab, int filter, int page, int groupPage, int layout, String search, Set<UUID> selection,
                       Set<String> groups, CompoundTag patch, String stageId) {
    public DeskView(int tab, int filter, int page, int groupPage, int layout, String search, Set<UUID> selection,
                    Set<String> groups, CompoundTag patch) {
        this(tab, filter, page, groupPage, layout, search, selection, groups, patch, "");
    }

    public static DeskView empty() {
        return new DeskView(0, 0, 0, 0, 0, "", Set.of(), Set.of(), new CompoundTag(), "");
    }

    public DeskView unbound() {
        return new DeskView(tab, filter, 0, 0, layout, search, Set.of(), Set.of(), new CompoundTag(), "");
    }

    public CompoundTag tag(boolean withDraft) {
        var tag = new CompoundTag();
        tag.putString("stageId", stageId);
        tag.putInt("tab", tab);
        tag.putInt("filter", filter);
        tag.putInt("page", page);
        tag.putInt("groupPage", groupPage);
        tag.putInt("layout", layout);
        tag.putString("search", search);
        tag.put("selection", Tags.ids(selection));
        tag.put("groups", Tags.names(groups));
        if (withDraft) tag.put("patch", patch.copy());
        return tag;
    }

    public static DeskView read(CompoundTag tag) {
        var selected = Tags.ids(tag, "selection");
        var names = Tags.names(tag, "groups");
        var patch = tag.getCompound("patch").copy();
        if (selected.size() > Tags.MAX_SELECTION || names.size() > 64 || tag.getString("search").length() > 48
                || patch.size() > Parameter.values().length) throw new IllegalArgumentException();
        for (String key : patch.getAllKeys()) {
            if (key.length() > 12 || patch.getString(key).length() > 16) throw new IllegalArgumentException();
            var parameter = Parameter.valueOf(key.toUpperCase(java.util.Locale.ROOT));
            if (!parameter.key().equals(key)) throw new IllegalArgumentException();
            patch.putString(key, parameter.normalizeDraft(patch.getString(key)));
        }
        for (String name : names) if (name.length() > 24) throw new IllegalArgumentException();
        return new DeskView(Math.clamp(tag.getInt("tab"), 0, 4), Math.clamp(tag.getInt("filter"), 0, DeviceKind.values().length),
                Math.clamp(tag.getInt("page"), 0, 100000), Math.clamp(tag.getInt("groupPage"), 0, 100000),
                Math.clamp(tag.getInt("layout"), 0, 8), tag.getString("search"), selected, names, patch, tag.getString("stageId"));
    }
}
