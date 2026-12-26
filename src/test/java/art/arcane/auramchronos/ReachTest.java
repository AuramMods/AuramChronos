package art.arcane.auramchronos;

import com.google.common.collect.ImmutableSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.ai.village.poi.PoiSection;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.stream.IntStream;

import static org.junit.Assert.*;

public class ReachTest {
    private static final LevelHeightAccessor HEIGHTS = LevelHeightAccessor.create(-64, 384);

    private final Map<Long, PoiSection> sections = new HashMap<>();
    private int read;

    private Optional<PoiSection> section(long key) {
        read++;
        return Optional.ofNullable(sections.get(key));
    }

    /** What the game does. */
    private List<PoiRecord> everything(Holder<PoiType> kind, BlockPos pos, int distance) {
        return ChunkPos.rangeClosed(new ChunkPos(pos), Math.floorDiv(distance, 16) + 1)
                .flatMap(chunk -> IntStream.range(HEIGHTS.getMinSection(), HEIGHTS.getMaxSection()).boxed().map(height -> section(SectionPos.of(chunk, height).asLong()))
                        .filter(Optional::isPresent).flatMap(section -> section.get().getRecords(kind::equals, PoiManager.Occupancy.ANY)))
                .filter(record -> Math.abs(record.getPos().getX() - pos.getX()) <= distance && Math.abs(record.getPos().getZ() - pos.getZ()) <= distance)
                .filter(record -> record.getPos().distSqr(pos) <= distance * distance).toList();
    }

    @Test public void itFindsTheSamePlacesInTheSameOrderAndReadsLess() {
        var random = new Random(11);
        var trough = Holder.direct(new PoiType(ImmutableSet.of(), 1, 1));
        var bed = Holder.direct(new PoiType(ImmutableSet.of(), 1, 1));
        for (int count = 0; count < 4000; count++) {
            var pos = new BlockPos(random.nextInt(200) - 100, random.nextInt(384) - 64, random.nextInt(200) - 100);
            sections.computeIfAbsent(SectionPos.asLong(pos), key -> new PoiSection(() -> {})).add(pos, count % 3 == 0 ? trough : bed);
        }
        int found = 0, before = 0, after = 0;
        for (int round = 0; round < 400; round++) {
            var pos = new BlockPos(random.nextInt(160) - 80, random.nextInt(460) - 100, random.nextInt(160) - 80);
            int distance = random.nextInt(60);
            read = 0;
            var expected = everything(trough, pos, distance);
            before += read;
            read = 0;
            assertEquals(expected, Reach.near(this::section, HEIGHTS, trough::equals, pos, distance, PoiManager.Occupancy.ANY).toList());
            after += read;
            found += expected.size();
        }
        assertTrue("There has to be something to find", found > 1000);
        assertTrue(after + " reads instead of " + before, after * 3 < before);
    }
}
