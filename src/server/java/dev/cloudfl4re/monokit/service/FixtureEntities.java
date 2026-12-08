package dev.cloudfl4re.monokit.service;

import dev.cloudfl4re.monokit.model.FixtureFootprint;
import dev.cloudfl4re.monokit.model.FixtureOptics;
import dev.cloudfl4re.monokit.model.FixtureRecord;
import java.util.HashSet;
import java.util.UUID;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.persistence.PersistentDataType;

final class FixtureEntities {
    private final FixtureManager fixtures;
    private final FixtureItems items;

    FixtureEntities(FixtureManager fixtures, FixtureItems items) {
        this.fixtures = fixtures;
        this.items = items;
    }

    ItemDisplay display(FixtureRecord record, World world) {
        var at = new Location(world, record.x + .5, record.y + .5, record.z + .5,
                (float) FixtureOptics.yaw(record.facing, 180), 0);
        return world.spawn(at, ItemDisplay.class, entity -> {
            entity.setItemStack(items.display(record.type(), record.id, record.vertical));
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            entity.setViewRange(4);
            int size = record.type().emitsLight() ? 2 : 8;
            entity.setDisplayWidth(size);
            entity.setDisplayHeight(size);
            tag(entity, record.id);
        });
    }

    Interaction hitbox(FixtureRecord record, Location cell) {
        return cell.getWorld().spawn(cell.clone().add(.5, 0, .5), Interaction.class, entity -> {
            entity.setInteractionWidth(1);
            entity.setInteractionHeight(1);
            entity.setResponsive(true);
            tag(entity, record.id);
        });
    }

    private void tag(Entity entity, UUID id) {
        entity.setPersistent(true);
        entity.getPersistentDataContainer().set(items.identityKey, PersistentDataType.STRING, id.toString());
    }

    UUID identity(Entity entity) {
        if (!(entity instanceof ItemDisplay) && !(entity instanceof Interaction)) return null;
        String value = entity.getPersistentDataContainer().get(items.identityKey, PersistentDataType.STRING);
        if (value == null && entity instanceof ItemDisplay display) {
            var item = display.getItemStack();
            if (item != null && item.hasItemMeta()) value = item.getItemMeta().getPersistentDataContainer().get(items.identityKey, PersistentDataType.STRING);
        }
        if (value == null) return null;
        try { return UUID.fromString(value); }
        catch (IllegalArgumentException invalid) { return null; }
    }

    void refreshDisplay(FixtureRecord record, World world) {
        if (world == null || !world.isChunkLoaded(record.x >> 4, record.z >> 4)) return;
        var chunk = world.getChunkAt(record.x >> 4, record.z >> 4);
        if (!chunk.isEntitiesLoaded()) return;
        for (var entity : chunk.getEntities()) {
            if (entity instanceof ItemDisplay display && record.id.equals(identity(entity))) {
                display.setItemStack(items.display(record.type(), record.id, record.vertical));
            }
        }
    }

    void remove(Chunk chunk, UUID id) {
        if (!chunk.isEntitiesLoaded()) return;
        for (var entity : chunk.getEntities()) {
            if (id.equals(identity(entity))) entity.remove();
        }
    }

    boolean hasHitbox(Chunk chunk, UUID id) {
        for (var entity : chunk.getEntities()) {
            if (entity instanceof Interaction && id.equals(identity(entity))) return true;
        }
        return false;
    }

    void reconcile(Chunk chunk) {
        if (!chunk.isEntitiesLoaded()) return;
        var world = chunk.getWorld();
        var dimension = world.getKey().toString();
        var displays = new HashSet<UUID>();
        var hitboxes = new HashSet<Cell>();
        for (var entity : chunk.getEntities()) {
            UUID id = identity(entity);
            if (id == null || !entity.isValid()) continue;
            var record = fixtures.placement(id);
            var at = entity.getLocation();
            if (record == null || !record.entityPlacement || !dimension.equals(record.dimension)
                    || !FixtureFootprint.contains(record, at.getBlockX(), at.getBlockY(), at.getBlockZ())) {
                entity.remove();
            } else if (entity instanceof ItemDisplay display) {
                if (record.x != at.getBlockX() || record.y != at.getBlockY() || record.z != at.getBlockZ() || !displays.add(id)) {
                    entity.remove();
                } else if (record.entityPlacement && !items.matchesDisplay(display.getItemStack(), record.type(), record.vertical)) {
                    display.setItemStack(items.display(record.type(), id, record.vertical));
                }
            } else if (!hitboxes.add(new Cell(id, at.getBlockX(), at.getBlockY(), at.getBlockZ()))) {
                entity.remove();
            }
        }
        for (var record : fixtures.placements()) {
            if (!record.entityPlacement || !record.dimension.equals(dimension)) continue;
            if (record.x >> 4 == chunk.getX() && record.z >> 4 == chunk.getZ()) {
                if (!displays.contains(record.id)) display(record, world);
                record.loaded = true;
            }
            for (var offset : FixtureFootprint.cells(record.kind, record.facing, record.mount)) {
                var cell = new Cell(record.id, record.x + offset.x(), record.y + offset.y(), record.z + offset.z());
                if (cell.x >> 4 == chunk.getX() && cell.z >> 4 == chunk.getZ() && !hitboxes.contains(cell)) {
                    hitbox(record, new Location(world, cell.x, cell.y, cell.z));
                }
            }
        }
    }

    private record Cell(UUID id, int x, int y, int z) {}
}
