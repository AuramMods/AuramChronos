package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.mixin.minecraft.ChronosDistanceAccess;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.server.level.ChunkMap;

import java.util.Map;

public final class ChunkReadiness {
    public interface Source { ChunkReadiness auramchronos$readiness(); }

    public static ChunkReadiness of(ChunkMap chunks) {
        var manager = (ChronosDistanceAccess) chunks.getDistanceManager();
        return ((Source) manager.auramchronos$tracker()).auramchronos$readiness();
    }

    private final Long2ObjectOpenHashMap<Inputs.Changes> byChunk = new Long2ObjectOpenHashMap<>();
    private long subscriptions, wakes;

    void watch(long chunk, Interval.Handle handle) {
        subscriptions++;
        var listeners = byChunk.computeIfAbsent(chunk, ignored -> new Inputs.Changes());
        listeners.watch(handle);
        handle.onRelease(() -> {
            if (listeners.size() == 0) byChunk.remove(chunk, listeners);
        });
    }

    public void changed(long chunk) {
        var listeners = byChunk.get(chunk);
        if (listeners != null) {
            wakes += listeners.size();
            listeners.publish();
        }
    }

    void counts(Map<String, Long> counts) {
        counts.put("readiness.live", (long) byChunk.size());
        counts.put("readiness.subscriptions", subscriptions);
        counts.put("readiness.wakes", wakes);
    }
}
