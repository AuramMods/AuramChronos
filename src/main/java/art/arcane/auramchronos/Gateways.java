package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.phys.AABB;

import java.util.Set;
import java.util.function.Predicate;

import static art.arcane.auramchronos.api.Operations.*;

public final class Gateways implements Machines.Fields<TheEndGatewayBlockEntity, Gateways.State, Gateways.Action> {
    public record State(long age, int cooldown) {}
    public record Action(boolean scan, boolean attention, boolean spawning) {}
    private static final class Arrivals implements Predicate<Entity> {
        boolean occupied;
        public boolean test(Entity entity) {
            occupied = true;
            return TheEndGatewayBlockEntity.canEntityTeleport(entity);
        }
    }
    public interface Portal {
        State auramchronos$gateway();
        void auramchronos$advanceGate(int turns);
        void auramchronos$attention();
        void auramchronos$notifyGate();
    }

    private static final Traits TRAITS = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("passengers", Direction.BOTH, Scope.NEIGHBOR)), Set.of("save", "beam", "teleport"),
            Set.of(Effect.WRITE_COUNTER, Effect.EVENT, Effect.RNG, Effect.SIGNAL),
            Set.of(Wake.INPUT, Wake.MOVE, Wake.DEADLINE, Wake.REMOVE), Set.of(Stop.RNG, Stop.CALLBACK));

    static Action step(State state) {
        boolean scan = state.cooldown <= 0;
        return new Action(scan, scan && (state.age + 1) % 2400 == 0, state.age < 200);
    }

    static int next(State state) {
        int turns = state.cooldown > 0 ? state.cooldown : 2400 - Math.floorMod(state.age, 2400);
        if (state.age < 200 && state.age >= 200L - turns) turns = (int) (200 - state.age);
        if (state.age > Long.MAX_VALUE - turns) return 1;
        return turns;
    }

    static void register(Machines machines) {
        machines.register(SCHEMA, Machines.block("minecraft:end_gateway"), Machines.Source.ADAPTED,
                new Family<>("gateway", State.class, Action.class, TRAITS, Gateways::step), new Gateways());
    }

    public Class<TheEndGatewayBlockEntity> type() { return TheEndGatewayBlockEntity.class; }
    public Traits hooks() { return TRAITS; }
    public State read(TheEndGatewayBlockEntity live) { return ((Portal) live).auramchronos$gateway(); }
    public Interval commit(TheEndGatewayBlockEntity live, Action action) {
        var portal = (Portal) live;
        portal.auramchronos$advanceGate(1);
        boolean occupied = false;
        if (action.scan) {
            var world = live.getLevel();
            var pos = live.getBlockPos();
            var filter = new Arrivals();
            var arrivals = world.getEntitiesOfClass(Entity.class, new AABB(pos), filter);
            occupied = filter.occupied;
            if (!arrivals.isEmpty()) {
                var selected = arrivals.get(world.random.nextInt(arrivals.size()));
                TheEndGatewayBlockEntity.teleportEntity(world, pos, live.getBlockState(), selected, live);
            }
            if (action.attention) portal.auramchronos$attention();
        }
        if (action.spawning != live.isSpawning() || action.scan == live.isCoolingDown()) portal.auramchronos$notifyGate();
        if (!live.isCoolingDown() && (occupied || !action.scan || action.spawning != live.isSpawning()))
            return Interval.Rest.NEXT_TURN;
        return Interval.after(next(read(live)), portal::auramchronos$advanceGate);
    }

    public void subscribe(TheEndGatewayBlockEntity live, Interval.Handle handle) {
        if (!live.isCoolingDown()) Inputs.watchArea(live.getLevel(), new AABB(live.getBlockPos()), Entity.class, handle);
    }
}
