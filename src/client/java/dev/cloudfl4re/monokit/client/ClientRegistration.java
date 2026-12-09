package dev.cloudfl4re.monokit.client;

import dev.cloudfl4re.monokit.client.model.FixtureBlockEntityRenderer;
import dev.cloudfl4re.monokit.client.model.FixtureItemRenderer;
import dev.cloudfl4re.monokit.client.model.FixturePaperModel;
import dev.cloudfl4re.monokit.client.model.PixelModels;
import dev.cloudfl4re.monokit.items.FixtureItemRegistry;
import dev.cloudfl4re.monokit.model.FixtureKind;
import java.util.EnumMap;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

@EventBusSubscriber(modid="monokit",bus=EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class ClientRegistration {
    @SubscribeEvent public static void additionalModels(ModelEvent.RegisterAdditional event){
        for(var kind:FixtureKind.values())if(kind.hasBlockItem())event.register(FixturePaperModel.location(kind));
    }
    @SubscribeEvent public static void bakedModels(ModelEvent.ModifyBakingResult event){
        var models=event.getModels();var fixtures=new EnumMap<FixtureKind,BakedModel>(FixtureKind.class);
        for(var kind:FixtureKind.values())if(kind.hasBlockItem())fixtures.put(kind,models.get(FixturePaperModel.location(kind)));
        fixtures.put(FixtureKind.TRUSS_VERTICAL,fixtures.get(FixtureKind.TRUSS));
        var paper=ModelResourceLocation.vanilla("paper","inventory");
        models.put(paper,new FixturePaperModel(models.get(paper),fixtures));
    }
    @SubscribeEvent public static void models(RegisterClientReloadListenersEvent event){event.registerReloadListener(new PixelModels());}
    @SubscribeEvent public static void shaders(net.neoforged.neoforge.client.event.RegisterShadersEvent event) throws java.io.IOException {FixtureLightShaders.register(event);}
    @SubscribeEvent public static void items(RegisterClientExtensionsEvent event){
        var extensions = new IClientItemExtensions(){
            private FixtureItemRenderer renderer;
            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer(){if(renderer==null)renderer=new FixtureItemRenderer();return renderer;}
        };
        event.registerItem(extensions, FixtureItemRegistry.items());
        event.registerItem(extensions, FixtureItemRegistry.handheldMic());
        event.registerItem(extensions, Items.PAPER);
    }
    @SubscribeEvent public static void blockEntityRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(FixtureItemRegistry.blockEntityType(), FixtureBlockEntityRenderer::new);
    }
    @SubscribeEvent public static void addLayers(EntityRenderersEvent.AddLayers event) {
        for (var skin : event.getSkins()) {
            if (event.getSkin(skin) instanceof PlayerRenderer renderer) {
                renderer.addLayer(new PlayerLightLayer(renderer, event.getContext()));
            }
        }
    }
}
