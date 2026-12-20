package art.arcane.auramchronos.api;

import java.util.Objects;
import java.util.function.Consumer;

public record Evolution<State, Result>(State anchor, Model<State, Result> model, Class<Result> result,
                                        int bytes, Consumer<Result> commit) implements Interval.Step {
    public interface Model<State, Result> { Result advance(State anchor, int from, int through); }

    public record Work<State, Result>(State anchor, Model<State, Result> model, int from, int through) {
        public Result compute() { return model.advance(anchor, from, through); }
    }

    public Evolution {
        Objects.requireNonNull(anchor);
        Objects.requireNonNull(model);
        Objects.requireNonNull(result);
        Objects.requireNonNull(commit);
        if (bytes < 1) throw new IllegalArgumentException("Expected a positive input and result byte bound");
    }

    public Interval until(int deadline) {
        return deadline == 1 ? Interval.Rest.NEXT_TURN : new Interval.Running(deadline, this, ignored -> {});
    }

    public Work<State, Result> detach(int from, int through) { return new Work<>(anchor, model, from, through); }

    @Override public void apply(int from, int through) { accept(model.advance(anchor, from, through)); }

    public void accept(Object answer) { commit.accept(result.cast(Objects.requireNonNull(answer))); }
}
