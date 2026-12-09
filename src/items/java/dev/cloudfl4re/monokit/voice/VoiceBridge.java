package dev.cloudfl4re.monokit.voice;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class VoiceBridge {
    private static volatile Map<UUID, ActiveSession> sessionsByPlayer = Map.of();
    private static volatile Map<String, List<SpeakerPoint>> speakersByStage = Map.of();

    private VoiceBridge() {
    }

    public static void update(Map<UUID, Object[]> rawSessions, Map<String, List<Object[]>> rawStageSpeakers) {
        if (rawSessions == null || rawSessions.isEmpty()) {
            sessionsByPlayer = Map.of();
        } else {
            var nextSessions = new HashMap<UUID, ActiveSession>(rawSessions.size() * 2);
            for (var entry : rawSessions.entrySet()) {
                UUID playerId = entry.getKey();
                Object[] row = entry.getValue();
                if (playerId == null || row == null || row.length < 4) continue;
                if (!(row[0] instanceof UUID micId)) continue;
                String stageId = row[1] instanceof String s ? s : "";
                if (stageId.isEmpty()) continue;
                boolean earMonitor = row[2] instanceof Boolean b && b;
                double gain = row[3] instanceof Number n ? n.doubleValue() : 1.0;
                nextSessions.put(playerId, new ActiveSession(micId, stageId, earMonitor, Math.clamp(gain, 0.0, 2.0)));
            }
            sessionsByPlayer = Map.copyOf(nextSessions);
        }

        if (rawStageSpeakers == null || rawStageSpeakers.isEmpty()) {
            speakersByStage = Map.of();
        } else {
            var nextSpeakers = new HashMap<String, List<SpeakerPoint>>(rawStageSpeakers.size() * 2);
            for (var entry : rawStageSpeakers.entrySet()) {
                String stageId = entry.getKey();
                List<Object[]> list = entry.getValue();
                if (stageId == null || stageId.isEmpty() || list == null || list.isEmpty()) continue;
                var points = new ArrayList<SpeakerPoint>(list.size());
                for (Object[] row : list) {
                    if (row == null || row.length < 5) continue;
                    String dim = row[0] instanceof String s ? s : "";
                    double x = row[1] instanceof Number n ? n.doubleValue() : 0.0;
                    double y = row[2] instanceof Number n ? n.doubleValue() : 0.0;
                    double z = row[3] instanceof Number n ? n.doubleValue() : 0.0;
                    double maxDist = row[4] instanceof Number n ? n.doubleValue() : 64.0;
                    points.add(new SpeakerPoint(dim, x, y, z, maxDist));
                }
                if (!points.isEmpty()) {
                    nextSpeakers.put(stageId, List.copyOf(points));
                }
            }
            speakersByStage = Map.copyOf(nextSpeakers);
        }
    }

    public static void clear() {
        sessionsByPlayer = Map.of();
        speakersByStage = Map.of();
    }

    public static ActiveSession sessionFor(UUID playerId) {
        return playerId == null ? null : sessionsByPlayer.get(playerId);
    }

    public static List<SpeakerPoint> speakersForStage(String stageId) {
        if (stageId == null || stageId.isEmpty()) return List.of();
        return speakersByStage.getOrDefault(stageId, List.of());
    }

    public record ActiveSession(UUID micId, String stageId, boolean earMonitor, double gain) {
    }

    public record SpeakerPoint(String dimension, double x, double y, double z, double maxDistance) {
    }
}
