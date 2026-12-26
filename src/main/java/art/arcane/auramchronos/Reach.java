package art.arcane.auramchronos;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.ai.village.poi.PoiSection;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;

import java.util.ArrayList;
import java.util.Optional;
import java.util.function.LongFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Beds, hives, workplaces and troughs near a block. The game reads every height of every chunk around and only then
 * looks at the distance, so an animal looking ten blocks far reads the whole world above and below it.
 */
public final class Reach {
    private static final Patch PATCH = Patch.named("places");

    private Reach() {}

    public static Stream<PoiRecord> places(LongFunction<Optional<PoiSection>> sections, LevelHeightAccessor heights, Predicate<Holder<PoiType>> kind, BlockPos pos, int distance,
                                           PoiManager.Occupancy occupancy, Supplier<Stream<PoiRecord>> original) {
        if (!PATCH.on()) return original.get();
        // The caller may hand over a position it goes on moving.
        var from = pos.immutable();
        if (!PATCH.checking()) return near(sections, heights, kind, from, distance, occupancy);
        long start = System.nanoTime();
        var found = near(sections, heights, kind, from, distance, occupancy).toList();
        long middle = System.nanoTime();
        var expected = original.get().toList();
        PATCH.compare(middle - start, System.nanoTime() - middle);
        if (!found.equals(expected)) PATCH.wrong(() -> found.size() + " places instead of " + expected.size() + " within " + distance + " of " + from);
        return expected.stream();
    }

    // The same chunks in the same order, and the heights from the bottom up. One chunk is read at a time, as before.
    static Stream<PoiRecord> near(LongFunction<Optional<PoiSection>> sections, LevelHeightAccessor heights, Predicate<Holder<PoiType>> kind, BlockPos pos, int distance, PoiManager.Occupancy occupancy) {
        int low = Math.max(heights.getMinSection(), SectionPos.blockToSectionCoord(pos.getY() - distance));
        int high = Math.min(heights.getMaxSection() - 1, SectionPos.blockToSectionCoord(pos.getY() + distance));
        double reach = distance * distance;
        return ChunkPos.rangeClosed(new ChunkPos(pos), Math.floorDiv(distance, 16) + 1).filter(chunk -> away(chunk, pos) <= reach).flatMap(chunk -> {
            ArrayList<PoiRecord> found = null;
            for (int height = low; height <= high; height++) {
                var section = sections.apply(SectionPos.asLong(chunk.x, height, chunk.z));
                if (section.isEmpty()) continue;
                if (found == null) found = new ArrayList<>();
                section.get().getRecords(kind, occupancy).filter(record -> record.getPos().distSqr(pos) <= reach).forEach(found::add);
            }
            return found == null ? null : found.stream();
        });
    }

    private static double away(ChunkPos chunk, BlockPos pos) {
        double x = Math.max(0, Math.max(chunk.getMinBlockX() - pos.getX(), pos.getX() - chunk.getMaxBlockX()));
        double z = Math.max(0, Math.max(chunk.getMinBlockZ() - pos.getZ(), pos.getZ() - chunk.getMaxBlockZ()));
        return x * x + z * z;
    }
}
