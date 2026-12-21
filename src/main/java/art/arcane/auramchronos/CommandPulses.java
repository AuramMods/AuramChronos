package art.arcane.auramchronos;

import art.arcane.auramchronos.api.Inputs;
import art.arcane.auramchronos.api.Machines;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BaseCommandBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CommandBlock;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import net.minecraft.world.level.block.entity.CommandBlockEntity.Mode;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Set;

import static art.arcane.auramchronos.api.Operations.*;

public final class CommandPulses {
    private static final Traits TRAITS = new Traits(Clock.GAME_TIME_AT_CALL,
            Set.of(new Port("power", Direction.BOTH, Scope.NEIGHBOR), new Port("command", Direction.BOTH, Scope.GLOBAL)),
            Set.of("comparator", "chain", "dispatcher"), Set.of(Effect.SIGNAL, Effect.EVENT, Effect.WRITE_COUNTER),
            Set.of(Wake.INPUT, Wake.DEADLINE), Set.of(Stop.CALLBACK));

    private static Key key(Block block) {
        return new Key(Kind.BLOCK, BuiltInRegistries.BLOCK.getKey(block).toString(), "command");
    }

    static void register(Machines machines) {
        machines.variants(SCHEMA, List.of(key(Blocks.COMMAND_BLOCK), key(Blocks.REPEATING_COMMAND_BLOCK)), Machines.Source.ADAPTED,
                new Family<>("command", Input.class, Action.class, TRAITS, CommandPulses::decide),
                Machines.Event.of(Pulse.class, TRAITS, Pulse::read, Pulse::apply));
        machines.register(SCHEMA, key(Blocks.CHAIN_COMMAND_BLOCK), Machines.Source.ADAPTED,
                new Family<>("command-link", Link.class, Boolean.class, TRAITS, CommandPulses::follow),
                Machines.Event.of(CommandBlockEntity.class, TRAITS, CommandPulses::previous,
                        (live, result) -> ((Condition) live).auramchronos$condition(result)));
    }

    public interface Condition { void auramchronos$condition(boolean value); }
    public interface Executor {
        void auramchronos$execute(BlockState state, ServerLevel world, BlockPos pos, BaseCommandBlock command, boolean present);
    }

    record Link(boolean conditional, int success) {}
    static boolean follow(Link link) { return !link.conditional || link.success > 0; }
    private static Link previous(CommandBlockEntity live) {
        if (!live.isConditional()) return new Link(false, 0);
        var world = live.getLevel();
        var pos = live.getBlockPos();
        var behind = pos.relative(world.getBlockState(pos).getValue(CommandBlock.FACING).getOpposite());
        int success = world.getBlockState(behind).getBlock() instanceof CommandBlock
                && world.getBlockEntity(behind) instanceof CommandBlockEntity prior ? prior.getCommandBlock().getSuccessCount() : 0;
        return new Link(true, success);
    }

    public static boolean chain(CommandBlockEntity live) {
        return live.getClass() == CommandBlockEntity.class && live.getBlockState().is(Blocks.CHAIN_COMMAND_BLOCK)
                && Inputs.dispatch(live.getLevel(), key(Blocks.CHAIN_COMMAND_BLOCK), live);
    }

    sealed interface Input permits Power, Selected {}
    record Power(boolean wasPowered, boolean powered, boolean automatic) implements Input {}
    record Selected(boolean met, boolean conditional) implements Input {}
    enum Action { ARM, HIGH, LOW, RUN, CLEAR, HOLD }
    static Action decide(Input input) {
        if (input instanceof Power edge) {
            if (!edge.powered) return Action.LOW;
            return edge.wasPowered || edge.automatic ? Action.HIGH : Action.ARM;
        }
        var selection = (Selected) input;
        return selection.met ? Action.RUN : selection.conditional ? Action.CLEAR : Action.HOLD;
    }

    private record Pulse(ServerLevel world, BlockPos pos, BlockState state, CommandBlockEntity live, boolean selected) {
        Input read() {
            if (!selected) {
                boolean powered = world.hasNeighborSignal(pos);
                return new Power(live.isPowered(), powered, live.isAutomatic());
            }
            boolean met = live.wasConditionMet();
            return new Selected(met, !met && live.isConditional());
        }
        void apply(Action action) {
            var block = state.getBlock();
            if (!selected) {
                live.setPowered(action != Action.LOW);
                if (action == Action.ARM) {
                    live.markConditionMet();
                    world.scheduleTick(pos, block, 1);
                }
                return;
            }
            var command = live.getCommandBlock();
            boolean present = !command.getCommand().isEmpty();
            boolean repeat = live.getMode() == Mode.AUTO;
            if (repeat) live.markConditionMet();
            if (action == Action.RUN) ((Executor) block).auramchronos$execute(state, world, pos, command, present);
            else if (action == Action.CLEAR) command.setSuccessCount(0);
            if (repeat && (live.isPowered() || live.isAutomatic())) world.scheduleTick(pos, block, 1);
            world.updateNeighbourForOutputSignal(pos, block);
        }
    }

    public static boolean handle(ServerLevel world, BlockPos pos, BlockState state, boolean selected) {
        if (!state.is(Blocks.COMMAND_BLOCK) && !state.is(Blocks.REPEATING_COMMAND_BLOCK)) return false;
        if (!(world.getBlockEntity(pos) instanceof CommandBlockEntity live) || live.getClass() != CommandBlockEntity.class
                || live.getBlockState().getBlock() != state.getBlock()) return false;
        return Inputs.dispatch(world, key(state.getBlock()), new Pulse(world, pos, state, live, selected));
    }
}
