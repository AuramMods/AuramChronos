package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Operations;
import net.minecraft.util.LinearCongruentialGenerator;

final class ExplorerCorners implements Operations.Kernel<ExplorerCorners.Band, ExplorerCorners.Corners> {
    static final int WIDTH = 128;
    static final int ROWS = 16;
    static final int PIXELS = WIDTH * ROWS;
    static final int BANDS = WIDTH / ROWS;
    static final int RESERVATION = 8192;
    private static final double[] LOWER = squaredOffsets(.5);
    private static final double[] UPPER = squaredOffsets(-.5);

    record Band(long seed, int quartX, int quartZ) {}

    static final class Corners {
        private final byte[] values = new byte[PIXELS];

        int at(int pixel) { return values[pixel]; }
    }

    @Override public Corners compute(Band band) {
        return new Scratch().compute(band);
    }

    static final class Scratch {
        private final int[] near = new int[(WIDTH + 1) * 2];
        private final int[] far = new int[near.length];
        private Band continuation;

        Corners compute(Band band) {
            if (!band.equals(continuation)) fill(band, 0, near);
            continuation = new Band(band.seed, band.quartX, band.quartZ + ROWS);
            return scan(band, near, far);
        }
    }

    private static Corners scan(Band band, int[] near, int[] far) {
        var result = new Corners();
        for (int row = 0; row < ROWS; row++) {
            fill(band, row + 1, far);
            for (int column = 0; column < WIDTH; column++) {
                int slot = column * 2;
                double best = Double.POSITIVE_INFINITY;
                int winner = 0;
                for (int corner = 0; corner < 8; corner++) {
                    int packed = ((corner & 1) == 0 ? near : far)[slot + (corner >> 1)];
                    double distance = ((corner & 1) == 0 ? LOWER : UPPER)[packed >>> 20]
                            + ((corner & 2) == 0 ? LOWER : UPPER)[(packed >>> 10) & 1023]
                            + ((corner & 4) == 0 ? LOWER : UPPER)[packed & 1023];
                    if (distance < best) {
                        best = distance;
                        winner = corner;
                    }
                }
                result.values[row * WIDTH + column] = (byte) winner;
            }
            int[] swap = near;
            near = far;
            far = swap;
        }
        return result;
    }

    private static void fill(Band band, int row, int[] offsets) {
        int quartZ = band.quartZ + row;
        for (int slot = 0; slot < offsets.length; slot++) {
            int quartX = band.quartX + (slot >> 1);
            int quartY = (slot & 1) - 1;
            offsets[slot] = offsets(band.seed, quartX, quartY, quartZ);
        }
    }

    static int offsets(long seed, int quartX, int quartY, int quartZ) {
        long state = LinearCongruentialGenerator.next(seed, quartX);
        state = LinearCongruentialGenerator.next(state, quartY);
        state = LinearCongruentialGenerator.next(state, quartZ);
        state = LinearCongruentialGenerator.next(state, quartX);
        state = LinearCongruentialGenerator.next(state, quartY);
        state = LinearCongruentialGenerator.next(state, quartZ);
        int rawX = (int) (state >>> 24) & 1023;
        state = LinearCongruentialGenerator.next(state, seed);
        int rawY = (int) (state >>> 24) & 1023;
        state = LinearCongruentialGenerator.next(state, seed);
        int rawZ = (int) (state >>> 24) & 1023;
        return rawX | rawY << 10 | rawZ << 20;
    }

    static double[] squaredOffsets(double fraction) {
        double[] values = new double[1024];
        for (int index = 0; index < values.length; index++) {
            double delta = fraction + (index / 1024.0 - .5) * .9;
            values[index] = delta * delta;
        }
        return values;
    }
}
