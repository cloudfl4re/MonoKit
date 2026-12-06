package dev.cloudfl4re.monokit.client.model;

import dev.cloudfl4re.monokit.model.FixtureKind;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.model.BakedModelWrapper;

public final class FixturePaperModel extends BakedModelWrapper<BakedModel> {
    private final ItemOverrides overrides;

    public FixturePaperModel(BakedModel original, Map<FixtureKind, BakedModel> fixtures) {
        super(original);
        var models = Map.copyOf(fixtures);
        overrides = new ItemOverrides() {
            @Override
            public BakedModel resolve(BakedModel model, ItemStack stack, ClientLevel level, LivingEntity entity, int seed) {
                var kind = FixtureItemData.kind(stack);
                if (kind != null) return models.get(kind);
                return original.getOverrides().resolve(original, stack, level, entity, seed);
            }
        };
    }

    public static ModelResourceLocation location(FixtureKind kind) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath("monokit", "item/" + kind.name().toLowerCase(Locale.ROOT)));
    }

    @Override
    public ItemOverrides getOverrides() { return overrides; }
}
