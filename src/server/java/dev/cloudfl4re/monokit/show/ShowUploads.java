package dev.cloudfl4re.monokit.show;

import com.google.gson.JsonObject;
import dev.cloudfl4re.monokit.persistence.StageShowCodec;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

final class ShowUploads {
    private final Map<String, Transfer> transfers = new HashMap<>();

    byte[] append(String session, StageShow.Key key, JsonObject data) {
        int size = data.get("size").getAsBigDecimal().intValueExact();
        int offset = data.get("offset").getAsBigDecimal().intValueExact();
        if (session.isBlank() || size <= 0 || size > StageShowCodec.MAX_BYTES || offset < 0 || offset >= size) {
            throw new IllegalArgumentException("invalid");
        }
        byte[] chunk = Base64.getDecoder().decode(data.get("chunk").getAsString());
        if (chunk.length != Math.min(128 << 10, size - offset)) throw new IllegalArgumentException("invalid");
        var transfer = transfers.remove(session);
        if (offset == 0) {
            if (transfers.size() >= 2) throw new IllegalArgumentException("show_busy");
            transfer = new Transfer(key, new byte[size], 0, 0);
        }
        if (transfer == null || !transfer.key.equals(key) || transfer.bytes.length != size || transfer.offset != offset) {
            throw new IllegalArgumentException("invalid");
        }
        System.arraycopy(chunk, 0, transfer.bytes, offset, chunk.length);
        int next = offset + chunk.length;
        if (next == size) return transfer.bytes;
        transfers.put(session, new Transfer(key, transfer.bytes, next, System.nanoTime()));
        return null;
    }

    void expire(long now) {
        transfers.values().removeIf(transfer -> now - transfer.updated > 60_000_000_000L);
    }

    void disconnect(String session) { transfers.remove(session); }
    void removeStage(String stageId) { transfers.values().removeIf(transfer -> transfer.key.stageId().equals(stageId)); }
    void clear() { transfers.clear(); }
    private record Transfer(StageShow.Key key, byte[] bytes, int offset, long updated) {}
}
