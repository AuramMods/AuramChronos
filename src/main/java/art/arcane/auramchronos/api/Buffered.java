package art.arcane.auramchronos.api;

public record Buffered(int remaining, int rate, int stored) {
    public int boundary() {
        if (remaining <= 0 || rate <= 0 || stored < rate) return 1;
        return Math.min(1 + (remaining - 1) / rate, stored / rate);
    }

    public int spend(int turns) {
        if (turns < 0 || turns >= boundary()) throw new IllegalArgumentException("Outside the stable run");
        return turns * rate;
    }

    public Interval untilBoundary(java.util.function.IntConsumer debit) {
        return new Evolution<>(this, Buffered::debit, Integer.class, 96, debit::accept).until(boundary());
    }

    private int debit(int from, int through) { return spend(through) - spend(from); }
}
