package art.arcane.auramchronos;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.BiomeManager;
import art.arcane.auramchronos.api.PredictionLane;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static art.arcane.auramchronos.ExplorerCorners.*;
import static art.arcane.auramchronos.api.PredictionLane.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ExplorerCornersTest {
    private static final Band ORIGIN = new Band(104729, -65, 52);
    private static final Priority DUE = new Priority(new Area("world", 0, 0), 20, 0, 0);

    @Test public void everyZoomTwoSampleRequestsTheExactVanillaQuart() {
        var kernel = new ExplorerCorners();
        var position = new BlockPos.MutableBlockPos();
        for (long seed : new long[]{0, 104729, -37, Long.MAX_VALUE, Long.MIN_VALUE}) {
            var expected = new BlockPos.MutableBlockPos();
            var manager = new BiomeManager((quartX, quartY, quartZ) -> {
                expected.set(quartX, quartY, quartZ);
                return null;
            }, seed);
            for (int origin : new int[]{-7499900, -65, 0, 7499800}) {
                var shared = new Scratch();
                for (int band = 0; band < BANDS; band++) {
                    var input = new Band(seed, origin, -origin + band * ROWS);
                    var corners = kernel.compute(input);
                    var inline = shared.compute(input);
                    for (int pixel = 0; pixel < PIXELS; pixel++) {
                        int quartX = input.quartX() + pixel % WIDTH;
                        int quartZ = input.quartZ() + pixel / WIDTH;
                        manager.getBiome(position.set((quartX + 1) * 4, 0, (quartZ + 1) * 4));
                        int corner = corners.at(pixel);
                        assertEquals(corner, inline.at(pixel));
                        assertEquals(expected.getX(), quartX + (corner >> 2));
                        assertEquals(expected.getY(), -1 + ((corner >> 1) & 1));
                        assertEquals(expected.getZ(), quartZ + (corner & 1));
                    }
                }
            }
        }
    }

    @Test(timeout = 10000) public void stalledAndDeclinedJobsNeverDelayTheOwnerOrOverwriteItsCache() throws Exception {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var lane = new PredictionLane(new Limits(1, 1, RESERVATION, 8, 8, Long.MAX_VALUE))) {
            var cache = new ExplorerBands.Cache(lane, 1);
            var plan = new ExplorerBands(cache, ORIGIN, DUE, input -> {
                started.countDown();
                try {
                    if (!release.await(6, TimeUnit.SECONDS)) throw new IllegalStateException();
                } catch (InterruptedException exception) {
                    throw new IllegalStateException(exception);
                }
                return new ExplorerCorners().compute(input);
            });
            assertTrue(started.await(3, TimeUnit.SECONDS));
            for (int index = 0; index < BANDS; index++) {
                verify(plan.select(), index, index == 0 ? "inline" : index == 1 ? "late" : "declined");
            }
            var repeat = new ExplorerBands(cache, ORIGIN, DUE, new ExplorerCorners());
            for (int index = 0; index < BANDS; index++) verify(repeat.select(), index, "reused");
            assertEquals(1, lane.status().submitted());
            assertEquals(RESERVATION, lane.status().bytes());
            release.countDown();
            while (lane.status().held() != 0) Thread.yield();
            assertEquals(0, lane.status().bytes());
            for (var changed : new Band[]{new Band(12, -65, 52), new Band(104729, -64, 52), new Band(104729, -65, 53)}) {
                var other = new ExplorerBands(cache, changed, DUE, new ExplorerCorners());
                assertEquals("inline", other.select().reason());
                other.abandon();
            }
        } finally { release.countDown(); }
    }

    @Test(timeout = 10000) public void nestedPreviewCannotStealOrCancelOuterBands() throws Exception {
        var release = new CountDownLatch(1);
        var entered = new CountDownLatch(1);
        try (var lane = new PredictionLane(new Limits(3, 32, RESERVATION * 32, 32, 32, Long.MAX_VALUE))) {
            var cache = new ExplorerBands.Cache(lane, 2);
            var outer = new ExplorerBands(cache, ORIGIN, DUE, input -> {
                if (input.quartZ() == ORIGIN.quartZ() + ROWS) {
                    entered.countDown();
                    try {
                        if (!release.await(6, TimeUnit.SECONDS)) throw new IllegalStateException();
                    } catch (InterruptedException exception) {
                        throw new IllegalStateException(exception);
                    }
                }
                return new ExplorerCorners().compute(input);
            });
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            while (lane.status().completed() < BANDS - 2 || lane.status().running() != 1) Thread.yield();
            verify(outer.select(), 0, "inline");
            var nested = new ExplorerBands(cache, ORIGIN, DUE, new ExplorerCorners());
            for (int index = 0; index < BANDS; index++) verify(nested.select(), index, index == 0 ? "inline" : "declined");
            assertEquals(BANDS - 1, lane.status().held());
            verify(outer.select(), 1, "late");
            for (int index = 2; index < BANDS; index++) verify(outer.select(), index, "accepted");
            release.countDown();
            while (lane.status().held() != 0) Thread.yield();
            assertEquals(0, lane.status().bytes());
        } finally { release.countDown(); }
    }

    @Test(timeout = 10000) public void failedBandsAndRetiredSessionFallBackToExactInlineResults() {
        try (var lane = new PredictionLane(new Limits(2, BANDS, RESERVATION * BANDS, BANDS, BANDS, Long.MAX_VALUE))) {
            var plan = new ExplorerBands(new ExplorerBands.Cache(lane, 2), ORIGIN, DUE, input -> {
                if (input.quartZ() == ORIGIN.quartZ() + ROWS) throw new IllegalStateException();
                return new ExplorerCorners().compute(input);
            });
            while (lane.status().completed() != BANDS - 1 || lane.status().running() != 0) Thread.yield();
            verify(plan.select(), 0, "inline");
            verify(plan.select(), 1, "kernel-failed");
            var used = plan.select();
            verify(used, 2, "accepted");
            assertTrue(used.timing().worker().startsWith("Chronos-"));
            lane.close();
            for (int index = 3; index < BANDS; index++) verify(plan.select(), index, "late");
            assertEquals(0, lane.status().held());
        }
    }

    private static void verify(ExplorerBands.Selection selection, int index, String expected) {
        assertEquals(expected, selection.reason());
        var input = new Band(ORIGIN.seed(), ORIGIN.quartX(), ORIGIN.quartZ() + index * ROWS);
        var reference = new ExplorerCorners().compute(input);
        for (int pixel = 0; pixel < PIXELS; pixel++) assertEquals(reference.at(pixel), selection.corners().at(pixel));
    }
}
