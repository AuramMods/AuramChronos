package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Interval;
import art.arcane.auramchronos.api.Machines;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;

import java.util.List;
import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class Hives implements Machines.Fields<BeehiveBlockEntity, Hives.State, Hives.Step> {
    public interface Bee {
        int auramchronos$age();
        int auramchronos$minimum();
        void auramchronos$advance(int turns);
    }
    public interface Nest {
        List<Bee> auramchronos$bees();
        void auramchronos$release();
    }
    enum Barrier { NONE, SKY, EXIT }
    enum Step { EMPTY, AGE, RELEASE }
    record State(int remaining, Barrier barrier) {
        Step step() { return remaining < 0 ? Step.EMPTY : remaining == 0 && barrier == Barrier.NONE ? Step.RELEASE : Step.AGE; }
    }

    private static final Traits TRAITS = new Traits(Clock.ELIGIBLE_CALL,
            Set.of(new Port("entrance", Direction.READ, Scope.NEIGHBOR), new Port("weather", Direction.READ, Scope.GLOBAL)),
            Set.of("bees", "honey", "emergency", "save"), Set.of(Effect.WRITE_COUNTER, Effect.EVENT, Effect.RNG),
            Set.of(Wake.DEADLINE, Wake.INPUT, Wake.REMOVE), Set.of(Stop.RNG, Stop.CALLBACK, Stop.COMPLETION));

    static void register(Machines machines) {
        machines.variants(SCHEMA, List.of(Machines.block("minecraft:beehive"), Machines.block("minecraft:bee_nest")),
                Machines.Source.ADAPTED, new Family<>("hive", State.class, Step.class, TRAITS, State::step), new Hives());
    }

    static int remaining(List<Bee> occupants) {
        if (occupants.isEmpty()) return -1;
        long delay = Integer.MAX_VALUE - 1L;
        for (var bee : occupants) delay = Math.min(delay, (long) bee.auramchronos$minimum() + 1 - bee.auramchronos$age());
        return (int) Math.max(0, delay);
    }

    private static BlockPos exit(BeehiveBlockEntity live) {
        return live.getBlockPos().relative(live.getBlockState().getValue(BeehiveBlock.FACING));
    }

    private static Barrier barrier(BeehiveBlockEntity live) {
        var world = live.getLevel();
        if (world.isNight() || world.isRaining()) return Barrier.SKY;
        var pos = exit(live);
        var chunk = world.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return Barrier.NONE;
        var state = chunk.getBlockState(pos);
        return (state.is(Blocks.STONE) || state.getBlock().getClass() == Block.class)
                && !state.getBlock().hasDynamicShape() && !state.getCollisionShape(world, pos).isEmpty() ? Barrier.EXIT : Barrier.NONE;
    }

    public Class<BeehiveBlockEntity> type() { return BeehiveBlockEntity.class; }
    public Traits hooks() { return TRAITS; }
    public State read(BeehiveBlockEntity live) {
        int delay = remaining(((Nest) live).auramchronos$bees());
        return new State(delay, delay == 0 ? barrier(live) : Barrier.NONE);
    }

    private static void buzz(BeehiveBlockEntity live) {
        var world = live.getLevel();
        if (world.getRandom().nextDouble() >= 0.005) return;
        var pos = live.getBlockPos();
        world.playSound(null, pos.getX() + .5, pos.getY(), pos.getZ() + .5, SoundEvents.BEEHIVE_WORK, SoundSource.BLOCKS, 1, 1);
    }

    public Interval commit(BeehiveBlockEntity live, Step step) {
        if (step == Step.EMPTY) return Interval.Rest.UNTIL_INPUT;
        var nest = (Nest) live;
        var bees = nest.auramchronos$bees();
        if (step == Step.RELEASE) nest.auramchronos$release();
        else bees.forEach(bee -> bee.auramchronos$advance(1));
        if (bees.isEmpty()) return Interval.Rest.UNTIL_INPUT;
        buzz(live);
        var next = read(live);
        if (next.remaining < 0) return Interval.Rest.UNTIL_INPUT;
        if (next.barrier != Barrier.NONE) return Interval.untilChange(turns -> bees.forEach(bee -> bee.auramchronos$advance((int) turns)));
        return Interval.after(next.remaining + 1, turns -> bees.forEach(bee -> bee.auramchronos$advance(turns)));
    }

    public void subscribe(BeehiveBlockEntity live, Interval.Handle handle) {
        var state = read(live);
        if (state.remaining < 0) return;
        handle.eachTurn(() -> buzz(live));
        if (state.barrier == Barrier.SKY) Inputs.watchClearDay(live.getLevel(), handle);
        if (state.barrier == Barrier.EXIT) Inputs.watch(live.getLevel(), exit(live), handle);
    }
}
