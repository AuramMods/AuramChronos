package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.SculkCatalystBlock;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.SculkShriekerBlock;
import net.minecraft.world.level.block.entity.ContainerOpenersCounter;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class ChronosSelectionProbe {
    @Inject(method = "tick", at = @At("HEAD"))
    private void chronosSmoke$selected(ServerLevel world, BlockPos pos, RandomSource random, CallbackInfo info) {
        EngineReplay.selected(world, pos, false);
    }
}

@Mixin({SculkSensorBlock.class, SculkCatalystBlock.class, SculkShriekerBlock.class, LecternBlock.class})
abstract class ChronosScheduledProbe {
    @Inject(method = "tick", at = @At("HEAD"))
    private void chronosSmoke$body(BlockState state, ServerLevel world, BlockPos pos, RandomSource random, CallbackInfo info) {
        EngineReplay.selected(world, pos, true);
    }
}

@Mixin(ContainerOpenersCounter.class)
abstract class ChronosViewerProbe {
    @Inject(method = "recheckOpeners", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/ContainerOpenersCounter;openerCountChanged(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)V"))
    private void chronosSmoke$nativeDecision(Level world, BlockPos pos, BlockState state, CallbackInfo info) {
        if (world instanceof ServerLevel server) EngineReplay.selected(server, pos, true);
    }
}
