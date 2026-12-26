package art.arcane.auramchronos.mods;

import net.minecraft.core.BlockPos;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;

import static org.junit.Assert.*;

public class BewitchmentTest {
    /** What the mod does. */
    private static BlockPos everything(BlockPos origin, int radius, Predicate<BlockPos> wanted) {
        var found = new HashSet<BlockPos>();
        for (int x = -radius; x <= radius; x++) for (int y = -radius; y <= radius; y++) for (int z = -radius; z <= radius; z++)
            if (wanted.test(origin.offset(x, y, z))) found.add(origin.offset(x, y, z));
        BlockPos nearest = null;
        for (var pos : found) if (nearest == null || pos.distSqr(origin) < nearest.distSqr(origin)) nearest = pos;
        return nearest;
    }

    @Test public void theNearestSigilIsTheOneTheModWouldTake() {
        var random = new Random(3);
        int found = 0;
        for (int round = 0; round < 400; round++) {
            var places = new ArrayList<Long>();
            for (int count = random.nextInt(40); count > 0; count--) places.add(new BlockPos(random.nextInt(24) - 12, random.nextInt(24) - 12, random.nextInt(24) - 12).asLong());
            // Some of them hold another kind of sigil.
            Predicate<BlockPos> wanted = pos -> places.contains(pos.asLong()) && (pos.getX() + pos.getY()) % 3 != 0;
            var origin = new BlockPos(random.nextInt(8) - 4, random.nextInt(8) - 4, random.nextInt(8) - 4);
            var expected = everything(origin, 5, wanted);
            assertEquals(expected, Bewitchment.nearest(places, origin, 5, wanted));
            if (expected != null) found++;
        }
        assertTrue(found > 100);
        assertNull(Bewitchment.nearest(List.of(), BlockPos.ZERO, 16, pos -> true));
    }
}
