package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosLab;
import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.entity.DaylightDetectorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(DaylightDetectorBlock.class)
abstract class ChronosDetectorProbe {
    @Inject(method = "tickEntity", at = @At("HEAD"))
    private static void chronosSmoke$body(Level world, BlockPos pos, BlockState state, DaylightDetectorBlockEntity detector, CallbackInfo info) {
        EngineReplay.visit(detector, true);
    }

    @Inject(method = "updateSignalStrength", at = @At("HEAD"))
    private static void chronosSmoke$update(BlockState state, Level world, BlockPos pos, CallbackInfo info) {
        if (world instanceof ServerLevel level) ChronosLab.detectorUpdate(level, pos);
        if (world instanceof ServerLevel && ChronosLab.engine() != null) EngineReplay.effect(world.getBlockEntity(pos), "signal");
    }
}
