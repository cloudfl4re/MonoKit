package dev.cloudfl4re.monopyro.client;

import dev.cloudfl4re.monopyro.MonoPyro;
import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.api.DevicePose;
import java.util.EnumMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.ModelEvent;

public final class DeviceModels {
    public enum Part {
        BASE("base"), PAN("pan"), HEAD("head");

        private final String suffix;

        Part(String suffix) {
            this.suffix = suffix;
        }
    }

    private record Variants(ModelResourceLocation off, ModelResourceLocation on) {}

    private static final EnumMap<DeviceKind, EnumMap<Part, Variants>> MODELS = new EnumMap<>(DeviceKind.class);

    static {
        for (var kind : DeviceKind.values()) {
            var parts = new EnumMap<Part, Variants>(Part.class);
            for (var part : Part.values()) {
                if (part == Part.PAN && !DevicePose.hasPan(kind)) continue;
                String path = "block/" + kind.id + "_" + part.suffix;
                parts.put(part, new Variants(location(path), location(path + "_on")));
            }
            MODELS.put(kind, parts);
        }
    }

    private DeviceModels() {}

    private static ModelResourceLocation location(String path) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(MonoPyro.RESOURCE_ID, path));
    }

    public static void register(ModelEvent.RegisterAdditional event) {
        for (var parts : MODELS.values()) {
            for (var variants : parts.values()) {
                event.register(variants.off());
                event.register(variants.on());
            }
        }
    }

    public static BakedModel get(DeviceKind kind, Part part, boolean powered) {
        var variants = MODELS.get(kind).get(part);
        if (variants == null) return null;
        var id = powered ? variants.on() : variants.off();
        return Minecraft.getInstance().getModelManager().getModel(id);
    }
}
