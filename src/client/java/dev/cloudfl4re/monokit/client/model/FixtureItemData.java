package dev.cloudfl4re.monokit.client.model;

import dev.cloudfl4re.monokit.model.FixtureKind;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.stream.Collectors;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

public final class FixtureItemData {
    private static final Map<String, FixtureKind> BY_NAME = Arrays.stream(FixtureKind.values())
            .collect(Collectors.toUnmodifiableMap(kind -> kind.name().toLowerCase(Locale.ROOT), kind -> kind));
    private static final WeakHashMap<CustomData, Meta> CACHE = new WeakHashMap<>();

    private FixtureItemData() {}

    public static FixtureKind kind(ItemStack stack) {
        if (stack.is(Items.PAPER)) {
            var data = stack.get(DataComponents.CUSTOM_DATA);
            return data == null ? null : meta(data).paperKind();
        }
        var key = stack.getItemHolder().unwrapKey().orElseThrow().location();
        return key.getNamespace().equals("monokit") ? BY_NAME.get(key.getPath()) : null;
    }

    public static UUID fixtureId(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? null : meta(data).fixtureId();
    }

    public static boolean vertical(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && meta(data).vertical();
    }

    @SuppressWarnings("deprecation")
    private static Meta meta(CustomData data) {
        synchronized (CACHE) {
            var cached = CACHE.get(data);
            if (cached != null) return cached;
        }
        var bukkit = data.getUnsafe().getCompound("PublicBukkitValues");
        String rawKind = bukkit.getString("monokit:fixture_kind");
        var paperKind = BY_NAME.get(rawKind);
        UUID id = null;
        String rawId = bukkit.getString("monokit:fixture_id");
        if (!rawId.isEmpty()) {
            try { id = UUID.fromString(rawId); } catch (IllegalArgumentException ignored) {}
        }
        boolean vertical = bukkit.getByte("monokit:fixture_vertical") != 0;
        var parsed = new Meta(paperKind, id, vertical);
        synchronized (CACHE) {
            CACHE.put(data, parsed);
        }
        return parsed;
    }

    private record Meta(FixtureKind paperKind, UUID fixtureId, boolean vertical) {}
}
