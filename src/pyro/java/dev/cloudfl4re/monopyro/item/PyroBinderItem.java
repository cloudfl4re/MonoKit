package dev.cloudfl4re.monopyro.item;

import dev.cloudfl4re.monopyro.api.StageAccess;
import dev.cloudfl4re.monopyro.api.StageInfo;
import dev.cloudfl4re.monopyro.block.DeviceBlock;
import dev.cloudfl4re.monopyro.block.DeviceEntity;
import dev.cloudfl4re.monopyro.block.StageBlocks;
import dev.cloudfl4re.monopyro.server.StageRegistry;
import dev.cloudfl4re.monopyro.server.Stages;
import dev.cloudfl4re.monopyro.server.StageError;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;

public final class PyroBinderItem extends Item {
    private static final String STAGE_ID = "monopyro_stage_id";
    private static final String STAGE_NAME = "monopyro_stage_name";
    private static final int MAX_AREA_CHUNKS = 1024;
    private static final Map<UUID, Selection> SELECTIONS = new ConcurrentHashMap<>();

    public PyroBinderItem(Properties properties) {
        super(properties);
    }

    public static ItemStack createForStage(StageInfo stage) {
        var stack = new ItemStack(StageBlocks.PYRO_BINDER.get());
        applyStage(stack, stage);
        return stack;
    }

    public static void applyStage(ItemStack stack, StageInfo stage) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putString(STAGE_ID, stage.id().toString());
            tag.putString(STAGE_NAME, stage.name());
        });
    }

    public static String stageId(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getString(STAGE_ID);
    }

    public static String stageName(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getString(STAGE_NAME);
    }

    public static void giveOrUpdate(ServerPlayer player, StageInfo stage) {
        var inventory = player.getInventory();
        String id = stage.id().toString();
        boolean found = false;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (!stack.is(StageBlocks.PYRO_BINDER.get()) || !id.equals(stageId(stack))) continue;
            if (found) inventory.setItem(slot, ItemStack.EMPTY);
            else applyStage(stack, stage);
            found = true;
        }
        if (found) {
            inventory.setChanged();
            return;
        }
        var stack = createForStage(stage);
        if (inventory.getFreeSlot() < 0 || !inventory.add(stack)) player.spawnAtLocation(stack);
    }

    @Override
    public Component getName(ItemStack stack) {
        String name = stageName(stack);
        return name.isEmpty() ? super.getName(stack) : Component.translatable("item.monopyro.pyro_binder.bound", name);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        String name = stageName(stack);
        var target = name.isEmpty() ? Component.translatable("monopyro.binder.unassigned") : Component.literal(name);
        lines.add(Component.translatable("monopyro.binder.target", target).withStyle(ChatFormatting.GOLD));
        lines.add(Component.translatable("monopyro.binder.usage").withStyle(ChatFormatting.GRAY));
    }

    public static void leftClick(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.LeftClickBlock event) {
        if (event.getLevel().isClientSide() || event.getHand() != InteractionHand.MAIN_HAND
                || !(event.getEntity() instanceof ServerPlayer player)) return;
        var stack = event.getItemStack();
        if (!stack.is(StageBlocks.PYRO_BINDER.get())) return;
        event.setCanceled(true);
        if (player.isShiftKeyDown()) {
            if (SELECTIONS.remove(player.getUUID()) != null) feedback(player, "area_cancelled");
            return;
        }
        SELECTIONS.remove(player.getUUID());
        if (!canManage(player)) return;
        var target = target(player, stack);
        if (target == null) return;
        var pos = event.getPos().immutable();
        SELECTIONS.put(player.getUUID(), new Selection(player.serverLevel().dimension().location(), target.id().toString(), pos));
        feedback(player, "area_start", target.name(), pos.getX(), pos.getY(), pos.getZ());
    }

    public static void rightClick(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        if (event.getLevel().isClientSide() || event.getHand() != InteractionHand.MAIN_HAND
                || !(event.getEntity() instanceof ServerPlayer player)) return;
        var stack = event.getItemStack();
        if (!stack.is(StageBlocks.PYRO_BINDER.get())) return;
        var selection = SELECTIONS.get(player.getUUID());
        if (selection == null) return;
        if (player.isShiftKeyDown()) {
            SELECTIONS.remove(player.getUUID());
            feedback(player, "area_cancelled");
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        bindArea(player, stack, selection, event.getPos().immutable());
        SELECTIONS.remove(player.getUUID());
    }

    public static void logout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        SELECTIONS.remove(event.getEntity().getUUID());
    }

    public static void dimensionChange(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent event) {
        SELECTIONS.remove(event.getEntity().getUUID());
    }

    public static void unload(net.neoforged.neoforge.event.level.LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) return;
        SELECTIONS.clear();
    }

    public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        SELECTIONS.clear();
    }

    private static StageInfo target(ServerPlayer player, ItemStack stack) {
        var target = StageRegistry.of(player.serverLevel().getServer()).byId(stageId(stack));
        if (target == null) feedback(player, "select");
        else if (!target.name().equals(stageName(stack))) applyStage(stack, target);
        return target;
    }

    private static void bindArea(ServerPlayer player, ItemStack stack, Selection selection, BlockPos end) {
        var level = player.serverLevel();
        if (!selection.dimension().equals(level.dimension().location())) {
            feedback(player, "area_mismatch");
            return;
        }
        var target = target(player, stack);
        if (target == null || !target.id().toString().equals(selection.stageId())) {
            feedback(player, "area_mismatch");
            return;
        }
        int minChunkX = Math.floorDiv(Math.min(end.getX(), selection.start().getX()), 16);
        int maxChunkX = Math.floorDiv(Math.max(end.getX(), selection.start().getX()), 16);
        int minChunkZ = Math.floorDiv(Math.min(end.getZ(), selection.start().getZ()), 16);
        int maxChunkZ = Math.floorDiv(Math.max(end.getZ(), selection.start().getZ()), 16);
        long chunks = (long) maxChunkX - minChunkX + 1;
        chunks *= (long) maxChunkZ - minChunkZ + 1;
        if (chunks > MAX_AREA_CHUNKS) {
            feedback(player, "area_large");
            return;
        }
        List<DeviceEntity> devices;
        try {
            devices = Stages.of(level).area(selection.start(), end);
        } catch (StageError empty) {
            feedback(player, "area_empty");
            return;
        }
        int bound = 0;
        int transferred = 0;
        int already = 0;
        String stageId = target.id().toString();
        for (var device : devices) {
            String previous = device.stageId();
            if (stageId.equals(previous)) {
                already++;
                continue;
            }
            device.bindStage(stageId);
            if (previous.isEmpty()) bound++;
            else transferred++;
        }
        if (bound == 0 && transferred == 0) feedback(player, "area_already", target.name(), already);
        else feedback(player, "area_done", target.name(), bound + transferred, bound, transferred, already);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var level = context.getLevel();
        var pos = context.getClickedPos();
        if (!(level.getBlockState(pos).getBlock() instanceof DeviceBlock block)
                || !(level.getBlockEntity(pos) instanceof DeviceEntity device)) return InteractionResult.PASS;
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(context.getPlayer() instanceof ServerPlayer player)) return InteractionResult.PASS;
        if (!canManage(player)) return InteractionResult.CONSUME;
        var label = device.name().isEmpty() ? block.getName() : Component.literal(device.name());
        String previous = device.stageId();
        if (player.isShiftKeyDown()) {
            if (previous.isEmpty()) {
                feedback(player, "not_bound");
            } else {
                device.bindStage("");
                level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.35F, 0.65F);
                feedback(player, "unbound", label);
            }
            return InteractionResult.CONSUME;
        }
        var stack = context.getItemInHand();
        var target = StageRegistry.of(player.serverLevel().getServer()).byId(stageId(stack));
        if (target == null) {
            feedback(player, "select");
            return InteractionResult.CONSUME;
        }
        if (!target.name().equals(stageName(stack))) applyStage(stack, target);
        String next = target.id().toString();
        if (previous.equals(next)) {
            feedback(player, "already_bound", label, target.name());
        } else {
            device.bindStage(next);
            level.playSound(null, pos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.BLOCKS, 0.35F, 1.4F);
            feedback(player, previous.isEmpty() ? "bound" : "transferred", label, target.name());
        }
        return InteractionResult.CONSUME;
    }

    private record Selection(ResourceLocation dimension, String stageId, BlockPos start) {}

    private static boolean canManage(ServerPlayer player) {
        if (StageAccess.manage(player)) return true;
        player.displayClientMessage(Component.translatable("monopyro.error.denied").withStyle(ChatFormatting.RED), false);
        return false;
    }

    private static void feedback(ServerPlayer player, String action, Object... args) {
        var color = switch (action) {
            case "bound", "transferred" -> ChatFormatting.GREEN;
            case "select" -> ChatFormatting.RED;
            default -> ChatFormatting.YELLOW;
        };
        player.displayClientMessage(Component.translatable("monopyro.binder." + action, args).withStyle(color), false);
    }
}
