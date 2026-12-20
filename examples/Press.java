import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Evolution;
import art.arcane.auramchronos.api.Machines;
import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class Press {
    private int energy = 100;
    private int remaining = 10;
    private int products;

    record Input(int energy, int remaining) {}
    record Run(int paidSteps) {}

    static final Traits TRAITS = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("energy", Direction.BOTH, Scope.LOCAL)), Set.of("handler", "save"),
            Set.of(Effect.WRITE_COUNTER, Effect.INVENTORY), Set.of(Wake.INPUT, Wake.DEADLINE),
            Set.of(Stop.FUEL, Stop.COMPLETION));
    static final Family<Input, Run> PRESS = new Family<>("press", Input.class, Run.class, TRAITS,
            input -> new Run(Math.min(input.remaining, input.energy / 10)));

    static final class Fields implements Machines.Fields<Press, Input, Run> {
        public Class<Press> type() { return Press.class; }
        public Traits hooks() { return TRAITS; }
        public Input read(Press live) { return new Input(live.energy, live.remaining); }
        public Interval commit(Press live, Run action) {
            if (action.paidSteps == 0) return Interval.Rest.UNTIL_INPUT;
            live.consume(1);
            if (live.remaining == 0) live.products++;
            if (action.paidSteps == 1) return Interval.Rest.UNTIL_INPUT;
            return new Evolution<>(read(live), Fields::advance, Input.class, 96, live::restore).until(action.paidSteps - 1);
        }
        static Input advance(Input anchor, int from, int through) {
            return new Input(anchor.energy - 10 * through, anchor.remaining - through);
        }
    }

    private void consume(int steps) {
        energy -= 10 * steps;
        remaining -= steps;
    }

    private void restore(Input state) {
        energy = state.energy;
        remaining = state.remaining;
    }

    public static void register(Machines machines) {
        machines.register(SCHEMA, Machines.block("example:press"), Machines.Source.AUTHORED, PRESS, new Fields());
        machines.variant(SCHEMA, Machines.block("example:steel_press"), Machines.block("example:press"),
                Machines.Source.AUTHORED, PRESS, TRAITS, new Fields());
    }

    public static void main(String[] args) {
        var builder = new Machines();
        register(builder);
        var port = builder.resolve(1).ports().get(Machines.block("example:steel_press"));
        var press = new Press();
        var run = (Interval.Running) port.transition(press);
        run.advance().apply(0, 2);
        if (press.energy != 70 || press.remaining != 7) throw new AssertionError("before step 4");
        run.advance().apply(2, 3);
        if (press.energy != 60 || press.remaining != 6) throw new AssertionError("after step 4");
        run.advance().apply(3, run.deadline() - 1);
        if (press.products != 0 || press.remaining != 1) throw new AssertionError("early output");
        if (port.transition(press) != Interval.Rest.UNTIL_INPUT || press.products != 1 || press.energy != 0)
            throw new AssertionError("completion");
        System.out.println("Press: consumed 100 energy, produced once on step 10, waiting for input");
    }
}
