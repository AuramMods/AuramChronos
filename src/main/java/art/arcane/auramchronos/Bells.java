package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.entity.BellBlockEntity;

import java.util.List;
import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class Bells implements Machines.Fields<BellBlockEntity, Bells.Ring, Bells.Strike> {
    public record Ring(int age, boolean shaking, int resonance, boolean sounding) {
        public boolean listening() { return age >= 5 && resonance == 0; }
    }
    public record Strike(int age, boolean shaking, boolean listen) {}
    public interface Gong {
        Ring auramchronos$ring();
        void auramchronos$strike(Strike strike);
        List<LivingEntity> auramchronos$heard();
        void auramchronos$resonate(int elapsed);
    }

    private static final Traits TRAITS = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("listeners", Direction.BOTH, Scope.NEIGHBOR)), Set.of("shake", "raid", "sound"),
            Set.of(Effect.WRITE_COUNTER, Effect.EVENT), Set.of(Wake.INPUT, Wake.DEADLINE, Wake.MOVE, Wake.RELOAD, Wake.REMOVE),
            Set.of(Stop.COMPLETION, Stop.CALLBACK));

    static Strike step(Ring state) {
        int age = state.shaking ? state.age + 1 : state.age;
        return age >= 50 ? new Strike(0, false, false) : new Strike(age, state.shaking, age >= 5 && state.resonance == 0);
    }

    static int boundary(Ring state) {
        int next = state.sounding ? 41 - state.resonance : Integer.MAX_VALUE;
        if (state.shaking) {
            next = Math.min(next, 50 - state.age);
            if (state.age < 5 && state.resonance == 0) next = Math.min(next, 5 - state.age);
        }
        return next == Integer.MAX_VALUE ? 0 : Math.max(1, next);
    }

    static void register(Machines machines) {
        machines.register(SCHEMA, Machines.block("minecraft:bell"), Machines.Source.ADAPTED,
                new Family<>("bell", Ring.class, Strike.class, TRAITS, Bells::step), new Bells());
    }

    public Class<BellBlockEntity> type() { return BellBlockEntity.class; }
    public Traits hooks() { return TRAITS; }
    public Ring read(BellBlockEntity live) { return ((Gong) live).auramchronos$ring(); }
    public Interval commit(BellBlockEntity live, Strike strike) {
        var gong = (Gong) live;
        gong.auramchronos$strike(strike);
        var state = read(live);
        int next = boundary(state);
        if (next == 0) return Interval.Rest.UNTIL_INPUT;
        return Interval.after(next, gong::auramchronos$resonate);
    }
    public void subscribe(BellBlockEntity live, Interval.Handle handle) {
        if (live.shaking) handle.eachTurn(() -> live.ticks++);
        if (!read(live).listening()) return;
        for (var entity : ((Gong) live).auramchronos$heard()) {
            if (!entity.getType().is(EntityTypeTags.RAIDERS) || entity.isRemoved()) continue;
            if (!entity.isAlive()) {
                handle.invalidate();
                return;
            }
            Inputs.watchPosition(entity, handle);
        }
    }
}
