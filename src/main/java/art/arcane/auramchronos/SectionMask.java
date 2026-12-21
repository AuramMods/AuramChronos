package art.arcane.auramchronos;

import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;

import java.util.function.IntConsumer;

final class SectionMask {
    record Bounds(int east, int up, int south, double[] coordinates) {
        Bounds(long section, int size) {
            this(SectionPos.x(section) << 4, SectionPos.y(section) << 4, SectionPos.z(section) << 4, new double[size * 6]);
        }

        void set(int index, AABB box) {
            int offset = index * 6;
            coordinates[offset] = box.minX;
            coordinates[offset + 1] = box.maxX;
            coordinates[offset + 2] = box.minY;
            coordinates[offset + 3] = box.maxY;
            coordinates[offset + 4] = box.minZ;
            coordinates[offset + 5] = box.maxZ;
        }
    }

    private final int east, up, south;
    private final long[] slices;

    SectionMask(Bounds input) {
        east = input.east;
        up = input.up;
        south = input.south;
        var coordinates = input.coordinates;
        slices = new long[48 * ((coordinates.length / 6 + 63) / 64)];
        for (int offset = 0; offset < coordinates.length; offset += 6) {
            int index = offset / 6;
            int word = (index / 64) * 48;
            long bit = 1L << (index % 64);
            mark(word, bit, coordinates[offset], coordinates[offset + 1], east);
            mark(word + 16, bit, coordinates[offset + 2], coordinates[offset + 3], up);
            mark(word + 32, bit, coordinates[offset + 4], coordinates[offset + 5], south);
        }
    }

    private static int cell(double coordinate, int origin) {
        return Math.min(15, Math.max(0, (int) (coordinate - origin)));
    }

    private void mark(int word, long bit, double min, double max, int origin) {
        int last = word + cell(max, origin);
        for (int index = word + cell(min, origin); index <= last; index++) slices[index] |= bit;
    }

    private long union(int word, int first, int last) {
        long mask = slices[word + first];
        for (int index = first + 1; index <= last; index++) mask |= slices[word + index];
        return mask;
    }

    void candidates(AABB box, IntConsumer visit) {
        int left = cell(box.minX, east), right = cell(box.maxX, east);
        int bottom = cell(box.minY, up), top = cell(box.maxY, up);
        int near = cell(box.minZ, south), far = cell(box.maxZ, south);
        for (int word = 0; word < slices.length; word += 48) {
            long bits = union(word, left, right) & union(word + 16, bottom, top) & union(word + 32, near, far);
            while (bits != 0) {
                visit.accept(word / 48 * 64 + Long.numberOfTrailingZeros(bits));
                bits &= bits - 1;
            }
        }
    }
}
