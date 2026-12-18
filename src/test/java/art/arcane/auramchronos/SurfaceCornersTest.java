package art.arcane.auramchronos;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.BiomeManager;
import org.junit.Test;

import static art.arcane.auramchronos.SurfaceCorners.*;
import static org.junit.Assert.assertEquals;

public class SurfaceCornersTest {
    @Test public void everyColumnAndHeightRemainderMatchesTheVanillaBiomeSource() {
        var position = new BlockPos.MutableBlockPos();
        var expected = new BlockPos.MutableBlockPos();
        for (long seed : new long[]{104729, 0, -1, Long.MAX_VALUE, Long.MIN_VALUE}) {
            var manager = new BiomeManager((quartX, quartY, quartZ) -> {
                expected.set(quartX, quartY, quartZ);
                return null;
            }, seed);
            for (int origin : new int[]{-29999998, -64, 319, 29999873}) {
                for (int height : new int[]{-64, -61, 62, 317, 319}) {
                    var strip = new Strip(seed, origin, height, -origin - SIZE);
                    var result = new SurfaceCorners().compute(strip);
                    for (int column = 0; column < WIDTH; column++) {
                        for (int row = 0; row < SIZE; row++) {
                            position.set(strip.minX() + column, height, strip.minZ() + row);
                            manager.getBiome(position);
                            int corner = result.at(column, row);
                            assertEquals(expected.getX(), ((position.getX() - 2) >> 2) + (corner >> 2));
                            assertEquals(expected.getY(), ((height - 2) >> 2) + ((corner >> 1) & 1));
                            assertEquals(expected.getZ(), ((position.getZ() - 2) >> 2) + (corner & 1));
                        }
                    }
                }
            }
        }
    }
}
