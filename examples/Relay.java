import art.arcane.auramchronos.api.Machines;
import java.util.List;
import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class Relay {
    private static final Key EDGE = new Key(Kind.BLOCK, "example:relay", "power-change");
    private static final Traits TRAITS = new Traits(Clock.GAME_TIME_AT_CALL,
            Set.of(new Port("redstone", Direction.BOTH, Scope.NEIGHBOR)), Set.of("neighbor"),
            Set.of(Effect.SIGNAL), Set.of(Wake.INPUT), Set.of(Stop.CALLBACK));
    private boolean powered;
    private int notifications;

    record Change(Relay relay, boolean signal) {}
    record Sample(boolean latched, boolean signal) {}
    enum Action { IGNORE, CONNECT, DISCONNECT }

    static Action decide(Sample sample) {
        if (sample.latched == sample.signal) return Action.IGNORE;
        return sample.signal ? Action.CONNECT : Action.DISCONNECT;
    }

    static void apply(Change change, Action action) {
        if (action == Action.IGNORE) return;
        change.relay.powered = action == Action.CONNECT;
        change.relay.notifications++;
    }

    public static void register(Machines machines) {
        machines.register(SCHEMA, EDGE, Machines.Source.ADAPTED,
                new Family<>("relay", Sample.class, Action.class, TRAITS, Relay::decide),
                Machines.Event.of(Change.class, TRAITS,
                        change -> new Sample(change.relay.powered, change.signal), Relay::apply));
    }

    public static void main(String[] args) {
        var builder = new Machines();
        register(builder);
        var port = builder.resolve(1).ports().get(EDGE);
        var relay = new Relay();
        for (boolean signal : List.of(false, true, true, false)) {
            if (port.transition(new Change(relay, signal)) == null || relay.powered != signal)
                throw new AssertionError("missed change");
        }
        if (port.transition(relay) != null || relay.notifications != 2)
            throw new AssertionError("extra effect or accepted foreign input");
        System.out.println("Relay: four notifications in, two edges out, no ticker");
    }
}
