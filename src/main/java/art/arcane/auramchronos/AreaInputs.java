package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Interval;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.LongConsumer;
import java.util.function.Predicate;

final class AreaInputs {
    private record Entry(AABB bounds, Predicate<Object> matches, Interval.Handle handle) {}
    private final Long2ObjectOpenHashMap<Set<Entry>> sections = new Long2ObjectOpenHashMap<>();
    private long subscriptions, indexed, updates, lookups, tests, wakes;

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
            if (sections.computeIfAbsent(key, ignored -> new LinkedHashSet<>()).add(entry)) indexed++;
        })) {
            handle.invalidate();
            return;
        }
        subscriptions++;
        handle.onRelease(() -> cells(bounds, key -> {
            var entries = sections.get(key);
            if (entries != null && entries.remove(entry) && entries.isEmpty()) sections.remove(key);
        }));
    }

    void entered(Object entity, AABB box) {
        if (sections.isEmpty()) return;
        updates++;
        var matches = new LongConsumer() {
            Set<Interval.Handle> found;
            @Override public void accept(long key) {
                lookups++;
                var entries = sections.get(key);
                if (entries == null) return;
                for (var entry : entries) {
                    tests++;
                    if (entry.bounds.intersects(box) && entry.matches.test(entity)) {
                        if (found == null) found = new LinkedHashSet<>();
                        found.add(entry.handle);
                    }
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
    }
}
