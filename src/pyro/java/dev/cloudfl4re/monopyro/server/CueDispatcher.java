package dev.cloudfl4re.monopyro.server;

import dev.cloudfl4re.monopyro.api.Settings;
import dev.cloudfl4re.monopyro.block.DeviceEntity;
import dev.cloudfl4re.monopyro.net.CueBatch;
import dev.cloudfl4re.monopyro.net.Shot;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.network.PacketDistributor;

public final class CueDispatcher {
    private static final double RANGE_SQUARED = 192 * 192;
    private final ServerLevel level;
    private final Set<UUID> fired = new HashSet<>();
    private final Map<UUID, Long> recentFireTick = new HashMap<>();
    private final Map<UUID, Shot> pending = new LinkedHashMap<>();
    private List<Shot> jets = List.of();
    private final Set<UUID> audience = new HashSet<>();
    private boolean jetsChanged;
    private int tick = -1;
    private long start;

    CueDispatcher(ServerLevel level) {
        this.level = level;
    }

    void jets(List<Shot> next) {
        if (!jets.equals(next)) {
            jets = next;
            jetsChanged = true;
        }
    }

    void updateJets() {
        long cutoff = level.getGameTime() - 4;
        recentFireTick.values().removeIf(time -> time < cutoff);
        if (!jetsChanged && (jets.isEmpty() || level.getGameTime() % 10 != 0)) return;
        var next = new HashSet<UUID>();
        for (var player : level.players()) {
            var position = player.position();
            var nearby = new ArrayList<Shot>();
            for (var shot : jets) {
                if (shot.origin().distanceToSqr(position) <= RANGE_SQUARED) nearby.add(shot);
            }
            if (nearby.size() > CueBatch.MAX_JETS) {
                nearby.sort(Comparator.comparingDouble(shot -> shot.origin().distanceToSqr(position)));
                nearby.subList(CueBatch.MAX_JETS, nearby.size()).clear();
            }
            if (!nearby.isEmpty()) next.add(player.getUUID());
            else if (!audience.contains(player.getUUID())) continue;
            PacketDistributor.sendToPlayer(player, new CueBatch(level.dimension().location(),
                    level.getGameTime() + 2, nearby, true));
        }
        audience.clear();
        audience.addAll(next);
        jetsChanged = false;
    }

    public boolean queue(DeviceEntity device, Settings settings) {
        if (device.stageId().isEmpty() || !StageRegistry.of(level.getServer()).exists(device.stageId())) return false;
        int now = level.getServer().getTickCount();
        if (now != tick) {
            flush();
            fired.clear();
            start = level.getGameTime() + 2;
            tick = now;
        }
        if (device.isRemoved() || !fired.add(device.id())) return false;
        pending.put(device.id(), device.shot(settings, level.random.nextLong()));
        recentFireTick.put(device.id(), level.getGameTime());
        return true;
    }

    boolean recent(UUID id) {
        Long firedAt = recentFireTick.get(id);
        return firedAt != null && level.getGameTime() - firedAt <= 4;
    }

    void forget(UUID id) {
        recentFireTick.remove(id);
        pending.remove(id);
    }

    void flush() {
        if (pending.isEmpty()) return;
        for (var player : level.players()) {
            List<Shot> batch = new ArrayList<>();
            for (Shot shot : pending.values()) {
                if (shot.origin().distanceToSqr(player.position()) > RANGE_SQUARED) continue;
                batch.add(shot);
                if (batch.size() == CueBatch.LIMIT) {
                    PacketDistributor.sendToPlayer(player, new CueBatch(level.dimension().location(), start, List.copyOf(batch)));
                    batch.clear();
                }
            }
            if (!batch.isEmpty()) PacketDistributor.sendToPlayer(player, new CueBatch(level.dimension().location(), start, batch));
        }
        pending.clear();
    }
}
