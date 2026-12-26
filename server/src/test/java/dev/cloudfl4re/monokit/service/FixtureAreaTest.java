package dev.cloudfl4re.monokit.service;

import dev.cloudfl4re.monokit.model.FixtureArea;
import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.model.FixtureRecord;
import dev.cloudfl4re.monokit.model.Stage;
import dev.cloudfl4re.monokit.persistence.ShowDocument;
import dev.cloudfl4re.monokit.persistence.ShowStorage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class FixtureAreaTest {
    private static final String WORLD = "minecraft:overworld";
    private final ShowDocument document = new ShowDocument();
    private final String target = stage("target");
    private final String source = stage("source");
    private final FixtureManager fixtures = new FixtureManager(document);

    private String stage(String name) {
        var stage = new Stage(UUID.randomUUID(), name, 0);
        document.stages.add(stage);
        return stage.id().toString();
    }

    @Test
    void selectsOnlyControllablePlacementsAndPersistsBindings(@TempDir Path directory) throws IOException {
        for (var kind : FixtureKind.values()) {
            fixtures.add(kind, WORLD, kind.ordinal() * 8, 64, 0, "north", 256);
        }
        var area = FixtureArea.between(WORLD, 200, 70, 1, 0, 64, 0);
        long before = fixtures.revision();
        var result = fixtures.bindArea(area, target, List.of(), 256);
        assertEquals(10, result.bound());
        assertEquals(10, result.changed());
        var storage = new ShowStorage(directory);
        storage.save(storage.encode(document));
        var restored = new FixtureManager(storage.load());
        for (var device : fixtures.placements()) {
            var kind = device.type();
            String expected = kind.isTruss() || kind.isHandheldMic() ? "" : target;
            assertEquals(expected, restored.placement(device.id).stageId, kind.name());
            if (kind.emitsLight()) assertTrue(device.state.revision() > before);
            if (kind.isSpeaker()) assertTrue(device.speakerState().revision() > before);
            if (kind.isMicStand()) assertTrue(device.micState().revision() > before);
        }
    }

    @Test
    void includesAnyPartOnceWithReversedCornersAndSkipsOtherWorlds() {
        var speaker = fixtures.add(FixtureKind.LONG_SPEAKER, WORLD, -16, 68, -1, "north", false, "ceiling", "bottom", 256);
        var stand = fixtures.add(FixtureKind.MIC_STAND, WORLD, -2, 62, 4, "north", 256);
        var outside = fixtures.add(FixtureKind.LINE, WORLD, -2, 65, 4, "north", 256);
        var other = fixtures.add(FixtureKind.Q7, "minecraft:the_nether", -2, 64, 4, "north", 256);
        var area = FixtureArea.between(WORLD, -2, 64, 4, -16, 63, -1);
        assertEquals(2, fixtures.bindArea(area, target, List.of(), 256).changed());
        assertEquals(target, speaker.stageId);
        assertEquals(target, stand.stageId);
        assertEquals("", outside.stageId);
        assertEquals("", other.stageId);
        var wholeSpeaker = FixtureArea.between(WORLD, -16, 64, -1, -16, 68, -1);
        long before = fixtures.revision();
        assertEquals(1, fixtures.bindArea(wholeSpeaker, target, List.of(), 256).alreadyBound());
        var empty = FixtureArea.between(WORLD, 0, 63, 0, 0, 63, 0);
        assertEquals(0, fixtures.bindArea(empty, target, List.of(), 256).changed());
        assertEquals(before, fixtures.revision());
    }

    @Test
    void transfersSingleBoundLightAndLeavesExistingTargetCueAlone() {
        var moving = fixtures.add(FixtureKind.Q7, WORLD, 0, 64, 0, "north", 256);
        var staying = fixtures.add(FixtureKind.Q7, WORLD, 1, 64, 0, "north", 256);
        assertEquals(FixtureManager.BindStatus.BOUND, fixtures.bindStage(moving.id, source).status());
        fixtures.bindStage(staying.id, target);
        fixtures.updateController(source, "q7", c -> c.withCarousel(true, 5, List.of(moving.id)));
        moving.setState(moving.state.withEnabled(true, moving.state.revision()));
        moving.showCue = moving.showOutput = moving.state;
        staying.showCue = staying.state;
        var area = FixtureArea.between(WORLD, 0, 64, 0, 1, 64, 0);
        var result = fixtures.bindArea(area, target, List.of(), 256);
        assertEquals(1, result.transferred());
        assertEquals(1, result.alreadyBound());
        assertEquals(1, result.changed());
        assertNull(moving.showCue);
        assertNull(moving.showOutput);
        assertNotNull(staying.showCue);
        assertEquals(1, staying.seq);
        assertTrue(fixtures.controller(source, "q7").carouselMembers().isEmpty());
        assertEquals(FixtureManager.BindStatus.ALREADY_BOUND, fixtures.bindStage(moving.id, target).status());
        assertTrue(moving.state.enabled());
        assertEquals(target, fixtures.unbindFixture(moving.id));
        assertFalse(moving.state.enabled());
        assertEquals(0, staying.seq);
    }

    @Test
    void rejectsOverlappingCandidatesBeforeMutatingPlacements() {
        var first = FixtureManager.createPlacement(FixtureKind.MIC_STAND, WORLD, 1, 64, 0, "north", false, "floor", "bottom");
        var second = FixtureManager.createPlacement(FixtureKind.Q7, WORLD, 1, 65, 0, "north", false, "floor", "bottom");
        var area = FixtureArea.between(WORLD, 1, 64, 0, 1, 65, 0);
        var error = assertThrows(IllegalArgumentException.class,
                () -> fixtures.bindArea(area, target, List.of(first, second), 256));
        assertEquals("occupied", error.getMessage());
        assertTrue(fixtures.controllable().isEmpty());
        assertNull(fixtures.at(WORLD, 1, 64, 0));
    }

    @Test
    void checksCapacityBeforeAdoptingOrTransferring() {
        var light = fixtures.add(FixtureKind.LASER, WORLD, 0, 64, 0, "north", 1);
        fixtures.bindStage(light.id, source);
        var stand = FixtureManager.createPlacement(FixtureKind.MIC_STAND, WORLD, 1, 64, 0, "north", false, "floor", "bottom");
        var area = FixtureArea.between(WORLD, 0, 64, 0, 1, 64, 0);
        long before = fixtures.revision();
        var error = assertThrows(IllegalArgumentException.class, () -> fixtures.bindArea(area, target, List.of(stand), 1));
        assertEquals("fixture_limit", error.getMessage());
        assertEquals(before, fixtures.revision());
        assertEquals(source, light.stageId);
        assertNull(fixtures.placement(stand.id));
        assertEquals(1, document.fixtures.size());
        var result = fixtures.bindArea(area, target, List.of(stand), 2);
        assertEquals(1, result.bound());
        assertEquals(1, result.transferred());
        assertEquals(2, document.fixtures.size());
        assertEquals(target, fixtures.placement(stand.id).stageId);
        assertEquals(2, fixtures.bindArea(area, source, List.of(), 1).changed());
    }
}
