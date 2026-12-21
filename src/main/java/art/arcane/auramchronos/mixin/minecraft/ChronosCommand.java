package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.CommandPulses;
import art.arcane.auramchronos.MachineEngine;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BaseCommandBlock;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CommandBlock;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(CommandBlock.class)
abstract class ChronosCommand implements CommandPulses.Executor {
    @Shadow protected abstract void execute(BlockState state, Level world, BlockPos pos, BaseCommandBlock command, boolean present);

    @Override public void auramchronos$execute(BlockState state, ServerLevel world, BlockPos pos, BaseCommandBlock command, boolean present) {
        execute(state, world, pos, command, present);
    }

    @WrapMethod(method = "neighborChanged")
    private void auramchronos$edge(BlockState state, Level world, BlockPos pos, Block source, BlockPos from,
                                   boolean moving, Operation<Void> original) {
        if (!MachineEngine.INSTALLED || !(world instanceof ServerLevel server) || state.getBlock() != (Object) this
                || !CommandPulses.handle(server, pos, state, false)) original.call(state, world, pos, source, from, moving);
    }

    @WrapMethod(method = "tick")
    private void auramchronos$pulse(BlockState state, ServerLevel world, BlockPos pos, RandomSource random, Operation<Void> original) {
        if (!MachineEngine.INSTALLED || state.getBlock() != (Object) this || !CommandPulses.handle(world, pos, state, true))
            original.call(state, world, pos, random);
    }
}

@Mixin(CommandBlockEntity.class)
abstract class ChronosCommandLink implements CommandPulses.Condition {
    @Shadow private boolean conditionMet;
    @Override public void auramchronos$condition(boolean value) { conditionMet = value; }

    @WrapMethod(method = "markConditionMet")
    private boolean auramchronos$link(Operation<Boolean> original) {
        return MachineEngine.INSTALLED && CommandPulses.chain((CommandBlockEntity) (Object) this) ? conditionMet : original.call();
    }
}
