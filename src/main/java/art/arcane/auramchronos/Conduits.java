package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.entity.ConduitBlockEntity;

import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class Conduits implements Machines.Fields<ConduitBlockEntity, Long, Conduits.Pulse> {
    public record Pulse(long now, boolean inspect, boolean ambient, long next) {
        long deadline(boolean active, long sound) {
            return active && sound < next ? sound + 1 : next;
        }
    }
    public interface Source {
        boolean auramchronos$frame();
        void auramchronos$activate(boolean active);
        long auramchronos$sound();
        void auramchronos$sound(long next);
    }

    private static final Traits TRAITS = new Traits(Clock.GAME_TIME_AT_CALL,
            Set.of(new Port("frame", Direction.READ, Scope.NEIGHBOR), new Port("targets", Direction.BOTH, Scope.NEIGHBOR)),
            Set.of("tickCount", "hunting", "packets"), Set.of(Effect.WRITE_COUNTER, Effect.EVENT, Effect.RNG),
            Set.of(Wake.DEADLINE, Wake.REMOVE, Wake.RELOAD), Set.of(Stop.CALLBACK, Stop.RNG));

    static Pulse pulse(long now) {
        return new Pulse(now, now % 40 == 0, now % 80 == 0, now + 40 - Math.floorMod(now, 40));
    }

    static void register(Machines machines) {
        machines.register(SCHEMA, Machines.block("minecraft:conduit"), Machines.Source.ADAPTED,
                new Family<>("conduit", Long.class, Pulse.class, TRAITS, Conduits::pulse), new Conduits());
    }

    public Class<ConduitBlockEntity> type() { return ConduitBlockEntity.class; }
    public Traits hooks() { return TRAITS; }
    public Long read(ConduitBlockEntity live) { return live.getLevel().getGameTime(); }
    public Interval commit(ConduitBlockEntity live, Pulse pulse) {
        live.tickCount++;
        var source = (Source) live;
        if (pulse.inspect) {
            boolean active = source.auramchronos$frame();
            if (active != live.isActive()) play(live, active ? SoundEvents.CONDUIT_ACTIVATE : SoundEvents.CONDUIT_DEACTIVATE);
            source.auramchronos$activate(active);
        }
        if (live.isActive()) {
            if (pulse.ambient) play(live, SoundEvents.CONDUIT_AMBIENT);
            if (pulse.now > source.auramchronos$sound()) {
                source.auramchronos$sound(pulse.now + 60 + live.getLevel().getRandom().nextInt(40));
                play(live, SoundEvents.CONDUIT_AMBIENT_SHORT);
            }
        }
        return new Interval.AtTime(pulse.deadline(live.isActive(), source.auramchronos$sound()), () -> live.tickCount++);
    }

    private static void play(ConduitBlockEntity live, SoundEvent sound) {
        live.getLevel().playSound(null, live.getBlockPos(), sound, SoundSource.BLOCKS, 1, 1);
    }
}
