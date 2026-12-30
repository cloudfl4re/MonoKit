package dev.cloudfl4re.monokit.service;

import dev.cloudfl4re.monokit.model.FixtureArea;
import dev.cloudfl4re.monokit.model.FixtureFootprint;
import dev.cloudfl4re.monokit.model.FixtureKind;
import dev.cloudfl4re.monokit.model.FixtureRecord;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;

public final class FixtureWorld implements AutoCloseable {
    private static final int MAX_BIND_CHUNKS = 1024;
    private final FixtureManager fixtures;
    private final FixtureItems items;
    private final FixtureEntities entities;
    private final Runnable changed;

    public FixtureWorld(FixtureManager fixtures, FixtureItems items, Runnable changed) {
        this.fixtures = fixtures;
        this.items = items;
        this.entities = new FixtureEntities(fixtures, items);
        this.changed = changed;
    }

    public FixtureRecord at(Block block) {
        return fixtures.at(block.getWorld().getKey().toString(), block.getX(), block.getY(), block.getZ());
    }

    public FixtureRecord owner(Entity entity) {
        return fixtures.placement(entities.identity(entity));
    }

    public boolean setVertical(FixtureRecord record, boolean vertical) {
        if (record == null || !record.type().supportsVertical()) return false;
        if (record.vertical == vertical) return true;
        record.vertical = vertical;
        syncWorldBlock(record);
        changed.run();
        return true;
    }

    public boolean toggleVertical(FixtureRecord record) {
        return setVertical(record, !record.vertical);
    }

    public boolean setPlacement(FixtureRecord record, String mount, String slot) {
        if (record == null || !record.type().supportsMount()) return false;
        boolean updated = false;
        if (mount != null) {
            String normMount = normalizeMount(mount);
            if (!normMount.equals(record.mount)) {
                record.mount = normMount;
                updated = true;
            }
        }
        if (slot != null && record.type() == FixtureKind.LINE) {
            String normSlot = normalizeSlot(slot);
            if (!normSlot.equals(record.slot)) {
                record.slot = normSlot;
                updated = true;
            }
        }
        if (updated) {
            syncWorldBlock(record);
            changed.run();
        }
        return true;
    }

    public String rotateFacing(FixtureRecord record) {
        if (record == null || record.type() != FixtureKind.TRUSS_CORNER) return null;
        String next = switch (record.facing == null ? "north" : record.facing.toLowerCase(Locale.ROOT)) {
            case "north" -> "east";
            case "east" -> "south";
            case "south" -> "west";
            default -> "north";
        };
        record.facing = next;
        syncWorldBlock(record);
        changed.run();
        return next;
    }

    public FixtureRecord registerPlaced(Block origin, FixtureKind kind, String facing,
                                        boolean vertical, String mount, String slot, int limit) {
        boolean convertLegacyTruss = kind == FixtureKind.TRUSS_VERTICAL;
        FixtureKind effectiveKind = convertLegacyTruss ? FixtureKind.TRUSS : kind;
        String effectiveFacing = normalizeFacing(effectiveKind, facing);
        var world = origin.getWorld();
        String effectiveMount = effectiveKind.isHangingSpeaker() && "ceiling".equalsIgnoreCase(mount) ? "ceiling" : normalizeMount(mount);
        var cells = FixtureFootprint.cells(effectiveKind.name().toLowerCase(Locale.ROOT), effectiveFacing, effectiveMount);
        if (at(origin) != null) throw new IllegalArgumentException("occupied");
        for (int i = 1; i < cells.size(); i++) {
            var cell = cells.get(i);
            int x = origin.getX() + cell.x(), y = origin.getY() + cell.y(), z = origin.getZ() + cell.z();
            if (y < world.getMinHeight() || y >= world.getMaxHeight()) throw new IllegalArgumentException("occupied");
            if (!world.isChunkLoaded(x >> 4, z >> 4)) throw new IllegalArgumentException("chunk_unloaded");
            var block = world.getBlockAt(x, y, z);
            if (!block.getType().isAir() || at(block) != null) throw new IllegalArgumentException("occupied");
        }
        var record = fixtures.add(effectiveKind, world.getKey().toString(), origin.getX(), origin.getY(), origin.getZ(),
                effectiveFacing, vertical, mount, slot, limit);
        if (convertLegacyTruss) {
            origin.setBlockData(Bukkit.createBlockData(blockDataString(record, 0)), false);
        }
        for (int i = 1; i < cells.size(); i++) {
            var cell = cells.get(i);
            var block = world.getBlockAt(record.x + cell.x(), record.y + cell.y(), record.z + cell.z());
            block.setBlockData(Bukkit.createBlockData(blockDataString(record, i)), false);
        }
        record.loaded = true;
        changed.run();
        return record;
    }

    public FixtureManager.AreaBindOutcome bindArea(World world, FixtureArea area, String stageId, int limit) {
        if (!world.getKey().toString().equals(area.dimension())) throw new IllegalArgumentException("binder_area_mismatch");
        int minX = area.minX() >> 4, maxX = area.maxX() >> 4;
        int minZ = area.minZ() >> 4, maxZ = area.maxZ() >> 4;
        if ((long) (maxX - minX + 1) * (maxZ - minZ + 1) > MAX_BIND_CHUNKS) {
            throw new IllegalArgumentException("binder_area_large");
        }
        var additions = new ArrayList<FixtureRecord>();
        for (int cx = minX; cx <= maxX; cx++) {
            for (int cz = minZ; cz <= maxZ; cz++) {
                if (!world.isChunkLoaded(cx, cz)) continue;
                var candidates = world.getChunkAt(cx, cz).getTileEntities(block -> {
                    var kind = items.blockKind(block.getType());
                    if (kind == null || !kind.isControllable()) return false;
                    int horiz = Math.max(0, kind.speakerWidth() - 1);
                    if (block.getX() + horiz < area.minX() || block.getX() - horiz > area.maxX()
                            || block.getZ() + horiz < area.minZ() || block.getZ() - horiz > area.maxZ()) return false;
                    int extent = Math.max(kind.speakerHeight(), kind.micStandHeight()) - 1;
                    return block.getY() + extent >= area.minY() && block.getY() - extent <= area.maxY() && at(block) == null;
                }, false);
                for (var candidate : candidates) {
                    var block = candidate.getBlock();
                    var kind = items.blockKind(block.getType());
                    var props = parseBlockProperties(block);
                    if (!"0".equals(props.getOrDefault("part", "0"))) continue;
                    var record = FixtureManager.createPlacement(kind, area.dimension(), block.getX(), block.getY(), block.getZ(),
                            normalizeFacing(kind, props.get("facing")), "true".equals(props.get("vertical")),
                            props.get("mount"), props.get("slot"));
                    if (!area.intersects(record)) continue;
                    if (fixtures.placements().size() + additions.size() >= limit) throw new IllegalArgumentException("fixture_limit");
                    record.loaded = true;
                    additions.add(record);
                }
            }
        }
        var result = fixtures.bindArea(area, stageId, additions, limit);
        if (result.changed() > 0) changed.run();
        return result;
    }

    public FixtureRecord adoptBlock(Block block, int limit) {
        var existing = at(block);
        if (existing != null) return existing;
        var kind = items.blockKind(block.getType());
        if (kind == null) return null;
        var props = parseBlockProperties(block);
        if (kind.isSpeaker()) {
            int part = 0;
            try {
                part = Integer.parseInt(props.getOrDefault("part", "0"));
            } catch (NumberFormatException ignored) {
                return null;
            }
            if (part > 0) {
                if (kind.speakerWidth() > 1) {
                    String facing = normalizeFacing(kind, props.get("facing"));
                    var cells = FixtureFootprint.cells(kind.name().toLowerCase(Locale.ROOT), facing, "floor");
                    if (part >= cells.size()) return null;
                    var cell = cells.get(part);
                    block = block.getRelative(-cell.x(), -cell.y(), -cell.z());
                } else {
                    boolean ceiling = kind.isHangingSpeaker() && "ceiling".equalsIgnoreCase(props.get("mount"));
                    int dy = ceiling ? part : -part;
                    block = block.getRelative(0, dy, 0);
                }
                var originExisting = at(block);
                if (originExisting != null) return originExisting;
                if (items.blockKind(block.getType()) != kind) return null;
                props = parseBlockProperties(block);
                if (!"0".equals(props.getOrDefault("part", "0"))) return null;
            }
        } else if (kind.isMicStand()) {
            int part = 0;
            try {
                part = Integer.parseInt(props.getOrDefault("part", "0"));
            } catch (NumberFormatException ignored) {
                return null;
            }
            if (part > 0) {
                block = block.getRelative(0, -part, 0);
                var originExisting = at(block);
                if (originExisting != null) return originExisting;
                if (items.blockKind(block.getType()) != kind) return null;
                props = parseBlockProperties(block);
                if (!"0".equals(props.getOrDefault("part", "0"))) return null;
            }
        } else if (kind.isStraightTruss()) {
            if (!"0".equals(props.getOrDefault("part", "0"))) return null;
        }
        FixtureKind effectiveKind = kind == FixtureKind.TRUSS_VERTICAL ? FixtureKind.TRUSS : kind;
        String facing = normalizeFacing(kind, props.get("facing"));
        boolean vertical = "true".equals(props.get("vertical"));
        String mount = normalizeMount(props.get("mount"));
        String slot = normalizeSlot(props.get("slot"));
        var record = fixtures.add(effectiveKind, block.getWorld().getKey().toString(),
                block.getX(), block.getY(), block.getZ(), facing, vertical, mount, slot, limit);
        record.loaded = true;
        changed.run();
        return record;
    }

    public boolean place(Block origin, FixtureKind kind, String facing, int limit) {
        return place(origin, kind, facing, false, "floor", "bottom", limit);
    }

    public boolean place(Block origin, FixtureKind kind, String facing,
                         boolean vertical, String mount, String slot, int limit) {
        var world = origin.getWorld();
        var cells = FixtureFootprint.cells(kind.name().toLowerCase(Locale.ROOT), facing, mount);
        for (var cell : cells) {
            int x = origin.getX() + cell.x(), y = origin.getY() + cell.y(), z = origin.getZ() + cell.z();
            if (y < world.getMinHeight() || y >= world.getMaxHeight()) throw new IllegalArgumentException("occupied");
            if (!world.isChunkLoaded(x >> 4, z >> 4)) throw new IllegalArgumentException("chunk_unloaded");
            var block = world.getBlockAt(x, y, z);
            if (!block.getType().isAir() || at(block) != null) throw new IllegalArgumentException("occupied");
        }
        var record = fixtures.add(kind, world.getKey().toString(), origin.getX(), origin.getY(), origin.getZ(),
                facing, vertical, mount, slot, limit);
        applyBlockState(world, record);
        record.loaded = true;
        changed.run();
        return true;
    }

    public void load(Chunk chunk) {
        var world = chunk.getWorld();
        String dim = world.getKey().toString();
        var reconcile = new LinkedHashSet<Chunk>();
        reconcile.add(chunk);
        boolean anyChanged = false;
        for (var record : new ArrayList<>(fixtures.placements())) {
            if (!record.dimension.equals(dim)) continue;
            var cells = FixtureFootprint.cells(record.kind, record.facing, record.mount);
            if (cells.stream().noneMatch(c -> (record.x + c.x()) >> 4 == chunk.getX() && (record.z + c.z()) >> 4 == chunk.getZ())) {
                continue;
            }
            if (cells.stream().anyMatch(c -> !world.isChunkLoaded((record.x + c.x()) >> 4, (record.z + c.z()) >> 4))) {
                continue;
            }
            var chunks = loadedChunks(world, record, cells);
            var originBlock = world.getBlockAt(record.x, record.y, record.z);
            boolean legacyVerticalTruss = record.type() == FixtureKind.TRUSS_VERTICAL;
            if (legacyVerticalTruss) {
                record.kind = "truss";
                record.facing = "down".equalsIgnoreCase(record.facing) ? "down" : "up";
            }
            Material expected = items.material(record.type());

            if (record.entityPlacement) {
                if (chunks.stream().anyMatch(c -> !c.isEntitiesLoaded())) continue;
                for (var c : chunks) entities.remove(c, record.id);
                applyBlockState(world, record);
                record.entityPlacement = false;
                record.loaded = true;
                reconcile.addAll(chunks);
                anyChanged = true;
            } else if (originBlock.getType() == Material.BARRIER
                    || (legacyVerticalTruss && !originBlock.getType().isAir())) {
                applyBlockState(world, record);
                record.loaded = true;
                reconcile.addAll(chunks);
                anyChanged = true;
            } else if (originBlock.getType() == expected) {
                record.loaded = true;
                reconcile.addAll(chunks);
            } else {
                if (originBlock.getType().isAir()) {
                    remove(record, originBlock.getLocation(), false);
                    anyChanged = true;
                }
            }
        }
        if (anyChanged) changed.run();
        reconcile.forEach(entities::reconcile);
    }

    public void reconcileLoaded() {
        for (var record : new ArrayList<>(fixtures.placements())) {
            if (!record.loaded) continue;
            World world = null;
            for (var candidate : Bukkit.getWorlds()) {
                if (candidate.getKey().toString().equals(record.dimension)) {
                    world = candidate;
                    break;
                }
            }
            if (world == null) continue;
            var loadedWorld = world;
            var cells = FixtureFootprint.cells(record.kind, record.facing, record.mount);
            if (cells.stream().anyMatch(cell -> !loadedWorld.isChunkLoaded(
                    (record.x + cell.x()) >> 4, (record.z + cell.z()) >> 4))) continue;
            Material expected = items.material(record.type());
            boolean valid = true;
            for (var cell : cells) {
                var block = loadedWorld.getBlockAt(record.x + cell.x(), record.y + cell.y(), record.z + cell.z());
                if (block.getType() != expected && block.getType() != Material.BARRIER) {
                    valid = false;
                    break;
                }
            }
            if (!valid) remove(record, new Location(loadedWorld, record.x, record.y, record.z), false);
        }
    }

    public void unload(Chunk chunk) {
        String dim = chunk.getWorld().getKey().toString();
        for (var record : fixtures.placements()) {
            if (record.dimension.equals(dim) && record.x >> 4 == chunk.getX() && record.z >> 4 == chunk.getZ()) {
                record.loaded = false;
            }
        }
    }

    public boolean remove(FixtureRecord record, Location at, boolean drop) {
        return remove(record, at, drop, null);
    }

    public boolean remove(FixtureRecord record, Location at, boolean drop, Block skipClear) {
        if (fixtures.placement(record.id) != record) return false;
        var world = at.getWorld();
        var cells = FixtureFootprint.cells(record.kind, record.facing, record.mount);
        if (cells.stream().anyMatch(c -> !world.isChunkLoaded((record.x + c.x()) >> 4, (record.z + c.z()) >> 4))) {
            return false;
        }
        Material expected = items.material(record.type());
        boolean isTruss = record.type() == FixtureKind.TRUSS || record.type() == FixtureKind.TRUSS_VERTICAL;
        for (var cell : cells) {
            var block = world.getBlockAt(record.x + cell.x(), record.y + cell.y(), record.z + cell.z());
            if (skipClear != null && block.equals(skipClear)) continue;
            var blockKind = items.blockKind(block.getType());
            if (block.getType() == expected || block.getType() == Material.BARRIER
                    || (isTruss && (blockKind == FixtureKind.TRUSS || blockKind == FixtureKind.TRUSS_VERTICAL))) {
                block.setType(Material.AIR, false);
            }
        }
        fixtures.remove(record.id);
        changed.run();
        for (var chunk : loadedChunks(world, record, cells)) entities.remove(chunk, record.id);
        if (drop) world.dropItemNaturally(at, items.create(record.type()));
        return true;
    }

    private void syncWorldBlock(FixtureRecord record) {
        for (var world : Bukkit.getWorlds()) {
            if (!world.getKey().toString().equals(record.dimension)) continue;
            if (record.entityPlacement) {
                entities.refreshDisplay(record, world);
            } else if (world.isChunkLoaded(record.x >> 4, record.z >> 4)) {
                applyBlockState(world, record);
            }
            break;
        }
    }

    private void applyBlockState(World world, FixtureRecord record) {
        var cells = FixtureFootprint.cells(record.kind, record.facing, record.mount);
        for (int i = 0; i < cells.size(); i++) {
            var cell = cells.get(i);
            int x = record.x + cell.x(), y = record.y + cell.y(), z = record.z + cell.z();
            if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
            world.getBlockAt(x, y, z).setBlockData(Bukkit.createBlockData(blockDataString(record, i)), false);
        }
    }

    public static String blockDataString(FixtureRecord record, int part) {
        return blockDataString(record.type(), record.facing, record.vertical, record.mount, record.slot, part);
    }

    public static String blockDataString(FixtureKind kind, String facing, boolean vertical,
                                         String mount, String slot, int part) {
        String id = kind.name().toLowerCase(Locale.ROOT);
        String dir = normalizeFacing(kind, facing);
        return switch (kind) {
            case PROFILE, FOLLOW, LASER -> "monokit:" + id + "[facing=" + dir + ",mount=" + normalizeMount(mount) + "]";
            case Q7 -> "monokit:q7[facing=" + dir + ",mount=" + normalizeMount(mount) + ",vertical=" + vertical + "]";
            case LINE -> "monokit:line[facing=" + dir + ",mount=" + normalizeMount(mount)
                    + ",slot=" + normalizeSlot(slot) + ",vertical=" + vertical + "]";
            case TRUSS_CORNER -> "monokit:truss_corner[facing=" + dir + ",mount=" + normalizeMount(mount) + "]";
            case TRUSS_1, TRUSS_2, TRUSS_3, TRUSS, TRUSS_VERTICAL -> {
                String trussId = kind == FixtureKind.TRUSS_VERTICAL ? "truss" : id;
                yield "monokit:" + trussId + "[facing=" + dir + ",part=" + Math.clamp(part, 0, Math.max(0, kind.trussLength() - 1)) + "]";
            }
            case SHORT_SPEAKER, LONG_SPEAKER, STACK_SPEAKER, SUB_SPEAKER, SPEAKER -> {
                String speakerMount = kind.isHangingSpeaker() && "ceiling".equalsIgnoreCase(mount) ? "ceiling" : "floor";
                yield "monokit:" + id + "[facing=" + dir + ",mount=" + speakerMount
                        + ",part=" + Math.clamp(part, 0, Math.max(0, kind.speakerBlockCount() - 1)) + "]";
            }
            case MIC_STAND -> "monokit:mic_stand[facing=" + dir + ",part=" + Math.clamp(part, 0, 1) + "]";
            case HANDHELD_MIC -> throw new IllegalArgumentException("invalid");
        };
    }

    public static Map<String, String> parseBlockProperties(Block block) {
        var result = new HashMap<String, String>();
        String raw = block.getBlockData().getAsString();
        int open = raw.indexOf('[');
        int close = raw.lastIndexOf(']');
        if (open < 0 || close <= open + 1) return result;
        for (String pair : raw.substring(open + 1, close).split(",")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && eq < pair.length() - 1) {
                result.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
            }
        }
        return result;
    }

    public static String normalizeFacing(String facing) {
        return normalizeFacing(FixtureKind.PROFILE, facing);
    }

    public static String normalizeFacing(FixtureKind kind, String facing) {
        boolean truss = kind.isStraightTruss();
        if (facing == null) return kind == FixtureKind.TRUSS_VERTICAL ? "up" : "north";
        return switch (facing.toLowerCase(Locale.ROOT)) {
            case "east", "south", "west", "north" -> facing.toLowerCase(Locale.ROOT);
            case "up", "down" -> truss ? facing.toLowerCase(Locale.ROOT) : "north";
            default -> kind == FixtureKind.TRUSS_VERTICAL ? "up" : "north";
        };
    }

    public static String normalizeMount(String mount) {
        if ("wall".equalsIgnoreCase(mount)) return "wall";
        if ("ceiling".equalsIgnoreCase(mount)) return "ceiling";
        return "floor";
    }

    public static String normalizeSlot(String slot) {
        if ("top".equalsIgnoreCase(slot)) return "top";
        if ("middle".equalsIgnoreCase(slot)) return "middle";
        return "bottom";
    }

    private Set<Chunk> loadedChunks(World world, FixtureRecord record, List<FixtureFootprint.Cell> cells) {
        var chunks = new LinkedHashSet<Chunk>();
        for (var cell : cells) {
            int x = (record.x + cell.x()) >> 4, z = (record.z + cell.z()) >> 4;
            if (world.isChunkLoaded(x, z)) chunks.add(world.getChunkAt(x, z));
        }
        return chunks;
    }

    @Override
    public void close() {
        fixtures.placements().forEach(f -> f.loaded = false);
    }
}
