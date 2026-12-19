package art.arcane.auramchronos.api;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class WalkSearch implements Operations.Kernel<WalkSearch.Input, WalkSearch.Result> {
    public static final byte UNKNOWN = -2, WALL = -1, FLOOR = 0, STEP = 1;
    public record Point(int east, int height, int south) {}
    public record Step(Point point, float cost, float heuristic, float score, float walked, int heapIndex, boolean closed) {}
    public record Route(Point target, int gap, List<Step> nodes) {
        public Route { nodes = List.copyOf(nodes); }
    }
    public record Result(List<Route> winners, int visited) {
        public Result { winners = List.copyOf(winners); }
        public Route forTarget(Point target) {
            for (Route route : winners) if (route.target.equals(target)) return route;
            return null;
        }
    }

    public static final class Terrain {
        private final int width, depth;
        private final Point corner;
        private final byte[] columns;
        private final long[] sources;

        public Terrain(Point corner, int width, int depth, byte[] columns, long[] sources) {
            if (width < 3 || depth < 3 || width > 64 || depth > 64 || columns.length != width * depth)
                throw new IllegalArgumentException("Invalid walk grid");
            this.corner = corner;
            this.width = width;
            this.depth = depth;
            this.columns = columns.clone();
            this.sources = sources.clone();
        }

        public boolean matches(Point corner, byte[] columns, long[] sources) {
            return this.corner.equals(corner) && Arrays.equals(this.sources, sources) && Arrays.equals(this.columns, columns);
        }
    }

    public record Input(Terrain terrain, Point origin, List<Point> targets, float range, int tolerance, int limit) {
        public Input {
            if (targets.isEmpty() || targets.size() > 5 || !(range > 0 && range <= 64) || tolerance < 0 || limit < 1 || limit > 1024)
                throw new IllegalArgumentException("Invalid walk request");
            targets = List.copyOf(targets);
        }
    }

    @Override public Result compute(Input input) {
        Terrain terrain = input.terrain;
        int east = input.origin.east - terrain.corner.east, south = input.origin.south - terrain.corner.south;
        if (east < 0 || east >= terrain.width || south < 0 || south >= terrain.depth) return new Result(List.of(), 0);
        int start = east + south * terrain.width;
        if (terrain.columns[start] != FLOOR || input.origin.height != terrain.corner.height) return new Result(List.of(), 0);
        for (Point target : input.targets) {
            long delta = (long) target.height - input.origin.height;
            if (delta >= -input.tolerance && delta <= input.tolerance + 1L) return new Result(List.of(), 0);
        }
        return new Search(input).run(start);
    }

    private static final class Search {
        private final Input input;
        private final Terrain terrain;
        private final int[] heap, slot, parent, best, offsets;
        private final float[] walked, cost, score, heuristic, closest;
        private int size;

        Search(Input input) {
            this.input = input;
            terrain = input.terrain;
            int width = terrain.width, cells = terrain.columns.length;
            offsets = new int[]{width, -1, 1, -width, -width - 1, -width + 1, width - 1, width + 1};
            heap = new int[cells + 1];
            slot = new int[cells];
            parent = new int[cells];
            best = new int[input.targets.size()];
            walked = new float[cells];
            cost = new float[cells];
            score = new float[cells];
            heuristic = new float[cells];
            closest = new float[best.length];
            Arrays.fill(closest, Float.MAX_VALUE);
        }

        private void place(int index, int cell) {
            heap[index] = cell;
            slot[cell] = index;
        }

        private void rise(int index, int cell) {
            while (index > 1 && score[cell] < score[heap[index / 2]]) {
                place(index, heap[index / 2]);
                index /= 2;
            }
            place(index, cell);
        }

        private void sink(int index, int cell) {
            while (index * 2 <= size) {
                int child = index * 2;
                if (child < size && score[heap[child + 1]] <= score[heap[child]]) child++;
                if (score[heap[child]] >= score[cell]) break;
                place(index, heap[child]);
                index = child;
            }
            place(index, cell);
        }

        private float nearest(int cell) {
            int east = terrain.corner.east + cell % terrain.width, south = terrain.corner.south + cell / terrain.width;
            int height = terrain.corner.height + terrain.columns[cell];
            float minimum = Float.MAX_VALUE;
            for (int index = 0; index < best.length; index++) {
                Point goal = input.targets.get(index);
                float dx = goal.east - east, dy = goal.height - height, dz = goal.south - south;
                float distance = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (distance < closest[index]) {
                    closest[index] = distance;
                    best[index] = cell;
                }
                minimum = Math.min(minimum, distance);
            }
            return minimum;
        }

        private boolean expand(int cell) {
            int column = cell % terrain.width;
            if (column == 0 || column == terrain.width - 1 || cell < terrain.width || cell >= slot.length - terrain.width) return false;
            byte[] heights = terrain.columns;
            for (int direction = 0; direction < offsets.length; direction++) {
                int adjacent = cell + offsets[direction];
                int height = heights[adjacent];
                if (height == WALL && heights[cell] == FLOOR) continue;
                if (height != FLOOR && height != STEP) return false;
                if (slot[adjacent] < 0) continue;
                boolean diagonal = direction >= 4;
                if (diagonal) {
                    int side = heights[cell + (direction % 2 == 0 ? -1 : 1)];
                    int end = heights[cell + (direction < 6 ? -terrain.width : terrain.width)];
                    if (side < FLOOR || end < FLOOR || side > heights[cell] || end > heights[cell]) continue;
                }
                float distance = (float) Math.sqrt((diagonal ? 2 : 1) + Math.abs(height - heights[cell]));
                walked[adjacent] = walked[cell] + distance;
                float updated = cost[cell] + distance;
                if (walked[adjacent] >= input.range || slot[adjacent] != 0 && updated >= cost[adjacent]) continue;
                parent[adjacent] = cell;
                cost[adjacent] = updated;
                heuristic[adjacent] = nearest(adjacent) * 1.5f;
                float previous = score[adjacent];
                score[adjacent] = updated + heuristic[adjacent];
                if (slot[adjacent] == 0) rise(++size, adjacent);
                else if (score[adjacent] < previous) rise(slot[adjacent], adjacent);
                else sink(slot[adjacent], adjacent);
            }
            return true;
        }

        Result run(int start) {
            parent[start] = -1;
            score[start] = heuristic[start] = nearest(start);
            place(++size, start);
            int visited = 0;
            while (size > 0 && visited < input.limit - 1) {
                int cell = heap[1], tail = heap[size--];
                if (size != 0) sink(1, tail);
                slot[cell] = -1;
                visited++;
                if (!expand(cell)) return new Result(List.of(), visited);
            }
            var winners = new ArrayList<Route>();
            int gap = Integer.MAX_VALUE, length = Integer.MAX_VALUE;
            for (int index = 0; index < best.length; index++) {
                Point target = input.targets.get(index);
                int last = best[index];
                int distance = Math.abs(terrain.corner.east + last % terrain.width - target.east)
                        + Math.abs(terrain.corner.height + terrain.columns[last] - target.height)
                        + Math.abs(terrain.corner.south + last / terrain.width - target.south);
                if (distance > gap) continue;
                var nodes = new ArrayList<Step>();
                for (int cell = last; cell >= 0; cell = parent[cell]) {
                    var point = new Point(terrain.corner.east + cell % terrain.width, terrain.corner.height + terrain.columns[cell],
                            terrain.corner.south + cell / terrain.width);
                    nodes.add(new Step(point, cost[cell], heuristic[cell], score[cell], walked[cell], slot[cell] < 0 ? -1 : slot[cell] - 1, slot[cell] < 0));
                }
                if (distance == gap && nodes.size() > length) continue;
                if (distance < gap || nodes.size() < length) winners.clear();
                gap = distance;
                length = nodes.size();
                Collections.reverse(nodes);
                winners.add(new Route(target, gap, nodes));
            }
            return new Result(winners, visited);
        }
    }
}
