package art.arcane.auramchronos;

import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.lang.management.ManagementFactory;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;

public final class PoiColumns {
    public interface Store {
        boolean auramchronos$knownEmpty(long section);
        boolean auramchronos$bind(ServerLevel world, Index index);
    }

    public static final class Index {
        private final long[] columns = new long[1024];
        private volatile boolean unsafe;
        private long invalidations;

        private static int slot(int chunkX, int chunkZ) {
            return (chunkX & 31) | ((chunkZ & 31) << 5);
        }

        public void writing(long section, boolean owner) {
            if (!owner) {
                unsafe = true;
                return;
            }
            int slot = slot(SectionPos.x(section), SectionPos.z(section));
            if (columns[slot] != 0) {
                columns[slot] = 0;
                invalidations++;
            }
        }

        boolean empty(Store store, int chunkX, int chunkZ, int bottom, int top, boolean shadow) {
            if (unsafe) return false;
            int slot = slot(chunkX, chunkZ);
            long key = SectionPos.asLong(chunkX, 0, chunkZ) | 1L;
            boolean hit = columns[slot] == key;
            if (!hit || shadow) {
                for (int section = bottom; section < top; section++) {
                    if (!store.auramchronos$knownEmpty(SectionPos.asLong(chunkX, section, chunkZ))) {
                        if (hit) unsafe = true;
                        return false;
                    }
                }
                columns[slot] = key;
            }
            return hit && !unsafe;
        }
    }

    private static final ThreadLocal<PoiColumns> ACTIVE = new ThreadLocal<>();
    private final Index index = new Index();
    private final Chronos runtime;
    private final Chronos.Mode mode;
    private final ServerLevel world;
    private final PoiManager manager;
    private final Store store;
    private final int bottom, top;
    private final java.lang.management.ThreadMXBean threads = ManagementFactory.getThreadMXBean();
    private Predicate<?> types;
    private long queries, columns, hits, results, cpu, nanos;

    PoiColumns(Chronos runtime, ServerLevel world, Chronos.Mode mode) {
        this.runtime = runtime;
        this.world = world;
        this.mode = mode;
        manager = world.getPoiManager();
        bottom = world.getMinSection();
        top = world.getMaxSection();
        store = (Store) manager;
        if (mode != Chronos.Mode.OBSERVE && !store.auramchronos$bind(world, index)) index.unsafe = true;
    }

    void close() {
        index.unsafe = true;
        if (mode != Chronos.Mode.OBSERVE) store.auramchronos$bind(world, null);
    }

    public static Function<ChunkPos, Stream<PoiRecord>> mapper(PoiManager manager, Predicate<?> types,
            PoiManager.Occupancy occupancy, Function<ChunkPos, Stream<PoiRecord>> original) {
        if (occupancy != PoiManager.Occupancy.HAS_SPACE || !Chronos.indexingPoi() || ACTIVE.get() != null) return original;
        return chunk -> skip(manager, types, chunk) ? Stream.empty() : original.apply(chunk);
    }

    private static boolean skip(PoiManager manager, Predicate<?> types, ChunkPos chunk) {
        var active = ACTIVE.get();
        if (active == null || manager != active.manager || types != active.types) return false;
        active.columns++;
        if (!active.index.empty(active.store, chunk.x, chunk.z, active.bottom, active.top, active.mode == Chronos.Mode.SHADOW)) return false;
        active.hits++;
        return active.mode == Chronos.Mode.APPLY;
    }

    public static Object collect(ServerLevel world, Villager villager, Predicate<?> predicate, Supplier<Object> collect) {
        var runtime = Chronos.current(world, Chronos.Site.POI);
        if (runtime == null || !world.getServer().isSameThread() || world.dimension() != Level.OVERWORLD
                || villager.getClass() != Villager.class || world != villager.level() || ACTIVE.get() != null) return collect.get();
        return runtime.poi().measure(villager, predicate, collect);
    }

    private Object measure(Villager villager, Predicate<?> predicate, Supplier<Object> collect) {
        if (world != villager.level() || manager != world.getPoiManager()
                || manager.getClass() != PoiManager.class || world.getMinSection() != bottom || world.getMaxSection() != top)
            return collect.get();
        long before = hits;
        types = predicate;
        long start = System.nanoTime();
        long owner = threads.isThreadCpuTimeEnabled() ? threads.getCurrentThreadCpuTime() : -1;
        ACTIVE.set(this);
        try {
            Object result = collect.get();
            long end = System.nanoTime();
            if (owner >= 0 && cpu >= 0) cpu += threads.getCurrentThreadCpuTime() - owner;
            else cpu = -1;
            queries++;
            nanos += end - start;
            results += ((Set<?>) result).size();
            runtime.record(world, villager.blockPosition(), villager, Chronos.Site.POI, start, end, (int) (hits - before),
                    "acquire", "closest-five", index.unsafe ? "unsafe" : mode == Chronos.Mode.OBSERVE ? "native"
                            : hits == before ? "miss" : mode == Chronos.Mode.SHADOW ? "matched" : "applied");
            return result;
        } finally {
            types = null;
            ACTIVE.remove();
        }
    }

    Map<String, Object> snapshot() {
        return Map.of("queries", queries, "results", results, "columns", columns, "hits", hits, "invalidations", index.invalidations,
                "unsafe", index.unsafe, "cpu", cpu, "nanos", nanos, "height", top - bottom);
    }
}
