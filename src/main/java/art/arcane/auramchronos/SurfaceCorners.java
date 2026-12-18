package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Operations;

final class SurfaceCorners implements Operations.Kernel<SurfaceCorners.Strip, SurfaceCorners.Corners> {
    static final int SIZE = 128;
    static final int WIDTH = 32;
    static final int STRIPS = SIZE / WIDTH;
    static final int RESERVATION = 8192;
    private static final int STRIDE = (SIZE / 4 + 2) * 2;
    private static final double[][] SQUARES = new double[8][];

    static {
        for (int index = 0; index < SQUARES.length; index++)
            SQUARES[index] = ExplorerCorners.squaredOffsets((index - 4) * .25);
    }

    record Strip(long seed, int minX, int height, int minZ) {}

    static final class Corners {
        private final byte[] data = new byte[WIDTH * SIZE];

        int at(int column, int row) { return data[column * SIZE + row]; }
    }

    @Override public Corners compute(Strip strip) {
        int baseX = strip.minX - 2;
        int baseY = strip.height - 2;
        int baseZ = strip.minZ - 2;
        int[] grid = new int[(WIDTH / 4 + 2) * STRIDE];
        for (int column = 0; column < WIDTH / 4 + 2; column++) {
            for (int row = 0; row < STRIDE; row++) {
                grid[column * STRIDE + row] = ExplorerCorners.offsets(strip.seed,
                        (baseX >> 2) + column, (baseY >> 2) + (row & 1), (baseZ >> 2) + (row >> 1));
            }
        }
        var result = new Corners();
        int fractionY = baseY & 3;
        for (int column = 0; column < WIDTH; column++) {
            int fractionX = (baseX + column) & 3;
            int start = (((baseX & 3) + column) >> 2) * STRIDE;
            for (int row = 0; row < SIZE; row++) {
                int fractionZ = (baseZ + row) & 3;
                int slot = start + (((baseZ & 3) + row) >> 2) * 2;
                double best = Double.POSITIVE_INFINITY;
                int winner = 0;
                for (int corner = 0; corner < 8; corner++) {
                    int packed = grid[slot + (corner >> 2) * STRIDE + (corner & 1) * 2 + ((corner >> 1) & 1)];
                    double distance = SQUARES[fractionZ + 4 - (corner & 1) * 4][packed >>> 20]
                            + SQUARES[fractionY + 4 - (corner & 2) * 2][(packed >>> 10) & 1023]
                            + SQUARES[fractionX + 4 - (corner & 4)][packed & 1023];
                    if (distance < best) {
                        best = distance;
                        winner = corner;
                    }
                }
                result.data[column * SIZE + row] = (byte) winner;
            }
        }
        return result;
    }
}
