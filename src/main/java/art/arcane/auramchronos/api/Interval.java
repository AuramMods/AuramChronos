package art.arcane.auramchronos.api;

import java.util.Objects;
import java.util.function.IntConsumer;
import java.util.function.LongConsumer;

public sealed interface Interval {
    enum Rest implements Interval { UNTIL_INPUT, NEXT_TURN }

    record AtTime(long gameTime) implements Interval {}

    record Waiting(LongConsumer timestamp, LongConsumer elapsed) implements Interval {
        public Waiting(LongConsumer timestamp) { this(timestamp, ignored -> {}); }
        public Waiting {
            Objects.requireNonNull(timestamp);
            Objects.requireNonNull(elapsed);
        }
    }

    static Interval untilChange(LongConsumer elapsed) { return new Waiting(ignored -> {}, elapsed); }

    interface Step { void apply(int from, int through); }

    record Running(int deadline, Step advance, LongConsumer timestamp) implements Interval {
        public Running(int deadline, IntConsumer advance) { this(deadline, advance, ignored -> {}); }
        public Running(int deadline, IntConsumer advance, LongConsumer timestamp) {
            this(deadline, (from, through) -> advance.accept(through - from), timestamp);
            Objects.requireNonNull(advance);
        }
        public Running {
            if (deadline < 1) throw new IllegalArgumentException("Expected a future transition");
            Objects.requireNonNull(advance);
            Objects.requireNonNull(timestamp);
        }
    }

    static Interval after(int eligibleTurns, IntConsumer advance) {
        return eligibleTurns == 1 ? Rest.NEXT_TURN : new Running(eligibleTurns, advance);
    }

    interface Handle {
        void observe();
        void invalidate();
        boolean pending();
        void onRelease(Runnable cleanup);
        void eachTurn(Runnable effect);
    }
}
