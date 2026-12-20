package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MachineDispatch;
import art.arcane.auramchronos.MachineEngine;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import art.arcane.auramchronos.TickOrder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
abstract class ChronosBoundTicker implements MachineDispatch.Source {
    @Shadow @Final private BlockEntity blockEntity;
    @Shadow @Final private BlockEntityTicker<?> ticker;
    @Shadow private boolean loggedInvalidBlockState;
    @Unique private LevelChunk auramchronos$chunk;

    @Override public BlockEntity auramchronos$subject() { return blockEntity; }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/entity/BlockEntityTicker;tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/entity/BlockEntity;)V"))
    private boolean auramchronos$transition(BlockEntityTicker<?> installed, Level world, BlockPos pos,
                                            BlockState state, BlockEntity machine) {
        return !MachineEngine.INSTALLED || !MachineEngine.transition(machine, world, pos, state);
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void auramchronos$bind(LevelChunk chunk, BlockEntity machine, BlockEntityTicker<?> installed, CallbackInfo info) {
        auramchronos$chunk = chunk;
    }

    @Override public boolean auramchronos$skipBoundTick(Object wrapper) {
        return !loggedInvalidBlockState && MachineDispatch.skip(auramchronos$chunk, blockEntity, ticker, wrapper);
    }

    @Override public void auramchronos$wake() { MachineDispatch.wake(blockEntity); }

    @Override public TickOrder.Member auramchronos$member() {
        return blockEntity instanceof TickOrder.Member member ? member : null;
    }

    @Override public LevelChunk auramchronos$group(Level world) {
        return loggedInvalidBlockState ? null : MachineDispatch.group(world, auramchronos$chunk, blockEntity);
    }
}
