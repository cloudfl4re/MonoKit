package dev.cloudfl4re.monokit.client.audio;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;

public final class ClientMicrophones {
    private static volatile Map<UUID, ClientMic> mics = Map.of();
    private static volatile Map<BlockPos, ClientMic> byPos = Map.of();

    private ClientMicrophones() {
    }

    public static Collection<ClientMic> all() {
        return mics.values();
    }

    public static ClientMic byId(UUID id) {
        return id == null ? null : mics.get(id);
    }

    public static ClientMic byPos(BlockPos pos) {
        return pos == null ? null : byPos.get(pos);
    }

    public static ClientMic activeForPlayer(UUID playerId) {
        if (playerId == null) return null;
        for (var mic : mics.values()) {
            if (mic.isLive() && playerId.equals(mic.activeUserId())) {
                return mic;
            }
        }
        return null;
    }

    public static List<ClientSpeaker> speakersForMicStream(String streamKey) {
        return speakersForMic(byId(parseMicStreamId(streamKey)));
    }

    public static List<ClientSpeaker> speakersForMic(ClientMic mic) {
        if (mic == null || !mic.isLive()) return List.of();
        String targetStage = mic.stageId();
        var matched = new ArrayList<ClientSpeaker>();
        for (var sp : ClientSpeakers.all()) {
            if (sp.enabled() && !sp.isSubwoofer() && targetStage.equals(sp.stageId())) {
                matched.add(sp);
            }
        }
        return matched;
    }

    public static UUID parseMicStreamId(String streamKey) {
        if (streamKey == null) return null;
        String raw;
        if (streamKey.startsWith("mic-monitor:")) {
            raw = streamKey.substring("mic-monitor:".length());
        } else if (streamKey.startsWith("mic:")) {
            raw = streamKey.substring("mic:".length());
        } else {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public static void replace(Map<UUID, ClientMic> next) {
        Map<UUID, ClientMic> copy = next == null || next.isEmpty() ? Map.of() : Map.copyOf(next);
        mics = copy;
        byPos = buildPosIndex(copy);
    }

    public static void upsert(ClientMic mic) {
        if (mic == null || mic.id() == null) return;
        var next = new HashMap<UUID, ClientMic>(mics);
        next.put(mic.id(), mic);
        Map<UUID, ClientMic> copy = Map.copyOf(next);
        mics = copy;
        byPos = buildPosIndex(copy);
    }

    public static void remove(UUID id) {
        if (id == null || !mics.containsKey(id)) return;
        var next = new HashMap<UUID, ClientMic>(mics);
        next.remove(id);
        Map<UUID, ClientMic> copy = next.isEmpty() ? Map.of() : Map.copyOf(next);
        mics = copy;
        byPos = buildPosIndex(copy);
    }

    public static void clear() {
        mics = Map.of();
        byPos = Map.of();
    }

    private static Map<BlockPos, ClientMic> buildPosIndex(Map<UUID, ClientMic> map) {
        if (map.isEmpty()) return Map.of();
        var index = new HashMap<BlockPos, ClientMic>(map.size() * 4);
        for (var mic : map.values()) {
            if (!mic.stand()) continue;
            index.put(mic.pos(), mic);
            index.put(mic.pos().above(), mic);
        }
        return Map.copyOf(index);
    }
}
