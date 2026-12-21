package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.Signals;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.entity.ChiseledBookShelfBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(DispenserBlock.class)
abstract class ChronosTrigger {
    @WrapMethod(method = "neighborChanged")
    private void auramchronos$trigger(BlockState state, Level world, BlockPos pos, Block neighbor, BlockPos from,
                                      boolean moving, Operation<Void> original) {
        if (!MachineEngine.INSTALLED || state.getBlock() != (Object) this || !Signals.trigger(world, pos, state))
            original.call(state, world, pos, neighbor, from, moving);
    }
}

@Mixin(LecternBlock.class)
abstract class ChronosPage {
    @WrapMethod(method = "signalPageChange")
    private static void auramchronos$page(Level world, BlockPos pos, BlockState state, Operation<Void> original) {
        if (!MachineEngine.INSTALLED || !Signals.page(world, pos, state, true)) original.call(world, pos, state);
    }
    @WrapMethod(method = "tick")
    private void auramchronos$reset(BlockState state, ServerLevel world, BlockPos pos, RandomSource random, Operation<Void> original) {
        if (!MachineEngine.INSTALLED || !Signals.page(world, pos, state, false)) original.call(state, world, pos, random);
    }
}

@Mixin(ChiseledBookShelfBlockEntity.class)
abstract class ChronosBooks implements Signals.LastSlot {
    @Shadow private int lastInteractedSlot;
    @Override public void auramchronos$select(int slot) { lastInteractedSlot = slot; }
    @WrapMethod(method = "updateState")
    private void auramchronos$books(int slot, Operation<Void> original) {
        if (!MachineEngine.INSTALLED || !Signals.books((ChiseledBookShelfBlockEntity) (Object) this, slot)) original.call(slot);
    }
}

@Mixin(ComparatorBlock.class)
abstract class ChronosCompare extends DiodeBlock implements Signals.Reader {
    protected ChronosCompare(Properties properties) { super(properties); }
    @Override public int auramchronos$front(Level world, BlockPos pos, BlockState state) { return getInputSignal(world, pos, state); }
    @Override public int auramchronos$side(Level world, BlockPos pos, BlockState state) { return getAlternateSignal(world, pos, state); }

    @WrapMethod(method = "calculateOutputSignal")
    private int auramchronos$strength(Level world, BlockPos pos, BlockState state, Operation<Integer> original) {
        var output = MachineEngine.INSTALLED && state.getBlock() == this ? Signals.measure(world, pos, state) : null;
        return output == null ? original.call(world, pos, state) : output.strength();
    }
    @WrapMethod(method = "shouldTurnOn")
    private boolean auramchronos$powered(Level world, BlockPos pos, BlockState state, Operation<Boolean> original) {
        var output = MachineEngine.INSTALLED && state.getBlock() == this ? Signals.measure(world, pos, state) : null;
        return output == null ? original.call(world, pos, state) : output.powered();
    }
}
