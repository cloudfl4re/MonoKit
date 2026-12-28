package dev.cloudfl4re.monopyro.console;

import dev.cloudfl4re.monopyro.api.DeskView;
import dev.cloudfl4re.monopyro.api.DeviceInfo;
import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.Parameter;
import dev.cloudfl4re.monopyro.api.Settings;
import dev.cloudfl4re.monopyro.api.Tags;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

final class Selection {
    int tab, filter, page, groupPage, layout;
    String stageId = "";
    String search = "";
    final Set<UUID> individual = new LinkedHashSet<>();
    final Set<String> groupNames = new LinkedHashSet<>();
    CompoundTag patch = new CompoundTag();
    private final Directory directory;
    private Set<UUID> available;
    private List<DeviceInfo> targets;
    private final EnumMap<Parameter, Boolean> differences = new EnumMap<>(Parameter.class);
    private final EnumMap<DeviceKind, Settings> firstSettings = new EnumMap<>(DeviceKind.class);

    Selection(Directory directory) {
        this.directory = directory;
    }

    void load(DeskView view) {
        invalidate();
        stageId = view.stageId();
        tab = view.tab();
        filter = view.filter();
        page = view.page();
        groupPage = view.groupPage();
        layout = view.layout();
        search = view.search();
        individual.clear();
        individual.addAll(view.selection());
        groupNames.clear();
        groupNames.addAll(view.groups());
        patch = view.patch().copy();
        prune();
    }

    DeskView snapshot() {
        return new DeskView(tab, filter, page, groupPage, layout, search,
                new LinkedHashSet<>(individual), new LinkedHashSet<>(groupNames), patch.copy(), stageId);
    }

    boolean hasBoundStage() {
        if (!stageId.isEmpty() && !directory.stages.containsKey(stageId)) bindStage("");
        return !stageId.isEmpty();
    }

    String boundStageName() {
        return directory.stages.getOrDefault(stageId, "");
    }

    void bindStage(String id) {
        clear();
        stageId = directory.stages.containsKey(id) ? id : "";
        page = groupPage = filter = 0;
        search = "";
    }

    boolean onStage(UUID id) {
        var device = directory.devices.get(id);
        return device != null && !stageId.isEmpty() && stageId.equals(device.stageId());
    }

    private void prune() {
        if (!hasBoundStage()) {
            clear();
            return;
        }
        individual.removeIf(id -> !onStage(id));
        groupNames.retainAll(directory.groups.keySet());
        if (selected().isEmpty()) patch = new CompoundTag();
    }

    Set<UUID> selected() {
        if (!hasBoundStage()) return Set.of();
        if (available == null) {
            available = groupNames.isEmpty() ? new LinkedHashSet<>(individual) : directory.members(groupNames);
            available.removeIf(id -> !onStage(id));
        }
        return available;
    }

    List<DeviceInfo> targets() {
        if (!hasBoundStage()) return List.of();
        if (targets == null) targets = selected().stream().map(directory.devices::get).toList();
        return targets;
    }

    private void invalidate() {
        available = null;
        targets = null;
        differences.clear();
        firstSettings.clear();
    }

    boolean directoryChanged() {
        var previous = targets;
        invalidate();
        prune();
        return previous == null || !previous.equals(targets());
    }

    List<DeviceInfo> filtered() {
        if (!hasBoundStage()) return List.of();
        String substring = search.toLowerCase(Locale.ROOT);
        String coordinates = substring.replace(" ", "");
        return directory.devicesInStage(stageId).stream().filter(d -> filter == 0 || d.kind().ordinal() + 1 == filter)
                .filter(d -> substring.isEmpty() || Directory.label(d).toLowerCase(Locale.ROOT).contains(substring)
                        || d.pos().toShortString().replace(" ", "").contains(coordinates)).toList();
    }

    void pick(UUID id) {
        if (!groupNames.isEmpty()) {
            individual.clear();
            individual.addAll(selected().stream().limit(Tags.MAX_SELECTION).toList());
            groupNames.clear();
        }
        if (!individual.remove(id) && individual.size() < Tags.MAX_SELECTION) individual.add(id);
        invalidate();
        patch = new CompoundTag();
    }

    void group(String name) {
        individual.clear();
        if (!groupNames.remove(name) && groupNames.size() < 64) groupNames.add(name);
        invalidate();
        patch = new CompoundTag();
    }

    void focusSingle(UUID id) {
        invalidate();
        individual.clear();
        groupNames.clear();
        individual.add(id);
        patch = new CompoundTag();
    }

    void only(UUID id) {
        clear();
        tab = 0;
        search = "";
        filter = 0;
        individual.add(id);
        page = 0;
    }

    void clear() {
        invalidate();
        individual.clear();
        groupNames.clear();
        patch = new CompoundTag();
    }

    void all() {
        clear();
        filtered().stream().limit(Tags.MAX_SELECTION).forEach(device -> individual.add(device.id()));
    }

    boolean varies(Parameter key) {
        return !patch.contains(key.key()) && differences.computeIfAbsent(key, this::compareValues);
    }

    private boolean compareValues(Parameter key) {
        String first = null;
        for (var device : targets()) {
            if (!key.applies(device.kind())) continue;
            String current = device.settings().value(key);
            if (first == null) first = current;
            else if (!first.equals(current)) return true;
        }
        return false;
    }

    String value(Parameter key, DeviceKind kind) {
        if (patch.contains(key.key())) return patch.getString(key.key());
        return firstSettings.computeIfAbsent(kind, this::first).value(key);
    }

    private Settings first(DeviceKind kind) {
        for (var device : targets()) if (device.kind() == kind) return device.settings();
        return Settings.defaults(kind);
    }
}
