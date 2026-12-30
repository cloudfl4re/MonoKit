package dev.cloudfl4re.monokit.items;

import dev.cloudfl4re.monokit.model.FixtureKind;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod("monokit")
public final class FixtureItemRegistry {
    public static final String MOD_ID = "monokit";

    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MOD_ID);
    private static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MOD_ID);

    private static final EnumMap<FixtureKind, DeferredBlock<FixtureBlock>> BLOCK_MAP = new EnumMap<>(FixtureKind.class);
    private static final EnumMap<FixtureKind, DeferredItem<BlockItem>> ITEM_MAP = new EnumMap<>(FixtureKind.class);
    private static final DeferredItem<Item> WRENCH;
    private static final DeferredItem<Item> STAGE_BINDER;
    private static final DeferredItem<Item> HANDHELD_MIC;
    private static final DeferredItem<Item> LOGO;
    private static final DeferredHolder<BlockEntityType<?>, BlockEntityType<FixtureBlockEntity>> FIXTURE_BE;
    private static final DeferredHolder<CreativeModeTab, CreativeModeTab> MAIN_TAB;

    static {
        registerBlock(FixtureKind.PROFILE, () -> new FixtureBlock(FixtureKind.PROFILE, blockProps(false)));
        registerBlock(FixtureKind.FOLLOW, () -> new FixtureBlock(FixtureKind.FOLLOW, blockProps(false)));
        registerBlock(FixtureKind.LASER, () -> new FixtureBlock(FixtureKind.LASER, blockProps(false)));
        registerBlock(FixtureKind.Q7, () -> new FixtureBlock.Q7(blockProps(false)));
        registerBlock(FixtureKind.LINE, () -> new FixtureBlock.Line(blockProps(false)));
        registerBlock(FixtureKind.TRUSS_1, () -> new FixtureBlock.Truss(FixtureKind.TRUSS_1, blockProps(true)));
        registerBlock(FixtureKind.TRUSS_2, () -> new FixtureBlock.Truss(FixtureKind.TRUSS_2, blockProps(true)));
        registerBlock(FixtureKind.TRUSS_3, () -> new FixtureBlock.Truss(FixtureKind.TRUSS_3, blockProps(true)));
        registerBlock(FixtureKind.TRUSS, () -> new FixtureBlock.Truss(FixtureKind.TRUSS, blockProps(true)));
        registerBlock(FixtureKind.TRUSS_CORNER, () -> new FixtureBlock.TrussCorner(blockProps(true)));
        registerBlock(FixtureKind.SHORT_SPEAKER, () -> new FixtureBlock.Speaker(FixtureKind.SHORT_SPEAKER, blockProps(true)));
        registerBlock(FixtureKind.LONG_SPEAKER, () -> new FixtureBlock.Speaker(FixtureKind.LONG_SPEAKER, blockProps(true)));
        registerBlock(FixtureKind.STACK_SPEAKER, () -> new FixtureBlock.Speaker(FixtureKind.STACK_SPEAKER, blockProps(true)));
        registerBlock(FixtureKind.SUB_SPEAKER, () -> new FixtureBlock.Speaker(FixtureKind.SUB_SPEAKER, blockProps(true)));
        registerBlock(FixtureKind.SPEAKER, () -> new FixtureBlock.Speaker(FixtureKind.SPEAKER, blockProps(false)));
        registerBlock(FixtureKind.MIC_STAND, () -> new FixtureBlock.MicStand(blockProps(false)));

        WRENCH = ITEMS.registerSimpleItem("wrench", new Item.Properties().stacksTo(1));
        STAGE_BINDER = ITEMS.registerSimpleItem("stage_binder", new Item.Properties().stacksTo(1));
        HANDHELD_MIC = ITEMS.registerSimpleItem("handheld_mic", new Item.Properties().stacksTo(1));
        LOGO = ITEMS.registerSimpleItem("logo", new Item.Properties());

        var trussTarget = ResourceLocation.fromNamespaceAndPath(MOD_ID, "truss");
        BLOCKS.addAlias(ResourceLocation.fromNamespaceAndPath(MOD_ID, "truss_vertical"), trussTarget);
        ITEMS.addAlias(ResourceLocation.fromNamespaceAndPath(MOD_ID, "truss_vertical"), trussTarget);

        FIXTURE_BE = BLOCK_ENTITIES.register("fixture", () -> BlockEntityType.Builder.of(
                FixtureBlockEntity::new,
                BLOCK_MAP.values().stream().map(DeferredBlock::get).toArray(Block[]::new)
        ).build(null));

        MAIN_TAB = CREATIVE_TABS.register("main", () -> CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.monokit.main"))
                .icon(() -> LOGO.get().getDefaultInstance())
                .displayItems((params, output) -> {
                    for (var kind : List.of(
                            FixtureKind.PROFILE, FixtureKind.FOLLOW, FixtureKind.LASER, FixtureKind.Q7,
                            FixtureKind.LINE, FixtureKind.TRUSS_1, FixtureKind.TRUSS_2, FixtureKind.TRUSS_3,
                            FixtureKind.TRUSS, FixtureKind.TRUSS_CORNER,
                            FixtureKind.SHORT_SPEAKER, FixtureKind.LONG_SPEAKER, FixtureKind.STACK_SPEAKER,
                            FixtureKind.SUB_SPEAKER, FixtureKind.SPEAKER, FixtureKind.MIC_STAND)) {
                        output.accept(ITEM_MAP.get(kind).get());
                    }
                    output.accept(HANDHELD_MIC.get());
                    output.accept(WRENCH.get());
                })
                .build());
    }

    private static BlockBehaviour.Properties blockProps(boolean truss) {
        return BlockBehaviour.Properties.of()
                .strength(truss ? 2.0f : 1.5f)
                .sound(SoundType.METAL)
                .noOcclusion()
                .isViewBlocking((state, level, pos) -> false)
                .isSuffocating((state, level, pos) -> false);
    }

    private static void registerBlock(FixtureKind kind, java.util.function.Supplier<FixtureBlock> factory) {
        String id = kind.name().toLowerCase(Locale.ROOT);
        DeferredBlock<FixtureBlock> block = BLOCKS.register(id, factory);
        DeferredItem<BlockItem> item = ITEMS.registerSimpleBlockItem(id, block, new Item.Properties());
        BLOCK_MAP.put(kind, block);
        ITEM_MAP.put(kind, item);
    }

    public FixtureItemRegistry(IEventBus bus) {
        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        CREATIVE_TABS.register(bus);
        bus.addListener(FixtureItemRegistry::creativeItems);
    }

    public static Item[] items() {
        return ITEM_MAP.values().stream().map(DeferredItem::get).toArray(Item[]::new);
    }

    public static Block block(FixtureKind kind) {
        FixtureKind effective = kind == FixtureKind.TRUSS_VERTICAL ? FixtureKind.TRUSS : kind;
        return BLOCK_MAP.get(effective).get();
    }

    public static Item wrench() {
        return WRENCH.get();
    }

    public static Item stageBinder() {
        return STAGE_BINDER.get();
    }

    public static Item handheldMic() {
        return HANDHELD_MIC.get();
    }

    public static BlockEntityType<FixtureBlockEntity> blockEntityType() {
        return FIXTURE_BE.get();
    }

    private static void creativeItems(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            for (var kind : List.of(
                    FixtureKind.PROFILE, FixtureKind.FOLLOW, FixtureKind.LASER, FixtureKind.Q7,
                    FixtureKind.LINE, FixtureKind.TRUSS_1, FixtureKind.TRUSS_2, FixtureKind.TRUSS_3,
                    FixtureKind.TRUSS, FixtureKind.TRUSS_CORNER,
                    FixtureKind.SHORT_SPEAKER, FixtureKind.LONG_SPEAKER, FixtureKind.STACK_SPEAKER,
                    FixtureKind.SUB_SPEAKER, FixtureKind.SPEAKER, FixtureKind.MIC_STAND)) {
                event.accept(ITEM_MAP.get(kind).get());
            }
            event.accept(HANDHELD_MIC.get());
            event.accept(WRENCH.get());
        }
    }
}
