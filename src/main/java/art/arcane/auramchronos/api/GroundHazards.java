package art.arcane.auramchronos.api;

import java.util.function.IntUnaryOperator;

public final class GroundHazards implements Operations.Kernel<GroundHazards.Patch, GroundHazards.Table> {
    public static final int CELLS = 3 * 256;
    public static final int UNKNOWN = -2, CLEAR = -1;
    public static final int AIR = 1, STONE = 2, MAGMA = 3, SMOOTH_STONE = 4;
    private static final int[] OFFSETS = offsets();

    private static int[] offsets() {
        int[] offsets = new int[24];
        int next = 0;
        for (int east = -1; east <= 1; east++) {
            for (int layer = 0; layer < 3; layer++) {
                for (int south = -1; south <= 1; south++) {
                    if (east != 0 || south != 0) offsets[next++] = layer * 256 + south * 16 + east;
                }
            }
        }
        return offsets;
    }

    public static boolean interior(int center) {
        return center >= 16 && center < 240 && (center & 15) > 0 && (center & 15) < 15;
    }

    public static int scan(int center, IntUnaryOperator cells) {
        if (!interior(center)) return UNKNOWN;
        for (int offset : OFFSETS) {
            int address = center + offset;
            int code = cells.applyAsInt(address);
            if (code == MAGMA) return address;
            if (code != AIR && code != STONE && code != SMOOTH_STONE) return UNKNOWN;
        }
        return CLEAR;
    }

    public static final class Patch {
        private final byte[] cells = new byte[CELLS];

        public Patch(IntUnaryOperator source) {
            for (int address = 0; address < CELLS; address++) {
                int code = source.applyAsInt(address);
                if (code >= AIR && code <= SMOOTH_STONE) cells[address] = (byte) code;
            }
        }

        private int code(int index) { return cells[index]; }
    }

    public static final class Table {
        private final Patch source;
        private final short[] answers = new short[256];

        private Table(Patch source) {
            this.source = source;
            IntUnaryOperator cells = source::code;
            for (int center = 0; center < 256; center++) answers[center] = (short) scan(center, cells);
        }

        public int answer(int center) { return interior(center) ? answers[center] : UNKNOWN; }

        public boolean current(Patch patch, int center, IntUnaryOperator live) {
            int decision = answer(center);
            if (source != patch || decision == UNKNOWN) return false;
            for (int offset : OFFSETS) {
                int address = center + offset;
                if (source.code(address) != live.applyAsInt(address)) return false;
                if (address == decision) return true;
            }
            return decision == CLEAR;
        }
    }

    @Override public Table compute(Patch patch) { return new Table(patch); }
}
