package art.arcane.auramchronos.api;

import java.util.List;

public final class DistanceOrder implements Operations.Kernel<DistanceOrder.Input, DistanceOrder.Order> {
    public record Point(long lifetime, double x, double y, double z) {
        double distance(Point other) {
            double dx = x - other.x, dy = y - other.y, dz = z - other.z;
            return dx * dx + dy * dy + dz * dz;
        }
    }
    public record Input(Point observer, List<Point> candidates) {
        public Input { candidates = List.copyOf(candidates); }
    }
    public static final class Order {
        private final int[] indices;
        private Order(int[] indices) { this.indices = indices; }
        public int size() { return indices.length; }
        public int index(int rank) { return indices[rank]; }
    }

    @Override public Order compute(Input input) {
        int size = input.candidates.size();
        int[] order = new int[size], scratch = new int[size];
        double[] distances = new double[size];
        for (int index = 0; index < size; index++) {
            order[index] = index;
            distances[index] = input.observer.distance(input.candidates.get(index));
        }
        for (int width = 1; width < size; width *= 2) {
            for (int start = 0; start < size; start += width * 2) {
                int middle = Math.min(start + width, size), end = Math.min(middle + width, size);
                int left = start, right = middle;
                for (int rank = start; rank < end; rank++) {
                    boolean takeLeft = right == end || left < middle
                            && Double.compare(distances[order[left]], distances[order[right]]) <= 0;
                    scratch[rank] = takeLeft ? order[left++] : order[right++];
                }
            }
            int[] swap = order;
            order = scratch;
            scratch = swap;
        }
        return new Order(order);
    }
}
