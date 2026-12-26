package dev.cloudfl4re.monokit.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.cloudfl4re.monokit.config.ServerSettings;
import dev.cloudfl4re.monokit.model.FixtureArea;
import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.network.PluginWire;
import dev.cloudfl4re.monokit.network.UdpServer;
import dev.cloudfl4re.monokit.network.UdpSession;
import dev.cloudfl4re.monokit.persistence.ShowDocument;
import dev.cloudfl4re.monokit.service.FixtureManager;
import dev.cloudfl4re.monokit.service.MicrophoneManager;
import dev.cloudfl4re.monokit.service.StageManager;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SubscriptionManagerTest {
    private static final String WORLD = "minecraft:overworld";
    private final ShowDocument document = new ShowDocument();
    private final FixtureManager fixtures = new FixtureManager(document);
    private final StageManager stages = new StageManager(document, fixtures, null, null);
    private final MicrophoneManager microphones = spy(new MicrophoneManager(document, fixtures, stages, null, null, null, null));
    private final UdpServer udp = mock(UdpServer.class);
    private final SubscriptionManager subscriptions = new SubscriptionManager(null, udp, fixtures, microphones);
    private final ServerSettings.Snapshot settings = new ServerSettings.Snapshot("", 0, "", "", 0, "", 0, 128, 256);

    private Player login(UdpSession session) {
        var player = mock(Player.class);
        var world = mock(World.class);
        when(world.getKey()).thenReturn(NamespacedKey.minecraft("overworld"));
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenReturn(new Location(world, 0, 64, 0));
        when(player.isOnline()).thenReturn(true);
        when(player.getListeningPluginChannels()).thenReturn(Set.of(PluginWire.CHANNEL));
        when(player.getUniqueId()).thenReturn(session.playerId);
        when(player.getName()).thenReturn(session.playerName);
        when(udp.create(session.playerId, session.playerName)).thenReturn(session);
        subscriptions.login(player, settings);
        return player;
    }

    @Test
    void sharesSnapshotsOnlyWithinOneTickAndKeepsExternalFilters() {
        var first = new UdpSession(UUID.randomUUID(), "first");
        var second = new UdpSession(UUID.randomUUID(), "second");
        var desktop = new UdpSession(UUID.randomUUID(), "desktop");
        var players = List.of(login(first), login(second));
        var light = fixtures.add(FixtureKind.Q7, WORLD, 0, 64, 0, "north", 256);
        light.loaded = true;
        var remote = fixtures.add(FixtureKind.LINE, WORLD, 400, 64, 0, "north", 256);
        light.stageId = remote.stageId = "target";
        fixtures.add(FixtureKind.LINE, WORLD, 401, 64, 0, "north", 256);
        fixtures.add(FixtureKind.LINE, "minecraft:the_nether", 0, 64, 0, "north", 256).stageId = "target";
        when(udp.createExternal("desktop")).thenReturn(desktop);
        subscriptions.subscribeExternal("session", "desktop", "target", WORLD, settings);
        assertEquals(2, desktop.updates.size());
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getOnlinePlayers).thenReturn(players);
            subscriptions.update(128);
            assertEquals(1, first.updates.size());
            var update = first.updates.getFirst();
            assertSame(update, second.updates.getFirst());
            assertSame(update, desktop.updates.getFirst());
            assertEquals(2, desktop.updates.size());
            assertEquals(remote.id, desktop.updates.getLast().id());
            verify(microphones).views();
            fixtures.bindStage(light.id, "different");
            subscriptions.update(128);
            verify(microphones, times(2)).views();
            assertTrue(first.updates.getFirst().state().revision() > update.state().revision());
            assertEquals(1, desktop.updates.size());
            assertEquals(remote.id, desktop.updates.getFirst().id());
        }
    }

    @Test
    void pagesBatchChangesPreservesRoomSpeakerFeedbackAndSkipsUnchangedEntries() {
        var player = login(new UdpSession(UUID.randomUUID(), "viewer"));
        var messages = new ArrayList<JsonObject>();
        doAnswer(invocation -> {
            byte[] data = invocation.getArgument(2);
            int start = 0;
            while (data[start++] < 0) {}
            var message = JsonParser.parseString(new String(data, start, data.length - start, StandardCharsets.UTF_8)).getAsJsonObject();
            if (Set.of("speaker", "speakers", "mic", "mics").contains(message.get("type").getAsString())) messages.add(message);
            return null;
        }).when(player).sendPluginMessage(isNull(), eq(PluginWire.CHANNEL), any(byte[].class));
        for (int x = 0; x < 25; x++) {
            fixtures.add(FixtureKind.STACK_SPEAKER, WORLD, x, 64, 0, "north", 256).loaded = true;
            fixtures.add(FixtureKind.MIC_STAND, WORLD, x, 64, 1, "north", 256).loaded = true;
        }
        var room = fixtures.add(FixtureKind.SPEAKER, WORLD, 25, 64, 0, "north", 256);
        room.loaded = true;
        try (var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getOnlinePlayers).thenReturn(List.of(player));
            subscriptions.update(128);
            messages.clear();
            fixtures.bindArea(FixtureArea.between(WORLD, 0, 64, 0, 25, 64, 1), "target", List.of(), 256);
            subscriptions.update(128);
            assertEquals(List.of("speaker", "speakers", "speakers", "mics", "mics"),
                    messages.stream().map(m -> m.get("type").getAsString()).toList());
            assertEquals(room.id.toString(), messages.getFirst().get("id").getAsString());
            for (int index : List.of(1, 3)) {
                var first = messages.get(index);
                var last = messages.get(index + 1);
                assertEquals(first.get("generation"), last.get("generation"));
                assertTrue(first.get("reset").getAsBoolean());
                assertFalse(last.get("reset").getAsBoolean());
                assertFalse(first.get("last").getAsBoolean());
                assertTrue(last.get("last").getAsBoolean());
                assertEquals(24, first.getAsJsonArray("entries").size());
                assertEquals(index == 1 ? 2 : 1, last.getAsJsonArray("entries").size());
            }
            messages.clear();
            subscriptions.update(128);
            assertTrue(messages.isEmpty());
        }
    }
}
