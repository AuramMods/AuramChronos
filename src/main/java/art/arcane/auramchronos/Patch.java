package art.arcane.auramchronos;

import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

/**
 * One small change to how the game or another mod reaches an answer, and whether it is in use. A test world runs the
 * original beside it on a share of the calls. If the two disagree, the patch says which it was and stays off, so one
 * launch can check many of them.
 */
public final class Patch {
    /** Compare one call in this many with the original. Zero outside test worlds, where nothing here costs anything. */
    public static final int EVERY = Integer.getInteger("auramchronos.check", 0);
    private static final Map<String, Patch> ALL = new TreeMap<>();

    public final String name;
    // Read on every call, so it is a plain field that changes only when Chronos is switched.
    private boolean on;
    private boolean wrong;
    private long calls;
    private final Costs quick = new Costs(), original = new Costs();
    private long differences, sharedNanos, sharings;

    private static java.util.function.Predicate<String> switches = name -> false;

    private Patch(String name) {
        this.name = name;
        on = switches.test(name);
    }

    public static synchronized Patch named(String name) { return ALL.computeIfAbsent(name, Patch::new); }
    static synchronized Collection<Patch> all() { return java.util.List.copyOf(ALL.values()); }

    /** Applies the world's switches. The names are the ones /chronosdebug family lists. */
    static synchronized void refresh(MinecraftServer server) {
        switches = name -> MachineEngine.allows(server, name);
        for (var patch : ALL.values()) patch.on = !patch.wrong && switches.test(patch.name);
    }

    public boolean on() { return on; }

    private static final java.util.List<Runnable> ENDINGS = new java.util.ArrayList<>();

    /** Runs when a server has stopped. Whatever a patch remembers about a world would otherwise keep that world in memory. */
    public static synchronized void whenStopped(Runnable forget) { ENDINGS.add(forget); }

    static synchronized void stopped() {
        ENDINGS.forEach(Runnable::run);
        // The switches of the last world know its server, and would keep it in memory on the title screen.
        switches = name -> false;
        for (var patch : ALL.values()) patch.on = false;
    }

    /** Whether to run the original beside this call. */
    public boolean checking() { return EVERY > 0 && ++calls % EVERY == 0; }

    /** Times of one call both ways, in nanoseconds. */
    public void compare(long patched, long native_) {
        quick.add(patched);
        original.add(native_);
    }

    /** Time for something several calls make use of. It is reported by itself, or it would hide in one call out of many. */
    public void shared(long nanos) {
        sharedNanos += nanos;
        sharings++;
    }

    /** The patch gave another answer than the original. It is off for the rest of the session. */
    public void wrong(Supplier<String> what) {
        if (++differences <= 3) LogUtils.getLogger().error("Chronos patch {} disagreed with the original and is off: {}", name, what.get());
        wrong = true;
        on = false;
    }

    /** What one call costs. A program that takes the core away in the middle shows up as a huge sample, so those are left out. */
    private static final class Costs {
        private final long[] counts = new long[64 * 8];
        private long samples;

        void add(long nanos) {
            nanos = Math.max(1, nanos);
            int high = 63 - Long.numberOfLeadingZeros(nanos);
            int fine = high < 3 ? 0 : (int) (nanos >>> high - 3) & 7;
            counts[high * 8 + fine]++;
            samples++;
        }

        /** The mean of all but the slowest one in a hundred. */
        double mean() {
            long left = samples - samples / 100, taken = 0;
            double total = 0;
            for (int index = 0; index < counts.length && taken < left; index++) {
                long here = Math.min(counts[index], left - taken);
                double low = Math.scalb(1.0, index / 8);
                total += here * low * (1 + (index % 8 + .5) / 8);
                taken += here;
            }
            return taken == 0 ? 0 : total / taken;
        }
    }

    /** For the test world's report. */
    public static Map<String, Object> report() {
        var result = new LinkedHashMap<String, Object>();
        for (var patch : all()) if (patch.calls > 0 || patch.differences > 0) result.put(patch.name, Map.of("calls", patch.calls, "checked", patch.quick.samples,
                "patchedNanos", patch.quick.mean(), "originalNanos", patch.original.mean(), "sharedNanos", patch.sharedNanos, "sharings", patch.sharings,
                "differences", patch.differences, "on", patch.on));
        return result;
    }

    public static void clear() {
        for (var patch : all()) {
            patch.calls = patch.sharedNanos = patch.sharings = 0;
            java.util.Arrays.fill(patch.quick.counts, 0);
            java.util.Arrays.fill(patch.original.counts, 0);
            patch.quick.samples = patch.original.samples = 0;
        }
    }
}
