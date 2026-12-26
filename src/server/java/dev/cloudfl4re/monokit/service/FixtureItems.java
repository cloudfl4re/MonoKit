package dev.cloudfl4re.monokit.service;

import dev.cloudfl4re.monokit.config.MessageCatalog;
import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.model.Stage;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

public final class FixtureItems {
    public final NamespacedKey kindKey;
    public final NamespacedKey identityKey;
    public final NamespacedKey verticalKey;
    public final NamespacedKey stageBinderIdKey;
    public final NamespacedKey stageBinderNameKey;
    public final NamespacedKey handheldMicIdKey;
    private final MessageCatalog messages;
    private final EnumMap<FixtureKind, org.bukkit.inventory.ItemType> types = new EnumMap<>(FixtureKind.class);
    private final EnumMap<Material, FixtureKind> kinds = new EnumMap<>(Material.class);
    private final org.bukkit.inventory.ItemType wrenchType;
    private final Material wrenchMaterial;
    private final org.bukkit.inventory.ItemType stageBinderType;
    private final Material stageBinderMaterial;
    private final org.bukkit.inventory.ItemType handheldMicType;
    private final Material handheldMicMaterial;

    public FixtureItems(JavaPlugin plugin, MessageCatalog messages) {
        this.messages = messages;
        kindKey = new NamespacedKey(plugin, "fixture_kind");
        identityKey = new NamespacedKey(plugin, "fixture_id");
        verticalKey = new NamespacedKey(plugin, "fixture_vertical");
        stageBinderIdKey = new NamespacedKey(plugin, "stage_binder_id");
        stageBinderNameKey = new NamespacedKey(plugin, "stage_binder_name");
        handheldMicIdKey = new NamespacedKey(plugin, "handheld_mic_id");
        for (var kind : FixtureKind.values()) {
            if (!kind.hasBlockItem()) continue;
            var key = new NamespacedKey("monokit", kind.name().toLowerCase(Locale.ROOT));
            var type = org.bukkit.Registry.ITEM.get(key);
            if (type == null || type.asMaterial() == null) throw new IllegalStateException(messages.text("item_registry_missing", key));
            types.put(kind, type);
            kinds.put(type.asMaterial(), kind);
        }
        var wrenchKey = new NamespacedKey("monokit", "wrench");
        wrenchType = org.bukkit.Registry.ITEM.get(wrenchKey);
        if (wrenchType == null || wrenchType.asMaterial() == null) throw new IllegalStateException(messages.text("item_registry_missing", wrenchKey));
        wrenchMaterial = wrenchType.asMaterial();

        var binderKey = new NamespacedKey("monokit", "stage_binder");
        stageBinderType = org.bukkit.Registry.ITEM.get(binderKey);
        if (stageBinderType == null || stageBinderType.asMaterial() == null) throw new IllegalStateException(messages.text("item_registry_missing", binderKey));
        stageBinderMaterial = stageBinderType.asMaterial();

        var micKey = new NamespacedKey("monokit", "handheld_mic");
        handheldMicType = org.bukkit.Registry.ITEM.get(micKey);
        if (handheldMicType == null || handheldMicType.asMaterial() == null) throw new IllegalStateException(messages.text("item_registry_missing", micKey));
        handheldMicMaterial = handheldMicType.asMaterial();
    }

    public ItemStack create(FixtureKind kind) {
        FixtureKind effective = kind == FixtureKind.TRUSS_VERTICAL ? FixtureKind.TRUSS : kind;
        var item = types.get(effective).createItemStack();
        var meta = item.getItemMeta();
        String name = effective.name().toLowerCase(Locale.ROOT);
        meta.setDisplayName(messages.text("item_" + name));
        if (effective == FixtureKind.SPEAKER) {
            meta.setLore(List.of(messages.text("item_speaker_lore")));
        } else if (effective == FixtureKind.MIC_STAND) {
            meta.setLore(List.of(messages.text("item_mic_stand_lore")));
        } else {
            meta.setLore(List.of(messages.text("item_lore")));
        }
        meta.getPersistentDataContainer().set(kindKey, PersistentDataType.STRING, name);
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack createWrench() {
        var item = wrenchType.createItemStack();
        var meta = item.getItemMeta();
        meta.setDisplayName(messages.text("item_wrench"));
        meta.setLore(List.of(messages.text("item_wrench_lore")));
        item.setItemMeta(meta);
        return item;
    }

    public boolean isWrench(ItemStack item) {
        return item != null && item.getType() == wrenchMaterial;
    }

    public ItemStack createStageBinder(Stage stage) {
        var item = stageBinderType.createItemStack();
        refreshStageBinderMeta(item, stage);
        return item;
    }

    public void refreshStageBinderMeta(ItemStack item, Stage stage) {
        if (!isStageBinder(item) || stage == null) return;
        var meta = item.getItemMeta();
        if (meta == null) return;
        meta.setDisplayName(messages.text("item_stage_binder", stage.name()));
        meta.setLore(List.of(
                messages.text("item_stage_binder_lore_stage", stage.name()),
                messages.text("item_stage_binder_lore_use"),
                messages.text("item_stage_binder_lore_area"),
                messages.text("item_stage_binder_lore_cancel")));
        var pdc = meta.getPersistentDataContainer();
        pdc.set(stageBinderIdKey, PersistentDataType.STRING, stage.id().toString());
        pdc.set(stageBinderNameKey, PersistentDataType.STRING, stage.name());
        item.setItemMeta(meta);
    }

    public boolean isStageBinder(ItemStack item) {
        return item != null && item.getType() == stageBinderMaterial;
    }

    public String stageBinderTargetId(ItemStack item) {
        if (!isStageBinder(item) || !item.hasItemMeta()) return "";
        var meta = item.getItemMeta();
        if (meta == null) return "";
        String id = meta.getPersistentDataContainer().get(stageBinderIdKey, PersistentDataType.STRING);
        return id == null ? "" : id;
    }

    public ItemStack createHandheldMic(UUID id, String displayName, String stageName, boolean live, boolean earMonitor) {
        var item = handheldMicType.createItemStack();
        refreshHandheldMicMeta(item, id, displayName, stageName, live, earMonitor);
        return item;
    }

    public void refreshHandheldMicMeta(ItemStack item, UUID id, String displayName, String stageName, boolean live, boolean earMonitor) {
        if (!isHandheldMic(item) || id == null) return;
        var meta = item.getItemMeta();
        if (meta == null) return;
        String safeName = (displayName == null || displayName.isBlank()) ? messages.text("item_handheld_mic") : displayName;
        String safeStage = (stageName == null || stageName.isBlank()) ? "未绑定" : stageName;
        meta.setDisplayName(safeName);
        meta.setLore(List.of(
                messages.text("item_handheld_mic_lore_stage", safeStage),
                messages.text("item_handheld_mic_lore_state", live ? "开麦" : "闭麦", earMonitor ? "开" : "关"),
                messages.text("item_handheld_mic_lore_use")));
        meta.getPersistentDataContainer().set(handheldMicIdKey, PersistentDataType.STRING, id.toString());
        item.setItemMeta(meta);
    }

    public boolean isHandheldMic(ItemStack item) {
        return item != null && item.getType() == handheldMicMaterial;
    }

    public UUID handheldMicId(ItemStack item) {
        if (!isHandheldMic(item) || !item.hasItemMeta()) return null;
        var meta = item.getItemMeta();
        if (meta == null) return null;
        String raw = meta.getPersistentDataContainer().get(handheldMicIdKey, PersistentDataType.STRING);
        if (raw == null || raw.isEmpty()) return null;
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public ItemStack display(FixtureKind kind, UUID id, boolean vertical) {
        var item = create(kind);
        var meta = item.getItemMeta();
        var pdc = meta.getPersistentDataContainer();
        pdc.set(identityKey, PersistentDataType.STRING, id.toString());
        if (vertical && kind.supportsVertical()) {
            pdc.set(verticalKey, PersistentDataType.BYTE, (byte) 1);
        }
        item.setItemMeta(meta);
        return item;
    }

    public boolean matchesDisplay(ItemStack item, FixtureKind kind, boolean vertical) {
        FixtureKind effective = kind == FixtureKind.TRUSS_VERTICAL ? FixtureKind.TRUSS : kind;
        if (item == null || kinds.get(item.getType()) != effective || !item.hasItemMeta()) return false;
        Byte flag = item.getItemMeta().getPersistentDataContainer().get(verticalKey, PersistentDataType.BYTE);
        boolean actual = flag != null && flag != 0;
        return actual == (vertical && effective.supportsVertical());
    }

    public Material material(FixtureKind kind) {
        FixtureKind effective = kind == FixtureKind.TRUSS_VERTICAL ? FixtureKind.TRUSS : kind;
        return types.get(effective).asMaterial();
    }

    public FixtureKind blockKind(Material material) {
        return material == null ? null : kinds.get(material);
    }

    public FixtureKind kind(ItemStack item) {
        if (item == null) return null;
        var nativeKind = kinds.get(item.getType());
        if (nativeKind != null) return nativeKind;
        if (item.getType() != Material.PAPER || !item.hasItemMeta()) return null;
        String name = item.getItemMeta().getPersistentDataContainer().get(kindKey, PersistentDataType.STRING);
        if (name == null) return null;
        try { return FixtureKind.valueOf(name.toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException exception) { return null; }
    }
}
