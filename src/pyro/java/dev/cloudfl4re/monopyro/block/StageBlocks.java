package dev.cloudfl4re.monopyro.block;

import dev.cloudfl4re.monopyro.MonoPyro;
import dev.cloudfl4re.monopyro.api.DeviceKind;
import dev.cloudfl4re.monopyro.item.PyroBinderItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class StageBlocks {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MonoPyro.RESOURCE_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MonoPyro.RESOURCE_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MonoPyro.RESOURCE_ID);
    public static final DeferredBlock<DeviceBlock> FLAME = device(DeviceKind.FLAME);
    public static final DeferredBlock<DeviceBlock> FIREWORK = device(DeviceKind.FIREWORK);
    public static final DeferredBlock<DeviceBlock> SMOKE = device(DeviceKind.SMOKE);
    public static final DeferredBlock<DeviceBlock> CONFETTI = device(DeviceKind.CONFETTI);
    public static final DeferredBlock<DeviceBlock> TRIPLE_FLAME = device(DeviceKind.TRIPLE_FLAME);
    public static final DeferredBlock<DeviceBlock> SPARK = device(DeviceKind.SPARK);
    public static final DeferredItem<PyroBinderItem> PYRO_BINDER =
            ITEMS.register("pyro_binder", () -> new PyroBinderItem(new Item.Properties().stacksTo(1)));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DeviceEntity>> DEVICE =
            ENTITIES.register("device", () -> BlockEntityType.Builder.of(DeviceEntity::new,
                    FLAME.get(), FIREWORK.get(), SMOKE.get(), CONFETTI.get(), TRIPLE_FLAME.get(), SPARK.get()).build(null));

    private static DeferredBlock<DeviceBlock> device(DeviceKind kind) {
        var block = BLOCKS.registerBlock(kind.id, props -> new DeviceBlock(kind, props),
                BlockBehaviour.Properties.of().strength(2.5f, 6).sound(SoundType.EMPTY).noOcclusion().pushReaction(PushReaction.BLOCK));
        ITEMS.registerSimpleBlockItem(block);
        return block;
    }

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        ENTITIES.register(bus);
        StageCreativeTabs.register(bus, ITEMS);
    }

    private StageBlocks() {}
}
