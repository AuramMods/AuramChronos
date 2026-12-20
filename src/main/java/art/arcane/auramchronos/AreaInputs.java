package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Interval;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.LongConsumer;

final class AreaInputs {
    private record Entry(AABB bounds, Class<?> kind, Interval.Handle handle) {}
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
        var entry = new Entry(bounds, kind, handle);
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
                    if (entry.kind.isInstance(entity) && entry.bounds.intersects(box)) {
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

    void counts(Map<String, Long> stats) {
        stats.put("area.sections", (long) sections.size());
        stats.put("area.subscriptions", subscriptions);
        stats.put("area.indexed", indexed);
        stats.put("area.updates", updates);
        stats.put("area.lookups", lookups);
        stats.put("area.tests", tests);
        stats.put("area.wakes", wakes);
    }
}
