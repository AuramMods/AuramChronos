package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Operations;
import art.arcane.auramchronos.api.PredictionLane;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.LongConsumer;
import java.util.function.LongFunction;
import java.util.function.Predicate;

final class AreaInputs {
    private record Entry(AABB bounds, Predicate<Object> matches, Interval.Handle handle) {}
    private static final Operations.Behavior<SectionMask.Bounds, SectionMask> COMPILE = SectionMask::new;
    private static final int HOT = 16;
    private final Long2ObjectOpenHashMap<Bucket> sections = new Long2ObjectOpenHashMap<>();
    private final Set<Bucket> hot = new LinkedHashSet<>();
    private long subscriptions, indexed, updates, lookups, tests, wakes;
    private long submitted, detached, interrupted, missed, consumed, queries, pruned;

    private final class Bucket {
        final long section;
        final Set<Entry> entries = new LinkedHashSet<>();
        int scans;
        PredictionLane lane;
        EngineTrace trace;
        PredictionLane.Forecast<SectionMask.Bounds, SectionMask> pending;
        SectionMask mask;
        Entry[] ordered;

        Bucket(long section) { this.section = section; }

        void changed() {
            if (scans >= HOT) hot.remove(this);
            scans = 0;
            if (pending != null) {
                interrupted++;
                retire();
            }
            mask = null;
            ordered = null;
        }

        private void retire() {
            if (pending.ticket() != null) lane.retire(this, pending.ticket());
            lane = null;
            trace = null;
            pending = null;
        }

        SectionMask.Bounds snapshot() {
            var bounds = new SectionMask.Bounds(section, entries.size());
            int index = 0;
            for (var entry : entries) bounds.set(index++, entry.bounds);
            detached += index;
            return bounds;
        }

        void resolve() {
            if (pending == null) return;
            var ticket = pending.ticket();
            if (ticket != null && lane.consume(this, ticket)) {
                mask = ticket.ready().value();
                ordered = entries.toArray(Entry[]::new);
                consumed++;
                if (trace != null) trace.arrival(ticket.priority().area(), ticket.ready().timing(), ordered.length);
            } else missed++;
            retire();
        }
    }

    void prepare(PredictionLane lane, int now, LongFunction<PredictionLane.Priority> rank, EngineTrace trace) {
        if (hot.isEmpty()) return;
        lane.collectDue(hot, bucket -> rank.apply(bucket.section), (bucket, priority) -> {
            if (bucket.scans < HOT) return null;
            bucket.scans = 0;
            bucket.pending = lane.offerForecast(bucket, now, priority, 768 + bucket.entries.size() * 64,
                    COMPILE, bucket::snapshot);
            if (bucket.pending != null) {
                bucket.lane = lane;
                bucket.trace = trace;
                submitted++;
            } else missed++;
            return bucket.pending;
        });
        hot.clear();
    }

    private static boolean cells(AABB box, LongConsumer visit) {
        int left = SectionPos.posToSectionCoord(box.minX), right = SectionPos.posToSectionCoord(box.maxX);
        int bottom = SectionPos.posToSectionCoord(box.minY), top = SectionPos.posToSectionCoord(box.maxY);
        int near = SectionPos.posToSectionCoord(box.minZ), far = SectionPos.posToSectionCoord(box.maxZ);
        if (right - left > 15 || top - bottom > 15 || far - near > 15) return false;
        for (int column = left; column <= right; column++)
            for (int row = near; row <= far; row++)
                for (int layer = bottom; layer <= top; layer++) visit.accept(SectionPos.asLong(column, layer, row));
        return true;
    }

    void watch(AABB bounds, Class<?> kind, Interval.Handle handle) {
        watch(bounds, kind::isInstance, handle);
    }

    void watch(AABB bounds, Predicate<Object> matches, Interval.Handle handle) {
        var entry = new Entry(bounds, matches, handle);
        if (!cells(bounds, key -> {
            var bucket = sections.computeIfAbsent(key, Bucket::new);
            if (bucket.entries.add(entry)) {
                bucket.changed();
                indexed++;
            }
        })) {
            handle.invalidate();
            return;
        }
        subscriptions++;
        handle.onRelease(() -> cells(bounds, key -> {
            var bucket = sections.get(key);
            if (bucket != null && bucket.entries.remove(entry)) {
                bucket.changed();
                if (bucket.entries.isEmpty()) sections.remove(key);
            }
        }));
    }

    void entered(Object entity, AABB box) {
        if (sections.isEmpty()) return;
        updates++;
        var matches = new LongConsumer() {
            Set<Interval.Handle> found;
            @Override public void accept(long key) {
                lookups++;
                var bucket = sections.get(key);
                if (bucket == null) return;
                bucket.resolve();
                if (bucket.mask != null) {
                    queries++;
                    long before = tests;
                    bucket.mask.candidates(box, index -> test(bucket.ordered[index]));
                    pruned += bucket.entries.size() - (tests - before);
                } else {
                    int size = bucket.entries.size();
                    if (size >= 64 && size <= 2048 && bucket.scans < HOT && hot.size() < 256 && ++bucket.scans == HOT)
                        hot.add(bucket);
                    for (var entry : bucket.entries) test(entry);
                }
            }
            private void test(Entry entry) {
                tests++;
                if (entry.bounds.intersects(box) && entry.matches.test(entity)) {
                    if (found == null) found = new LinkedHashSet<>();
                    found.add(entry.handle);
                }
            }
        };
        if (!cells(box, matches)) sections.keySet().forEach(matches);
        if (matches.found == null) return;
        wakes += matches.found.size();
        matches.found.forEach(Interval.Handle::invalidate);
    }

    void counts(Map<String, Long> stats) { counts(stats, "area."); }

    void counts(Map<String, Long> stats, String prefix) {
        stats.put(prefix + "sections", (long) sections.size());
        stats.put(prefix + "subscriptions", subscriptions);
        stats.put(prefix + "indexed", indexed);
        stats.put(prefix + "updates", updates);
        stats.put(prefix + "lookups", lookups);
        stats.put(prefix + "tests", tests);
        stats.put(prefix + "wakes", wakes);
        stats.put(prefix + "maskSubmitted", submitted);
        stats.put(prefix + "maskBounds", detached);
        stats.put(prefix + "maskInterrupted", interrupted);
        stats.put(prefix + "maskMissed", missed);
        stats.put(prefix + "maskConsumed", consumed);
        stats.put(prefix + "maskQueries", queries);
        stats.put(prefix + "maskPruned", pruned);
    }
}
