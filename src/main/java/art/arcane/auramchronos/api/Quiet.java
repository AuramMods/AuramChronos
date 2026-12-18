package art.arcane.auramchronos.api;

import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class Quiet {
    public record Cooldown(int remaining, boolean locked, int eligible, long lastTime) {}
    public record Countdown(int steps, int remaining, long lastTime) {}

    public static Countdown countdown(Cooldown input) {
        if (input.remaining < -1 || input.eligible <= 0) return new Countdown(0, input.remaining, input.lastTime);
        int steps = input.locked ? input.eligible : Math.min(input.eligible, Math.max(0, input.remaining - 1));
        return new Countdown(steps, steps == 0 ? input.remaining : Math.max(0, input.remaining - steps), input.lastTime);
    }

    public static final Family<Cooldown, Countdown> COOLDOWN = new Family<>("locked-countdown", Cooldown.class, Countdown.class,
            new Traits(Clock.ELIGIBLE_CALL, Set.of(new Port("enabled", Direction.READ, Scope.LOCAL),
                    new Port("cooldown and last tick", Direction.BOTH, Scope.LOCAL)), Set.of("hopper", "save"),
                    Set.of(Effect.WRITE_COUNTER), Set.of(Wake.DEADLINE, Wake.INPUT, Wake.REMOVE),
                    Set.of(Stop.CALLBACK, Stop.CONFLICT)), (Advance<Cooldown, Countdown>) Quiet::countdown);
    public record Recipe(int burn, int progress, int duration, int eligible, int cap, boolean canCook) {}
    public enum Boundary { UNSUPPORTED, ELAPSED, CAP, FUEL, COMPLETE, BOTH }
    public record Delta(int steps, int burn, int progress, Boundary stop) {}

    public static Delta advance(Recipe input) {
        if (!input.canCook || input.burn < 1 || input.progress < 0 || input.duration <= input.progress
                || input.eligible < 0 || input.cap < 0) {
            return new Delta(0, input.burn, input.progress, Boundary.UNSUPPORTED);
        }
        int fuel = input.burn - 1, cook = input.duration - input.progress - 1;
        int steps = Math.min(Math.min(fuel, cook), Math.min(input.eligible, input.cap));
        Boundary stop = steps == input.eligible ? Boundary.ELAPSED : steps == fuel && steps == cook ? Boundary.BOTH
                : steps == fuel ? Boundary.FUEL : steps == cook ? Boundary.COMPLETE : Boundary.CAP;
        return new Delta(steps, input.burn - steps, input.progress + steps, stop);
    }

    public static final Family<Long, Boolean> DAYLIGHT = new Family<>("cadence-20", Long.class, Boolean.class,
            new Traits(Clock.GAME_TIME_AT_CALL, Set.of(new Port("game-time", Direction.READ, Scope.LOCAL)),
                    Set.of("redstone"), Set.of(), Set.of(Wake.DEADLINE), Set.of(Stop.CALLBACK)),
            (Sleep<Long>) time -> time % 20 != 0);
    public static final Family<Recipe, Delta> COOKING = new Family<>("fuelled-recipe", Recipe.class, Delta.class,
            new Traits(Clock.ELIGIBLE_CALL, Set.of(new Port("recipe and slots", Direction.READ, Scope.LOCAL),
                    new Port("progress", Direction.BOTH, Scope.LOCAL)), Set.of("menu", "automation", "vapor", "save"),
                    Set.of(Effect.WRITE_COUNTER), Set.of(Wake.INPUT, Wake.OUTPUT, Wake.OBSERVE, Wake.RELOAD, Wake.REMOVE),
                    Set.of(Stop.FUEL, Stop.COMPLETION, Stop.CALLBACK, Stop.RNG, Stop.CONFLICT)), (Advance<Recipe, Delta>) Quiet::advance);
}
