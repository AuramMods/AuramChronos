package art.arcane.auramchronos;

import art.arcane.auramchronos.api.WalkSearch;
import net.minecraft.core.BlockPos;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.Target;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.junit.Test;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static art.arcane.auramchronos.api.WalkSearch.*;
import static org.junit.Assert.*;

public class WalkSearchTest {
    private static final WalkSearch SEARCH = new WalkSearch();

    private static byte[] room(int width, int depth) {
        var cells = new byte[width * depth];
        for (int index = 0; index < cells.length; index++) {
            if (index < width || index >= cells.length - width || index % width == 0 || index % width == width - 1)
                cells[index] = WALL;
        }
        return cells;
    }

    @Test public void returnsBothTiedGoalsAndRejectsUnseenChangesAwayFromWinningPath() {
        byte[] cells = room(7, 7);
        Point origin = new Point(0, 0, 0), corner = new Point(-3, 0, -3);
        var goals = List.of(new Point(2, 9, 0), new Point(-2, 9, 0));
        long[] lifetimes = {10, 20, 30};
        var terrain = new Terrain(corner, 7, 7, cells, lifetimes);
        var input = new Input(terrain, origin, goals, 48, 1, 768);
        assertTrue(terrain.matches(corner, cells, lifetimes));
        assertFalse(terrain.matches(origin, cells, lifetimes));
        lifetimes[2]++;
        assertFalse(terrain.matches(corner, cells, lifetimes));
        lifetimes[2]--;
        cells[8] = UNKNOWN;
        assertFalse(terrain.matches(corner, cells, lifetimes));
        Result result = SEARCH.compute(input);
        assertEquals(25, result.visited());
        assertEquals(2, result.winners().size());
        for (var goal : goals) {
            var route = result.forTarget(goal);
            assertEquals(9, route.gap());
            assertEquals(origin, route.nodes().get(0).point());
            assertEquals(3, route.nodes().size());
        }
        assertTrue(SEARCH.compute(new Input(new Terrain(corner, 7, 7, cells, lifetimes), origin, goals, 48, 1, 768)).winners().isEmpty());
        Arrays.fill(cells, FLOOR);
        assertTrue(SEARCH.compute(new Input(new Terrain(corner, 7, 7, cells, lifetimes), origin, goals, 48, 1, 768)).winners().isEmpty());
        assertTrue(SEARCH.compute(new Input(terrain, origin, List.of(new Point(0, 2, 0)), 48, 1, 768)).winners().isEmpty());
    }

    @Test public void matchesNativeHeapAndPathMetadataAcrossSearchBudgets() throws Exception {
        var find = PathFinder.class.getDeclaredMethod("findPath", ProfilerFiller.class, Node.class, Map.class,
                float.class, int.class, float.class);
        find.setAccessible(true);
        var random = new Random(4967783L);
        for (int trial = 0; trial < 120; trial++) {
            int width = 9 + random.nextInt(17), depth = 9 + random.nextInt(10);
            int height = -33 + trial % 41;
            byte[] cells = room(width, depth);
            for (int index = 0; index < cells.length; index++) {
                if (cells[index] == FLOOR && random.nextInt(6) == 0) cells[index] = WALL;
            }
            int center = depth / 2 * width + width / 2;
            cells[center] = FLOOR;
            if (trial % 2 == 0) {
                for (int row = 1; row < 4; row++) Arrays.fill(cells, row * width + 1, row * width + 4, FLOOR);
                cells[2 * width + 2] = STEP;
            }
            int limit = trial % 3 == 0 ? 768 : random.nextInt(95) + 1;
            float range = trial % 4 == 0 ? 4 : 48;
            var goals = List.of(new Point(-2, height + 7, -2), new Point(3 - width, height - 6, -3),
                    new Point(-width / 2, height + 8, 3 - depth));
            var terrain = new Terrain(new Point(-width, height, -depth), width, depth, cells, new long[0]);
            var origin = new Point(center % width - width, height, center / width - depth);
            var result = SEARCH.compute(new Input(terrain, origin, goals, range, 1, limit));
            var evaluator = new WalkNodeEvaluator() {
                private final int[] offsets = {width, -1, 1, -width, -width - 1, -width + 1, width - 1, width + 1};

                @Override public Node getStart() { return getNode(origin.east(), origin.height(), origin.south()); }

                @Override public int getNeighbors(Node[] neighbors, Node current) {
                    int count = 0, from = current.x + width + (current.z + depth) * width;
                    for (int offset : offsets) {
                        int cell = from + offset;
                        if (cells[cell] == WALL) continue;
                        if (Math.abs(offset) == width - 1 || Math.abs(offset) == width + 1) {
                            int vertical = Integer.signum(offset) * width;
                            byte ahead = cells[from + vertical], beside = cells[cell - vertical];
                            if (ahead < 0 || beside < 0 || ahead > cells[from] || beside > cells[from]) continue;
                        }
                        Node node = getNode(cell % width - width, height + cells[cell], cell / width - depth);
                        node.type = BlockPathTypes.WALKABLE;
                        if (!node.closed) neighbors[count++] = node;
                    }
                    return count;
                }
            };
            var targets = new LinkedHashMap<Target, BlockPos>();
            for (Point goal : goals) targets.put(new Target(new Node(goal.east(), goal.height(), goal.south())),
                    new BlockPos(goal.east(), goal.height(), goal.south()));
            Node start = evaluator.getStart();
            start.type = BlockPathTypes.WALKABLE;
            Path actual = (Path) find.invoke(new PathFinder(evaluator, limit), InactiveProfiler.INSTANCE, start, targets, range, 1, 1f);
            var route = result.winners().get(0);
            assertEquals(new BlockPos(route.target().east(), route.target().height(), route.target().south()), actual.getTarget());
            assertEquals(route.gap(), actual.getDistToTarget(), 0);
            assertEquals(route.nodes().size(), actual.getNodeCount());
            for (int index = 0; index < actual.getNodeCount(); index++) {
                Node node = actual.getNode(index);
                assertEquals(new Step(new Point(node.x, node.y, node.z), node.g, node.h, node.f, node.walkedDistance,
                        node.heapIdx, node.closed), route.nodes().get(index));
            }
        }
    }
}
