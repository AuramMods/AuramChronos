package art.arcane.auramchronos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

final class NavigationBursts {
    record Call(long request, long parent, long subject, String dimension, int chunkX, int chunkZ, String caller,
                String outcome, long start, long elapsed, long cpu, long allocated, int searches, long searchNanos,
                long longestSearch, int visits, int expansions, long neighborNanos, int lookups, int types, long typeNanos,
                int cells, int repeatedCells, int collisions, long collisionNanos, long eventNanos, int hazards,
                long hazardNanos, long validationNanos, Map<String, Integer> decisions) {}

    private static final class Burst {
        final int tick;
        final List<Call> calls = new ArrayList<>();
        long elapsed;
        int omitted;

        Burst(int tick) { this.tick = tick; }

        void add(Call call) {
            if (call.parent == 0) elapsed += call.elapsed;
            if (calls.size() < 128) calls.add(call);
            else {
                omitted++;
                int shortest = 0;
                for (int index = 1; index < calls.size(); index++) {
                    if (calls.get(index).elapsed < calls.get(shortest).elapsed) shortest = index;
                }
                if (call.elapsed > calls.get(shortest).elapsed) calls.set(shortest, call);
            }
        }

        Map<String, Object> snapshot() {
            return Map.of("tick", tick, "elapsed", elapsed, "omitted", omitted, "calls", List.copyOf(calls));
        }
    }

    private static final Comparator<Burst> ORDER = Comparator.comparingLong(burst -> burst.elapsed);
    private final PriorityQueue<Burst> worst = new PriorityQueue<>(ORDER);
    private Burst current;
    private long observed;

    void add(int tick, Call call) {
        if (current == null || current.tick != tick) {
            if (current != null) {
                worst.add(current);
                if (worst.size() > 16) worst.remove();
            }
            current = new Burst(tick);
            observed++;
        }
        current.add(call);
    }

    Map<String, Object> snapshot() {
        var ticks = new ArrayList<>(worst);
        if (current != null) ticks.add(current);
        ticks.sort(ORDER.reversed());
        return Map.of("observed", observed, "worst", ticks.stream().limit(16).map(Burst::snapshot).toList());
    }
}
