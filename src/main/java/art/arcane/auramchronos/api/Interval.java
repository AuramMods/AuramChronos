package art.arcane.auramchronos.api;

import java.util.Objects;
import java.util.function.IntConsumer;

public sealed interface Interval {
    enum Rest implements Interval { UNTIL_INPUT, NEXT_TURN }

    record AtTime(long gameTime) implements Interval {}

    record Running(int deadline, IntConsumer advance) implements Interval {
        public Running {
            if (deadline < 1) throw new IllegalArgumentException("Expected a future transition");
            Objects.requireNonNull(advance);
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
