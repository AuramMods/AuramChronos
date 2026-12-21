package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Machines;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class Viewers {
    public interface Counter { void auramchronos$reconcile(Check check, Edge edge); }
    public record Counts(int before, int present) {}
    public record Check(Level world, BlockPos pos, BlockState state, Counts counts, Counter counter) {}
    public enum Edge { OPEN, CLOSE, UPDATE, STABLE }

    private static final Traits TRAITS = new Traits(Clock.GAME_TIME_AT_CALL,
            Set.of(new Port("viewers", Direction.READ, Scope.NEIGHBOR)), Set.of("menu", "lid", "power"),
            Set.of(Effect.SIGNAL, Effect.EVENT, Effect.WRITE_COUNTER), Set.of(Wake.DEADLINE), Set.of(Stop.CALLBACK));

    static Edge reconcile(Counts counts) {
        if (counts.before == counts.present) return Edge.STABLE;
        if (counts.present == 0) return Edge.CLOSE;
        return counts.before == 0 ? Edge.OPEN : Edge.UPDATE;
    }

    private static Key key(Block block) { return new Key(Kind.BLOCK, BuiltInRegistries.BLOCK.getKey(block).toString(), "recheck"); }

    static void register(Machines machines) {
        machines.variants(SCHEMA, List.of(key(Blocks.BARREL), key(Blocks.CHEST), key(Blocks.TRAPPED_CHEST), key(Blocks.ENDER_CHEST)),
                Machines.Source.ADAPTED, new Family<>("viewers", Counts.class, Edge.class, TRAITS, Viewers::reconcile),
                Machines.Event.of(Check.class, TRAITS, Check::counts, (check, edge) -> check.counter.auramchronos$reconcile(check, edge)));
    }

    public static boolean recheck(Level world, BlockPos pos, BlockState state, int before, int present, Counter counter) {
        var block = state.getBlock();
        if (block != Blocks.BARREL && block != Blocks.CHEST && block != Blocks.TRAPPED_CHEST && block != Blocks.ENDER_CHEST) return false;
        return Inputs.dispatch(world, key(block), new Check(world, pos, state, new Counts(before, present), counter));
    }
}
