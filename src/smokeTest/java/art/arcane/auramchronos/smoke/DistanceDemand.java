package art.arcane.auramchronos.smoke;

import com.google.gson.Gson;
import it.unimi.dsi.fastutil.longs.Long2ByteMap;
import net.minecraft.server.level.ChunkTracker;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public final class DistanceDemand {
    public static final boolean FLIGHT = Boolean.getBoolean("lab.distanceFlight");
    public static final boolean ORDER = Boolean.getBoolean("lab.distanceOrder");
    private static final ThreadLocal<DistanceDemand> WINDOW = new ThreadLocal<>();
    private static final ThreadMXBean CLOCK = ManagementFactory.getThreadMXBean();
    private static final int RADIUS = 32;
    private static final int WIDTH = 2 * RADIUS + 1;
    private final boolean order = ORDER;
    private final List<Position> positions = new ArrayList<>();
    private final List<Wave> waves = new ArrayList<>();
    private final transient Map<ChunkTracker, Pending> pending = new IdentityHashMap<>();
    private final transient Map<Move, int[]> templates = new HashMap<>();
    private transient int tick;
    private transient long epoch;
    private transient boolean inside;
    private int dropped;

    public interface Source {
        boolean chronosSmoke$playerRange();
    }

    private record Position(int tick, long nanos, double east, double south) {}
    private record Change(int chunkX, int chunkZ, int level, boolean adding, long nanos) {}
    private record Move(int east, int south) {}
    private record Wave(int tick, boolean inside, int tracker, List<Change> changes, int queued, int remaining, long startNanos,
                        long cpuNanos, long wallNanos, int writes, String comparison) {}

    static void begin() { WINDOW.set(new DistanceDemand()); }

    static void position(int tick, ServerPlayer player) {
        var window = WINDOW.get();
        if (window == null) return;
        window.tick = tick;
        window.inside = true;
        if (window.positions.isEmpty()) window.epoch = System.nanoTime();
        window.positions.add(new Position(tick, System.nanoTime() - window.epoch, player.getX(), player.getZ()));
    }

    static void endTick() { WINDOW.get().inside = false; }

    static void finish(String prefix) throws IOException {
        var window = WINDOW.get();
        WINDOW.remove();
        for (var entry : window.pending.values()) window.dropped += entry.changes.size();
        Files.writeString(Path.of(prefix + "-distance.json"), new Gson().toJson(window));
    }

    public static void source(ChunkTracker tracker, long chunk, int level, boolean adding) {
        var window = WINDOW.get();
        if (window == null) return;
        var entry = window.pending.computeIfAbsent(tracker, key -> new Pending(window, window.pending.size()));
        if (entry.changes.size() == 16) window.dropped++;
        else entry.changes.add(new Change(ChunkPos.getX(chunk), ChunkPos.getZ(chunk), level, adding,
                System.nanoTime() - window.epoch));
    }

    public static Pending start(ChunkTracker tracker, Long2ByteMap levels) {
        var window = WINDOW.get();
        if (window == null) return null;
        var entry = window.pending.get(tracker);
        if (entry == null || entry.changes.isEmpty()) {
            if (tracker.getQueueSize() != 0) window.dropped++;
            return null;
        }
        entry.queued = tracker.getQueueSize();
        entry.writes = 0;
        entry.single = ORDER && entry.queued == 2 && entry.changes.size() == 2
                && !entry.changes.get(0).adding && entry.changes.get(0).level == Integer.MAX_VALUE
                && entry.changes.get(1).adding && entry.changes.get(1).level == 0
                && centered(levels, entry.changes.get(0));
        entry.start = System.nanoTime();
        entry.cpu = CLOCK.getCurrentThreadCpuTime();
        return entry;
    }

    private static boolean centered(Long2ByteMap levels, Change center) {
        if (levels.size() != WIDTH * WIDTH || levels.defaultReturnValue() != RADIUS + 2) return false;
        for (int east = -RADIUS; east <= RADIUS; east++) {
            for (int south = -RADIUS; south <= RADIUS; south++) {
                if (levels.get(ChunkPos.asLong(center.chunkX + east, center.chunkZ + south))
                        != Math.max(Math.abs(east), Math.abs(south))) return false;
            }
        }
        return true;
    }

    public static final class Pending {
        private final DistanceDemand window;
        private final int id;
        private final List<Change> changes = new ArrayList<>();
        private final int[] transcript = ORDER ? new int[WIDTH * WIDTH * 4] : null;
        private int queued, writes;
        private boolean single;
        private long start, cpu;

        private Pending(DistanceDemand window, int id) {
            this.window = window;
            this.id = id;
        }

        public void write(long chunk, int level) {
            if (!single) return;
            var origin = changes.get(0);
            int east = ChunkPos.getX(chunk) - origin.chunkX;
            int south = ChunkPos.getZ(chunk) - origin.chunkZ;
            if (writes == transcript.length || Math.abs(east) > 127 || Math.abs(south) > 127 || level < 0 || level > 33) {
                single = false;
                window.dropped++;
                return;
            }
            transcript[writes++] = (east & 255) << 16 | (south & 255) << 8 | level;
        }

        public void finish(ChunkTracker tracker, Long2ByteMap levels) {
            long used = CLOCK.getCurrentThreadCpuTime() - cpu;
            long elapsed = System.nanoTime() - start;
            String comparison = ORDER ? "other" : "unobserved";
            if (single && centered(levels, changes.get(1))) {
                var from = changes.get(0);
                var to = changes.get(1);
                var move = new Move(to.chunkX - from.chunkX, to.chunkZ - from.chunkZ);
                var prior = window.templates.get(move);
                if (prior == null && window.templates.size() < 8) {
                    window.templates.put(move, Arrays.copyOf(transcript, writes));
                    comparison = "cold";
                } else if (prior != null) {
                    comparison = Arrays.equals(prior, 0, prior.length, transcript, 0, writes) ? "exact" : "different";
                }
            }
            if (window.waves.size() < 4096) window.waves.add(new Wave(window.tick, window.inside, id, List.copyOf(changes), queued,
                    tracker.getQueueSize(), start - window.epoch, used, elapsed, writes, comparison));
            else window.dropped++;
            changes.clear();
        }
    }
}
