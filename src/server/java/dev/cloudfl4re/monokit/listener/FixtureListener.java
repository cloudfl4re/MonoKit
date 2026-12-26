package dev.cloudfl4re.monokit.listener;

import dev.cloudfl4re.monokit.model.FixtureArea;
import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.model.FixtureRecord;
import dev.cloudfl4re.monokit.model.Stage;
import dev.cloudfl4re.monokit.server.ServerRuntime;
import dev.cloudfl4re.monokit.service.BinderSelections;
import dev.cloudfl4re.monokit.service.FixtureWorld;
import dev.cloudfl4re.monokit.util.TaskScheduler;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

public final class FixtureListener implements Listener {
    private final ServerRuntime runtime;
    private final TaskScheduler scheduler;

    public FixtureListener(ServerRuntime runtime, TaskScheduler scheduler) {
        this.runtime = runtime;
        this.scheduler = scheduler;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        var block = event.getBlockPlaced();
        var kind = runtime.items().blockKind(block.getType());
        if (kind == null) return;
        var player = event.getPlayer();
        if (!kind.isRoomSpeaker() && !canBuild(player)) {
            event.setCancelled(true);
            return;
        }
        var props = FixtureWorld.parseBlockProperties(block);
        String facing = FixtureWorld.normalizeFacing(kind, props.get("facing"));
        boolean vertical = "true".equals(props.get("vertical"));
        String mount = FixtureWorld.normalizeMount(props.get("mount"));
        String slot = FixtureWorld.normalizeSlot(props.get("slot"));
        try {
            runtime.world().registerPlaced(block, kind, facing, vertical, mount, slot, runtime.settings().fixtureLimit());
        } catch (IllegalArgumentException error) {
            event.setCancelled(true);
            runtime.message(player, error.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (runtime.items().isStageBinder(event.getPlayer().getInventory().getItemInMainHand())) {
            event.setCancelled(true);
            return;
        }
        var block = event.getBlock();
        var blockKind = runtime.items().blockKind(block.getType());
        var record = runtime.world().at(block);
        if (blockKind == null && record == null) return;
        var player = event.getPlayer();
        FixtureKind effectiveKind = record != null ? record.type() : blockKind;
        boolean roomSpeaker = effectiveKind != null && effectiveKind.isRoomSpeaker();
        if (!roomSpeaker && !canBuild(player)) {
            event.setCancelled(true);
            return;
        }
        if (record != null) {
            event.setDropItems(false);
            if (!runtime.world().remove(record, block.getLocation(), player.getGameMode() != GameMode.CREATIVE, block)) {
                event.setCancelled(true);
                runtime.message(player, "chunk_unloaded");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void interact(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        var action = event.getAction();
        var player = event.getPlayer();
        var item = event.getItem();
        boolean binder = runtime.items().isStageBinder(item);
        if (action == Action.LEFT_CLICK_BLOCK && binder) {
            if (event.isCancelled() || event.getClickedBlock() == null) return;
            event.setCancelled(true);
            startSelection(player, item, event.getClickedBlock());
            return;
        }
        if (action != Action.RIGHT_CLICK_BLOCK && action != Action.RIGHT_CLICK_AIR) return;
        if (binder && action == Action.RIGHT_CLICK_BLOCK && !event.isCancelled() && event.getClickedBlock() != null
                && !player.isSneaking()) {
            var start = runtime.binderSelections().take(player.getUniqueId());
            if (start != null) {
                event.setCancelled(true);
                bindSelection(player, item, start, event.getClickedBlock());
                return;
            }
        }

        if (runtime.items().isHandheldMic(item)) {
            var offhand = player.getInventory().getItemInOffHand();
            if (runtime.items().isStageBinder(offhand)) {
                event.setCancelled(true);
                handleHandheldBinder(player, item, offhand);
                return;
            }
            if (action == Action.RIGHT_CLICK_AIR || !isInteractiveMonoBlock(event.getClickedBlock())) {
                event.setCancelled(true);
                var result = runtime.microphones().interactHandheld(player, item, player.isSneaking());
                runtime.message(player, result.messageKey(), result.micName(), result.stageName());
                return;
            }
        }

        if (binder && runtime.items().isHandheldMic(player.getInventory().getItemInOffHand())
                && (action == Action.RIGHT_CLICK_AIR || !isInteractiveMonoBlock(event.getClickedBlock()))) {
            event.setCancelled(true);
            handleHandheldBinder(player, player.getInventory().getItemInOffHand(), item);
            return;
        }

        if (event.isCancelled() || event.getClickedBlock() == null || action != Action.RIGHT_CLICK_BLOCK) return;

        if (runtime.items().isWrench(item)) {
            var block = event.getClickedBlock();
            var record = runtime.world().at(block);
            if (record == null && runtime.items().blockKind(block.getType()) != null) {
                var bk = runtime.items().blockKind(block.getType());
                if (!bk.isRoomSpeaker() && !canBuild(player)) { event.setCancelled(true); return; }
                try {
                    record = runtime.world().adoptBlock(block, runtime.settings().fixtureLimit());
                } catch (IllegalArgumentException error) {
                    event.setCancelled(true);
                    runtime.message(player, error.getMessage());
                    return;
                }
            }
            if (record == null) return;
            event.setCancelled(true);
            if (!record.type().isRoomSpeaker() && !canBuild(player)) return;
            if (record.type().isSpeaker()) {
                if (player.isSneaking()) {
                    var next = runtime.fixtures().toggleSpeakerEnabled(record.id);
                    runtime.changed();
                    runtime.message(player, next.enabled() ? "speaker_enabled" : "speaker_muted", record.name);
                } else {
                    var next = runtime.fixtures().cycleSpeakerChannel(record.id);
                    runtime.changed();
                    runtime.message(player, "speaker_channel_" + next.channel().serialized(), record.name);
                }
                return;
            }
            if (record.type().isMicStand()) {
                var cur = record.micState();
                if (player.isSneaking()) {
                    var next = runtime.fixtures().setMicStand(record.id, cur.withLocked(!cur.locked(), cur.revision()));
                    runtime.changed();
                    runtime.message(player, next.locked() ? "mic_stand_locked" : "mic_stand_unlocked", record.name);
                } else {
                    var next = runtime.fixtures().setMicStand(record.id, cur.withEnabled(!cur.enabled(), cur.revision()));
                    runtime.changed();
                    runtime.message(player, next.enabled() ? "mic_stand_enabled" : "mic_stand_muted", record.name);
                }
                return;
            }
            if (!record.type().supportsMount()) {
                runtime.message(player, "orientation_unsupported");
                return;
            }
            if (record.type() == FixtureKind.TRUSS_CORNER) {
                if (player.isSneaking()) {
                    String nextFacing = runtime.world().rotateFacing(record);
                    if (nextFacing != null) runtime.message(player, "corner_rotated", record.name, nextFacing);
                } else {
                    String nextMount = nextMount(record.mount);
                    runtime.world().setPlacement(record, nextMount, null);
                    runtime.message(player, "mount_" + nextMount, record.name);
                }
                return;
            }
            if (player.isSneaking()) {
                if (record.type() == FixtureKind.LINE) {
                    String nextSlot = switch (record.slot == null ? "bottom" : record.slot) {
                        case "bottom" -> "middle";
                        case "middle" -> "top";
                        default -> "bottom";
                    };
                    runtime.world().setPlacement(record, null, nextSlot);
                    runtime.message(player, "slot_" + nextSlot, record.name);
                } else {
                    String nextMount = nextMount(record.mount);
                    runtime.world().setPlacement(record, nextMount, null);
                    runtime.message(player, "mount_" + nextMount, record.name);
                }
            } else if (record.type().supportsVertical()) {
                runtime.world().toggleVertical(record);
                runtime.message(player, record.vertical ? "orientation_vertical" : "orientation_horizontal", record.name);
            } else {
                String nextMount = nextMount(record.mount);
                runtime.world().setPlacement(record, nextMount, null);
                runtime.message(player, "mount_" + nextMount, record.name);
            }
            return;
        }

        if (binder) {
            var block = event.getClickedBlock();
            var record = runtime.world().at(block);
            if (record == null && runtime.items().blockKind(block.getType()) != null) {
                if (!canBuild(player)) { event.setCancelled(true); return; }
                try {
                    record = runtime.world().adoptBlock(block, runtime.settings().fixtureLimit());
                } catch (IllegalArgumentException error) {
                    event.setCancelled(true);
                    runtime.message(player, error.getMessage());
                    return;
                }
            }
            if (record == null) return;
            event.setCancelled(true);
            handleStageBinder(player, item, record);
            return;
        }

        if (item != null && item.getType() == Material.PAPER) {
            var kind = runtime.items().kind(item);
            if (kind == null) return;
            event.setCancelled(true);
            placeLegacyPaper(player, item, kind, event.getClickedBlock(), event.getBlockFace());
            return;
        }

        var clickedBlock = event.getClickedBlock();
        var clickedKind = runtime.items().blockKind(clickedBlock.getType());
        var clickedRecord = runtime.world().at(clickedBlock);
        if (clickedRecord == null && clickedKind != null && (clickedKind.isRoomSpeaker() || clickedKind.isMicStand())) {
            try {
                clickedRecord = runtime.world().adoptBlock(clickedBlock, runtime.settings().fixtureLimit());
            } catch (IllegalArgumentException ignored) {
                return;
            }
        }
        if (clickedRecord != null && clickedRecord.type().isMicStand()) {
            event.setCancelled(true);
            var res = runtime.microphones().interactStand(player, clickedRecord, player.isSneaking());
            runtime.message(player, res.messageKey(), res.arg());
            return;
        }
        if (clickedRecord != null && clickedRecord.type().isRoomSpeaker()
                && (item == null || item.getType().isAir() || !item.getType().isBlock())) {
            event.setCancelled(true);
            if (player.isSneaking()) {
                var next = runtime.fixtures().cycleSpeakerChannel(clickedRecord.id);
                runtime.changed();
                runtime.message(player, "speaker_channel_" + next.channel().serialized(), clickedRecord.name);
            } else {
                var next = runtime.fixtures().toggleSpeakerEnabled(clickedRecord.id);
                runtime.changed();
                runtime.message(player, next.enabled() ? "speaker_enabled" : "speaker_muted", clickedRecord.name);
            }
        }
    }

    private void startSelection(Player player, ItemStack item, Block block) {
        runtime.binderSelections().take(player.getUniqueId());
        if (player.isSneaking()) {
            runtime.message(player, "binder_area_cancel");
            return;
        }
        if (!canBuild(player)) return;
        Stage target = runtime.stages().find(runtime.items().stageBinderTargetId(item));
        if (target == null) {
            runtime.message(player, "stage_binder_invalid");
            return;
        }
        runtime.items().refreshStageBinderMeta(item, target);
        runtime.binderSelections().start(player.getUniqueId(), new BinderSelections.Corner(
                block.getWorld().getUID(), target.id(), block.getX(), block.getY(), block.getZ()));
        runtime.message(player, "binder_area_start", target.name(), block.getX(), block.getY(), block.getZ());
    }

    private void bindSelection(Player player, ItemStack item, BinderSelections.Corner start, Block end) {
        if (!canBuild(player)) return;
        Stage target = runtime.stages().find(runtime.items().stageBinderTargetId(item));
        if (target == null) {
            runtime.message(player, "stage_binder_invalid");
            return;
        }
        var world = end.getWorld();
        if (!world.getUID().equals(start.world()) || !target.id().equals(start.stage())) {
            runtime.message(player, "binder_area_mismatch");
            return;
        }
        var area = FixtureArea.between(world.getKey().toString(), start.x(), start.y(), start.z(),
                end.getX(), end.getY(), end.getZ());
        try {
            var result = runtime.world().bindArea(world, area, target.id().toString(), runtime.settings().fixtureLimit());
            if (result.changed() == 0 && result.alreadyBound() == 0) {
                runtime.message(player, "binder_area_empty");
                return;
            }
            runtime.message(player, "binder_area_done", target.name(), result.changed(), result.bound(),
                    result.transferred(), result.alreadyBound());
        } catch (IllegalArgumentException error) {
            runtime.message(player, error.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void changeSlot(PlayerItemHeldEvent event) {
        runtime.binderSelections().take(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void swapHands(PlayerSwapHandItemsEvent event) {
        runtime.binderSelections().take(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void death(PlayerDeathEvent event) {
        runtime.binderSelections().take(event.getEntity().getUniqueId());
    }

    private boolean isInteractiveMonoBlock(Block block) {
        if (block == null) return false;
        var kind = runtime.items().blockKind(block.getType());
        if (kind != null && (kind.isMicStand() || kind.isRoomSpeaker())) return true;
        var rec = runtime.world().at(block);
        return rec != null && (rec.type().isMicStand() || rec.type().isRoomSpeaker());
    }

    private void handleHandheldBinder(Player player, ItemStack micItem, ItemStack binderItem) {
        if (!canBuild(player)) return;
        var rec = runtime.microphones().ensureHandheldForItem(micItem, "");
        if (player.isSneaking()) {
            if (rec.stageId == null || rec.stageId.isEmpty()) {
                runtime.message(player, "stage_unbind_empty", rec.name);
                return;
            }
            Stage prev = runtime.stages().find(rec.stageId);
            String prevName = prev != null ? prev.name() : rec.stageId;
            runtime.microphones().bindHandheld(rec.id, "", micItem);
            runtime.message(player, "stage_unbound_mic", rec.name, prevName);
            return;
        }
        String targetStageId = runtime.items().stageBinderTargetId(binderItem);
        Stage target = runtime.stages().find(targetStageId);
        if (target == null) {
            runtime.message(player, "stage_binder_invalid");
            return;
        }
        runtime.items().refreshStageBinderMeta(binderItem, target);
        String prevId = rec.stageId == null ? "" : rec.stageId;
        if (target.id().toString().equals(prevId)) {
            runtime.message(player, "stage_already_bound", rec.name, target.name());
            return;
        }
        runtime.microphones().bindHandheld(rec.id, target.id().toString(), micItem);
        if (prevId.isEmpty()) {
            runtime.message(player, "stage_bound", rec.name, target.name());
        } else {
            Stage prev = runtime.stages().find(prevId);
            runtime.message(player, "stage_transferred", rec.name, prev != null ? prev.name() : prevId, target.name());
        }
    }

    private static String nextMount(String current) {
        return switch (current == null ? "floor" : current) {
            case "floor" -> "wall";
            case "wall" -> "ceiling";
            default -> "floor";
        };
    }

    private void placeLegacyPaper(Player player, ItemStack item, FixtureKind kind, Block clicked, BlockFace face) {
        if (!canBuild(player)) return;
        String facing = switch (Math.floorMod(Math.round(player.getLocation().getYaw() / 90), 4)) {
            case 0 -> "north"; case 1 -> "east"; case 2 -> "south"; default -> "west";
        };
        try {
            boolean placed = runtime.world().place(clicked.getRelative(face), kind, facing, runtime.settings().fixtureLimit());
            if (placed && player.getGameMode() != GameMode.CREATIVE) item.setAmount(item.getAmount() - 1);
        } catch (IllegalArgumentException error) {
            runtime.message(player, error.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        for (var block : event.getBlocks()) {
            if (runtime.items().blockKind(block.getType()) != null || runtime.world().at(block) != null) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        for (var block : event.getBlocks()) {
            if (runtime.items().blockKind(block.getType()) != null || runtime.world().at(block) != null) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(b -> runtime.items().blockKind(b.getType()) != null || runtime.world().at(b) != null);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(b -> runtime.items().blockKind(b.getType()) != null || runtime.world().at(b) != null);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void attach(PlayerInteractAtEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || !(event.getRightClicked() instanceof Interaction target)) return;
        var record = runtime.world().owner(target);
        if (record == null) return;
        var player = event.getPlayer();
        var item = player.getInventory().getItemInMainHand();
        if (runtime.items().isWrench(item)) {
            event.setCancelled(true);
            if (!canBuild(player)) return;
            if (!record.type().supportsVertical()) {
                runtime.message(player, "orientation_unsupported");
                return;
            }
            runtime.world().toggleVertical(record);
            runtime.message(player, record.vertical ? "orientation_vertical" : "orientation_horizontal", record.name);
        } else if (runtime.items().isStageBinder(item)) {
            event.setCancelled(true);
            handleStageBinder(player, item, record);
        }
    }

    private void handleStageBinder(Player player, ItemStack item, FixtureRecord record) {
        if (!canBuild(player)) return;
        if (!record.type().isControllable()) {
            runtime.message(player, "stage_bind_unsupported");
            return;
        }
        if (player.isSneaking()) {
            String prevId = runtime.fixtures().unbindFixture(record.id);
            if (prevId.isEmpty()) {
                runtime.message(player, "stage_unbind_empty", record.name);
            } else {
                Stage prevStage = runtime.stages().find(prevId);
                String prevName = prevStage != null ? prevStage.name() : prevId;
                runtime.changed();
                String unbindKey = record.type().isSpeaker() ? "stage_unbound_speaker"
                        : (record.type().isMicStand() ? "stage_unbound_mic" : "stage_unbound");
                runtime.message(player, unbindKey, record.name, prevName);
            }
            return;
        }
        String targetStageId = runtime.items().stageBinderTargetId(item);
        Stage target = runtime.stages().find(targetStageId);
        if (target == null) {
            runtime.message(player, "stage_binder_invalid");
            return;
        }
        runtime.items().refreshStageBinderMeta(item, target);
        var outcome = runtime.fixtures().bindStage(record.id, target.id().toString());
        switch (outcome.status()) {
            case ALREADY_BOUND -> runtime.message(player, "stage_already_bound", record.name, target.name());
            case TRANSFERRED -> {
                Stage prevStage = runtime.stages().find(outcome.previousStageId());
                String prevName = prevStage != null ? prevStage.name() : outcome.previousStageId();
                runtime.changed();
                runtime.message(player, "stage_transferred", record.name, prevName, target.name());
            }
            case BOUND -> {
                runtime.changed();
                runtime.message(player, "stage_bound", record.name, target.name());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void attack(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Interaction target) || !(event.getDamager() instanceof Player player)) return;
        var record = runtime.world().owner(target);
        if (record == null) return;
        event.setCancelled(true);
        if (runtime.items().isStageBinder(player.getInventory().getItemInMainHand())) return;
        if (canBuild(player)) runtime.world().remove(record, target.getLocation(), player.getGameMode() != GameMode.CREATIVE);
    }

    private boolean canBuild(Player player) {
        if (player.hasPermission("monokit.build")) return true;
        runtime.message(player, "denied");
        return false;
    }

    @EventHandler public void load(ChunkLoadEvent event) { if (event.getChunk().isEntitiesLoaded()) afterLoad(event.getChunk()); }
    @EventHandler public void entitiesLoaded(EntitiesLoadEvent event) { afterLoad(event.getChunk()); }

    private void afterLoad(Chunk chunk) {
        var worldId = chunk.getWorld().getUID();
        int x = chunk.getX(), z = chunk.getZ();
        scheduler.later(chunk, () -> {
            var world = Bukkit.getWorld(worldId);
            if (world != null && world.isChunkLoaded(x, z)) runtime.world().load(world.getChunkAt(x, z));
        });
    }

    @EventHandler public void unload(ChunkUnloadEvent event) { runtime.world().unload(event.getChunk()); }
}
