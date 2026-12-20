package art.arcane.auramchronos;

public final class LidPath {
    private static final LidPath OPEN = new LidPath(0, true);
    private static final LidPath CLOSE = new LidPath(1, false);
    private final float[] samples = new float[12];
    private final int end;

    static LidPath from(float start, boolean opening) {
        if (opening && start == 0) return OPEN;
        if (!opening && start == 1) return CLOSE;
        return new LidPath(start, opening);
    }

    private LidPath(float start, boolean opening) {
        samples[0] = start;
        int index = 0;
        do {
            start += opening ? 0.1F : -0.1F;
            samples[++index] = Math.max(0, Math.min(1, start));
        } while (opening ? start < 1 : start > 0);
        end = index;
    }

    public int end() { return end; }
    public float at(int index) { return samples[index]; }
}
