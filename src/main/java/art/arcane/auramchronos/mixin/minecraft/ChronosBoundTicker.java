package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Lookups;
import art.arcane.auramchronos.MachineEngine;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
abstract class ChronosBoundTicker implements MachineEngine.Binding {
    @Shadow @Final private BlockEntity blockEntity;

    @Override public BlockEntity auramchronos$subject() { return blockEntity; }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/entity/BlockEntityTicker;tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/entity/BlockEntity;)V"))
    private void auramchronos$turn(BlockEntityTicker<BlockEntity> ticker, Level level, BlockPos pos, BlockState state, BlockEntity machine, Operation<Void> original) {
        if (MachineEngine.INSTALLED) Lookups.turn(machine, () -> original.call(ticker, level, pos, state, machine));
        else original.call(ticker, level, pos, state, machine);
    }
}
