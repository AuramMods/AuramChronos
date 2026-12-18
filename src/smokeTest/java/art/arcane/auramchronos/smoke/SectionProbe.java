package art.arcane.auramchronos.smoke;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongSortedSet;
import net.minecraft.core.SectionPos;

public final class SectionProbe {
    public static final boolean ENABLED = Boolean.getBoolean("lab.sectionProbe");
    private static final ThreadLocal<SectionProbe> ACTIVE = new ThreadLocal<>();
    private long stripes, wide, empty, samples, misses, nativeNanos, directNanos, visited;

    public static SectionProbe active() { return ACTIVE.get(); }

    public static void set(SectionProbe probe) {
        if (probe == null) ACTIVE.remove();
        else ACTIVE.set(probe);
    }

    public void check(LongSortedSet ids, Long2ObjectMap<?> sections, long first, long last,
                      int minY, int minZ, int maxY, int maxZ) {
        stripes++;
        if (maxY < minY || maxZ < minZ || maxY - minY > 1 || maxZ - minZ > 1 || last == Long.MAX_VALUE) {
            wide++;
            return;
        }
        int column = SectionPos.x(first);
        if (first != SectionPos.asLong(column, 0, 0) || last != SectionPos.asLong(column, -1, -1))
            throw new AssertionError("Unexpected entity section range");
        if (stripes % 17 != 1) {
            if (absent(sections, column, minY, minZ, maxY, maxZ)) empty++;
            return;
        }
        boolean reverse = (samples++ & 1) != 0;
        long start = System.nanoTime();
        boolean before = reverse ? absent(sections, column, minY, minZ, maxY, maxZ)
                : scan(ids, first, last, minY, minZ, maxY, maxZ);
        long middle = System.nanoTime();
        boolean after = reverse ? scan(ids, first, last, minY, minZ, maxY, maxZ)
                : absent(sections, column, minY, minZ, maxY, maxZ);
        long end = System.nanoTime();
        if (before != after) throw new AssertionError("Section lookup disagreed with sorted stripe");
        if (before) {
            empty++;
            misses++;
            nativeNanos += reverse ? end - middle : middle - start;
            directNanos += reverse ? middle - start : end - middle;
        }
    }

    private static boolean absent(Long2ObjectMap<?> sections, int column, int minY, int minZ, int maxY, int maxZ) {
        for (int sectionZ = minZ; sectionZ <= maxZ; sectionZ++)
            for (int sectionY = minY; sectionY <= maxY; sectionY++)
                if (sections.get(SectionPos.asLong(column, sectionY, sectionZ)) != null) return false;
        return true;
    }

    private boolean scan(LongSortedSet ids, long first, long last, int minY, int minZ, int maxY, int maxZ) {
        var iterator = ids.subSet(first, last + 1).iterator();
        int count = 0;
        while (iterator.hasNext()) {
            long key = iterator.nextLong();
            count++;
            int sectionY = SectionPos.y(key);
            int sectionZ = SectionPos.z(key);
            if (sectionY >= minY && sectionY <= maxY && sectionZ >= minZ && sectionZ <= maxZ) return false;
        }
        visited += count;
        return true;
    }
}
