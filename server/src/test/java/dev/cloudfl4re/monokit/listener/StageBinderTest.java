package dev.cloudfl4re.monokit.listener;

import dev.cloudfl4re.monokit.config.ServerSettings;
import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.model.HandheldMicRecord;
import dev.cloudfl4re.monokit.persistence.ShowDocument;
import dev.cloudfl4re.monokit.server.ServerRuntime;
import dev.cloudfl4re.monokit.service.BinderSelections;
import dev.cloudfl4re.monokit.service.FixtureItems;
import dev.cloudfl4re.monokit.service.FixtureManager;
import dev.cloudfl4re.monokit.service.FixtureWorld;
import dev.cloudfl4re.monokit.service.MicrophoneManager;
import dev.cloudfl4re.monokit.service.StageManager;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StageBinderTest {
    private final ServerRuntime runtime = mock(ServerRuntime.class);
    private final FixtureListener listener = new FixtureListener(runtime, null);
    private final ShowDocument document = new ShowDocument();
    private final FixtureManager fixtures = new FixtureManager(document);
    private final StageManager stages = new StageManager(document, fixtures, null, null);
    private final FixtureItems items = mock(FixtureItems.class);
    private final ItemStack binder = mock(ItemStack.class);
    private final BinderSelections selections = new BinderSelections();
    private final String stage = stages.create("主舞台").id().toString();
    private final Player player = mock(Player.class);
    private final World world = mock(World.class);
    private final String dimension = "minecraft:overworld";

    @BeforeEach
    void setup() {
        var inventory = mock(PlayerInventory.class);
        when(inventory.getItemInMainHand()).thenReturn(binder);
        when(player.getInventory()).thenReturn(inventory);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.hasPermission("monokit.build")).thenReturn(true);
        when(world.getUID()).thenReturn(UUID.randomUUID());
        when(world.getKey()).thenReturn(NamespacedKey.minecraft("overworld"));
        when(runtime.world()).thenReturn(new FixtureWorld(fixtures, items, runtime::changed));
        when(runtime.fixtures()).thenReturn(fixtures);
        when(runtime.stages()).thenReturn(stages);
        when(runtime.binderSelections()).thenReturn(selections);
        when(runtime.settings()).thenReturn(new ServerSettings.Snapshot("", 0, "", "", 0, "", 0, 128, 256));
        when(runtime.items()).thenReturn(items);
        when(items.isStageBinder(binder)).thenReturn(true);
        when(items.stageBinderTargetId(binder)).thenReturn(stage);
    }

    private Block block(int x) {
        var block = mock(Block.class);
        when(block.getWorld()).thenReturn(world);
        when(block.getX()).thenReturn(x);
        when(block.getY()).thenReturn(64);
        return block;
    }

    private void click(Action action, int x) {
        var event = mock(PlayerInteractEvent.class);
        var block = block(x);
        when(event.getHand()).thenReturn(EquipmentSlot.HAND);
        when(event.getPlayer()).thenReturn(player);
        when(event.getClickedBlock()).thenReturn(block);
        when(event.getItem()).thenReturn(binder);
        when(event.getAction()).thenReturn(action);
        listener.interact(event);
        verify(event).setCancelled(true);
    }

    @Test
    void protectsCornersAndBindsOnceThenReturnsToSingleDevice() {
        var a = fixtures.add(FixtureKind.Q7, dimension, -1, 64, 0, "north", 256);
        var b = fixtures.add(FixtureKind.SPEAKER, dimension, 1, 64, 0, "north", 256);
        click(Action.LEFT_CLICK_BLOCK, 2);
        var damage = mock(BlockBreakEvent.class);
        when(damage.getPlayer()).thenReturn(player);
        listener.onBlockBreak(damage);
        verify(damage).setCancelled(true);
        click(Action.RIGHT_CLICK_BLOCK, -2);
        assertEquals(stage, a.stageId);
        assertEquals(stage, b.stageId);
        verify(runtime).changed();
        verify(world, never()).getChunkAt(anyInt(), anyInt());
        when(player.isSneaking()).thenReturn(true);
        click(Action.RIGHT_CLICK_BLOCK, 1);
        assertEquals("", b.stageId);
        when(player.isSneaking()).thenReturn(false);
        click(Action.RIGHT_CLICK_BLOCK, 1);
        assertEquals(stage, b.stageId);
        verify(runtime, times(3)).changed();
    }

    @Test
    void rejectsChangedStageWorldOrPermissionAndSupportsCancellation() {
        var lamp = fixtures.add(FixtureKind.PROFILE, dimension, 0, 64, 0, "north", 256);
        click(Action.LEFT_CLICK_BLOCK, -1);
        when(world.getUID()).thenReturn(UUID.randomUUID());
        click(Action.RIGHT_CLICK_BLOCK, 1);
        click(Action.LEFT_CLICK_BLOCK, -1);
        when(items.stageBinderTargetId(binder)).thenReturn(stages.create("副舞台").id().toString());
        click(Action.RIGHT_CLICK_BLOCK, 1);
        click(Action.LEFT_CLICK_BLOCK, -1);
        when(player.hasPermission("monokit.build")).thenReturn(false);
        click(Action.RIGHT_CLICK_BLOCK, 1);
        when(player.hasPermission("monokit.build")).thenReturn(true);
        click(Action.LEFT_CLICK_BLOCK, -1);
        when(player.isSneaking()).thenReturn(true);
        click(Action.LEFT_CLICK_BLOCK, 1);
        assertNull(selections.take(player.getUniqueId()));
        when(player.isSneaking()).thenReturn(false);
        click(Action.LEFT_CLICK_BLOCK, -1);
        listener.changeSlot(new PlayerItemHeldEvent(player, 0, 1));
        assertNull(selections.take(player.getUniqueId()));
        click(Action.LEFT_CLICK_BLOCK, -1);
        click(Action.RIGHT_CLICK_BLOCK, 30_000_000);
        verify(runtime).message(player, "binder_area_large");
        verify(runtime, never()).changed();
        assertEquals("", lamp.stageId);
    }

    @Test
    void preservesHandheldBindingWithBinderInEitherHand() {
        var microphones = mock(MicrophoneManager.class);
        var microphone = mock(ItemStack.class);
        var record = new HandheldMicRecord(UUID.randomUUID(), "Mic", "", null);
        when(runtime.microphones()).thenReturn(microphones);
        when(items.isHandheldMic(microphone)).thenReturn(true);
        when(microphones.ensureHandheldForItem(microphone, "")).thenReturn(record);
        var event = mock(PlayerInteractEvent.class);
        when(event.getPlayer()).thenReturn(player);
        when(event.getHand()).thenReturn(EquipmentSlot.HAND);
        when(event.getAction()).thenReturn(Action.RIGHT_CLICK_AIR);
        when(event.getItem()).thenReturn(microphone, binder);
        when(player.getInventory().getItemInOffHand()).thenReturn(binder, microphone);
        listener.interact(event);
        listener.interact(event);
        verify(microphones, times(2)).bindHandheld(record.id, stage, microphone);
        verify(event, times(2)).setCancelled(true);
    }

    @Test
    void ignoresDeniedClicksOffhandAndStaleTargets() {
        var event = mock(PlayerInteractEvent.class);
        var corner = block(1);
        when(event.getPlayer()).thenReturn(player);
        when(event.getItem()).thenReturn(binder);
        when(event.getAction()).thenReturn(Action.LEFT_CLICK_BLOCK);
        when(event.getClickedBlock()).thenReturn(corner);
        when(event.getHand()).thenReturn(EquipmentSlot.OFF_HAND, EquipmentSlot.HAND);
        listener.interact(event);
        when(event.isCancelled()).thenReturn(true);
        listener.interact(event);
        assertNull(selections.take(player.getUniqueId()));
        click(Action.LEFT_CLICK_BLOCK, 0);
        when(items.stageBinderTargetId(binder)).thenReturn("");
        click(Action.RIGHT_CLICK_BLOCK, 1);
        verify(runtime).message(player, "stage_binder_invalid");
        assertNull(selections.take(player.getUniqueId()));
        click(Action.LEFT_CLICK_BLOCK, 0);
        assertNull(selections.take(player.getUniqueId()));
        verify(runtime, never()).changed();
    }

    @Test
    void adoptsUnregisteredLoadedSpeakerByItsTopCellWithoutWalkingTheVolume() {
        var chunk = mock(Chunk.class);
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        when(world.getChunkAt(0, 0)).thenReturn(chunk);
        var speaker = block(1);
        when(speaker.getY()).thenReturn(60);
        when(speaker.getType()).thenReturn(Material.STONE);
        when(items.blockKind(Material.STONE)).thenReturn(FixtureKind.LONG_SPEAKER);
        var data = mock(BlockData.class);
        when(speaker.getBlockData()).thenReturn(data);
        when(data.getAsString()).thenReturn("monokit:long_speaker[facing=south,mount=floor,part=0]");
        var state = mock(BlockState.class);
        when(state.getBlock()).thenReturn(speaker);
        when(chunk.getTileEntities(any(), eq(false))).thenAnswer(invocation -> {
            Predicate<Block> filter = invocation.getArgument(0);
            return filter.test(speaker) ? List.of(state) : List.of();
        });
        for (int i = 0; i < 2; i++) {
            click(Action.LEFT_CLICK_BLOCK, 0);
            click(Action.RIGHT_CLICK_BLOCK, 15);
        }
        assertEquals(1, fixtures.allSpeakers().size());
        assertEquals(stage, fixtures.at(dimension, 1, 64, 0).stageId);
        verify(runtime).changed();
        verify(world, never()).getBlockAt(anyInt(), anyInt(), anyInt());
        fixtures.remove(fixtures.at(dimension, 1, 60, 0).id);
        assertNull(fixtures.at(dimension, 1, 64, 0));
        assertTrue(fixtures.allSpeakers().isEmpty());
    }
}
