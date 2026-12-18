package art.arcane.auramchronos.smoke;

import com.google.gson.Gson;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class ChronosSaves {
    public static final boolean ENABLED = Boolean.getBoolean("lab.saveCensus");
    private static final ThreadLocal<ChronosSaves> WINDOW = new ThreadLocal<>();
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();
    private final List<Write> writes = new ArrayList<>();
    private int dropped;
    private transient Scope current;

    private record Write(int tick, String dimension, int chunkX, int chunkZ, boolean full,
                         long ownerNanos, long elapsedNanos, int calls, List<Section> local) {}
    private record Section(int ordinal, int bits, int bytes, long leadNanos, long ownerNanos) {}

    public static final class Scope {
        private final List<Section> local = new ArrayList<>();
        private int calls;
        private final long start = System.nanoTime();

        public long clock() { return THREADS.getCurrentThreadCpuTime(); }
        public void section(int bits, int bytes, long lead, long cpu) {
            local.add(new Section(calls, bits, bytes, lead - start, cpu));
        }
    }

    static void begin() { WINDOW.set(new ChronosSaves()); }

    static void finish(String prefix) throws IOException {
        var window = WINDOW.get();
        WINDOW.remove();
        Files.writeString(Path.of(prefix + "-saves.json"), new Gson().toJson(window));
    }

    public static Scope blockSection() {
        var window = WINDOW.get();
        if (window == null || window.current == null) return null;
        window.current.calls++;
        return window.current;
    }

    public static CompoundTag write(ServerLevel level, ChunkAccess chunk, Operation<CompoundTag> original) {
        var window = WINDOW.get();
        if (window == null || !level.getServer().isSameThread()) return original.call(level, chunk);
        var outer = window.current;
        if (outer != null || window.writes.size() >= 8192) {
            window.dropped++;
            window.current = null;
            try {
                return original.call(level, chunk);
            } finally {
                window.current = outer;
            }
        }
        var scope = new Scope();
        window.current = scope;
        try {
            long start = scope.clock();
            var result = original.call(level, chunk);
            long cpu = scope.clock() - start;
            long elapsed = System.nanoTime() - scope.start;
            var pos = chunk.getPos();
            window.writes.add(new Write(level.getServer().getTickCount(), level.dimension().location().toString(),
                    pos.x, pos.z, chunk.getClass() == LevelChunk.class, cpu, elapsed, scope.calls, scope.local));
            return result;
        } finally {
            window.current = null;
        }
    }
}
