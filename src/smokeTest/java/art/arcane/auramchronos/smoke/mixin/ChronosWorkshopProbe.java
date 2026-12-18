package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosWorkshop;
import art.arcane.auramchronos.smoke.SectionProbe;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
abstract class ChronosWorkshopProbe {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/BlockEntityTicker;tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/entity/BlockEntity;)V"))
    private void chronosSmoke$measure(BlockEntityTicker<?> ticker, Level level, BlockPos pos, BlockState state,
                                   BlockEntity machine, Operation<Void> original) {
        var cost = level instanceof ServerLevel world ? ChronosWorkshop.cost(world, machine) : null;
        long start = cost == null ? 0 : System.nanoTime();
        if (SectionProbe.ENABLED && cost != null) {
            var previous = SectionProbe.active();
            SectionProbe.set(cost.sections());
            try {
                original.call(ticker, level, pos, state, machine);
            } finally {
                SectionProbe.set(previous);
            }
        } else original.call(ticker, level, pos, state, machine);
        if (cost != null) cost.add(System.nanoTime() - start);
    }
}
