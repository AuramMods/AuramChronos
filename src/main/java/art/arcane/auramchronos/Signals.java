package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Machines;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChiseledBookShelfBlock;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.entity.ChiseledBookShelfBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ComparatorMode;

import java.util.List;
import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class Signals {
    private static final Traits TRAITS = new Traits(Clock.GAME_TIME_AT_CALL,
            Set.of(new Port("power", Direction.BOTH, Scope.NEIGHBOR)), Set.of("inventory", "neighbors", "menu"),
            Set.of(Effect.SIGNAL, Effect.EVENT, Effect.WRITE_COUNTER), Set.of(Wake.INPUT, Wake.DEADLINE), Set.of(Stop.CALLBACK));

    private static Key key(Block block, String operation) {
        return new Key(Kind.BLOCK, BuiltInRegistries.BLOCK.getKey(block).toString(), operation);
    }

    static void register(Machines machines) {
        machines.variants(SCHEMA, List.of(key(Blocks.DISPENSER, "trigger"), key(Blocks.DROPPER, "trigger")), Machines.Source.ADAPTED,
                new Family<>("trigger", Power.class, Edge.class, TRAITS, Signals::edge),
                Machines.Event.of(Trigger.class, TRAITS, Trigger::read, Trigger::apply));
        machines.register(SCHEMA, key(Blocks.LECTERN, "page-pulse"), Machines.Source.ADAPTED,
                new Family<>("page-pulse", Boolean.class, Integer.class, TRAITS, start -> start ? 2 : 0),
                Machines.Event.of(Page.class, TRAITS, Page::start, Page::apply));
        machines.register(SCHEMA, key(Blocks.CHISELED_BOOKSHELF, "occupancy"), Machines.Source.ADAPTED,
                new Family<>("occupancy", Books.class, Integer.class, TRAITS, Signals::changed),
                Machines.Event.of(Shelf.class, TRAITS, Shelf::read, Shelf::apply));
        machines.register(SCHEMA, key(Blocks.COMPARATOR, "compare"), Machines.Source.ADAPTED,
                new Family<>("compare", Sample.class, Output.class, TRAITS, Signals::compare),
                Machines.Event.of(Measure.class, TRAITS, Measure::read, (measure, result) -> measure.result = result));
    }

    record Power(boolean triggered, boolean powered) {}
    enum Edge { RISE, FALL, NONE }
    static Edge edge(Power power) {
        return power.triggered == power.powered ? Edge.NONE : power.powered ? Edge.RISE : Edge.FALL;
    }
    private record Trigger(Level world, BlockPos pos, BlockState state) {
        Power read() {
            return new Power(state.getValue(DispenserBlock.TRIGGERED), world.hasNeighborSignal(pos) || world.hasNeighborSignal(pos.above()));
        }
        void apply(Edge edge) {
            if (edge == Edge.NONE) return;
            if (edge == Edge.RISE) world.scheduleTick(pos, state.getBlock(), 4);
            world.setBlock(pos, state.setValue(DispenserBlock.TRIGGERED, edge == Edge.RISE), 4);
        }
    }

    public static boolean trigger(Level world, BlockPos pos, BlockState state) {
        return (state.is(Blocks.DISPENSER) || state.is(Blocks.DROPPER))
                && Inputs.dispatch(world, key(state.getBlock(), "trigger"), new Trigger(world, pos, state));
    }

    private record Page(Level world, BlockPos pos, BlockState state, boolean start) {
        void apply(int delay) {
            world.setBlock(pos, state.setValue(LecternBlock.POWERED, delay != 0), 3);
            world.updateNeighborsAt(pos.below(), state.getBlock());
            if (delay == 0) return;
            world.scheduleTick(pos, state.getBlock(), delay);
            world.levelEvent(1043, pos, 0);
        }
    }

    public static boolean page(Level world, BlockPos pos, BlockState state, boolean start) {
        return state.is(Blocks.LECTERN) && Inputs.dispatch(world, key(Blocks.LECTERN, "page-pulse"), new Page(world, pos, state, start));
    }

    public interface LastSlot { void auramchronos$select(int slot); }
    record Books(int previous, int current) {}
    static int changed(Books books) { return books.previous ^ books.current; }
    private record Shelf(ChiseledBookShelfBlockEntity live, int slot, BlockState state) {
        Books read() {
            int previous = 0, current = 0;
            for (int index = 0; index < ChiseledBookShelfBlock.SLOT_OCCUPIED_PROPERTIES.size(); index++) {
                if (state.getValue(ChiseledBookShelfBlock.SLOT_OCCUPIED_PROPERTIES.get(index))) previous |= 1 << index;
                if (!live.getItem(index).isEmpty()) current |= 1 << index;
            }
            return new Books(previous, current);
        }
        void apply(int mask) {
            ((LastSlot) live).auramchronos$select(slot);
            var next = state;
            for (; mask != 0; mask &= mask - 1)
                next = next.cycle(ChiseledBookShelfBlock.SLOT_OCCUPIED_PROPERTIES.get(Integer.numberOfTrailingZeros(mask)));
            live.getLevel().setBlock(live.getBlockPos(), next, 3);
        }
    }

    public static boolean books(ChiseledBookShelfBlockEntity live, int slot) {
        return live.getClass() == ChiseledBookShelfBlockEntity.class && live.getBlockState().is(Blocks.CHISELED_BOOKSHELF)
                && slot >= 0 && slot < 6 && Inputs.dispatch(live.getLevel(), key(Blocks.CHISELED_BOOKSHELF, "occupancy"),
                new Shelf(live, slot, live.getBlockState()));
    }

    public interface Reader {
        int auramchronos$front(Level world, BlockPos pos, BlockState state);
        int auramchronos$side(Level world, BlockPos pos, BlockState state);
    }
    record Sample(int front, int side, boolean subtract) {}
    public record Output(int strength, boolean powered) {}
    static Output compare(Sample sample) {
        int front = sample.front, side = sample.side;
        if (front == 0 || side > front) return new Output(0, false);
        return new Output(sample.subtract ? front - side : front, front > side || !sample.subtract);
    }
    private static final class Measure {
        private final Level world;
        private final BlockPos pos;
        private final BlockState state;
        private Output result;

        private Measure(Level world, BlockPos pos, BlockState state) {
            this.world = world;
            this.pos = pos;
            this.state = state;
        }
        Sample read() {
            var source = (Reader) state.getBlock();
            int front = source.auramchronos$front(world, pos, state);
            return new Sample(front, front == 0 ? 0 : source.auramchronos$side(world, pos, state),
                    state.getValue(ComparatorBlock.MODE) == ComparatorMode.SUBTRACT);
        }
    }
    public static Output measure(Level world, BlockPos pos, BlockState state) {
        if (!state.is(Blocks.COMPARATOR)) return null;
        var event = new Measure(world, pos, state);
        return Inputs.dispatch(world, key(Blocks.COMPARATOR, "compare"), event) ? event.result : null;
    }
}
