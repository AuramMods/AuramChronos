package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.CalibratedSculkSensorBlock;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.SculkShriekerBlock;
import net.minecraft.world.level.block.SculkSpreader;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SculkCatalystBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({SculkSensorBlock.class, CalibratedSculkSensorBlock.class, SculkShriekerBlock.class})
abstract class ChronosVibrationProbe {
    @Inject(method = {"lambda$getTicker$0", "lambda$getTicker$1", "lambda$getTicker$3", "m_288182_", "m_279962_", "m_279963_"},
            at = @At("HEAD"), remap = false, require = 1, allow = 1)
    private static void chronosSmoke$body(Level world, BlockPos pos, BlockState state, @Coerce BlockEntity live, CallbackInfo info) {
        if (world instanceof ServerLevel) EngineReplay.visit(live, true);
    }
}

@Mixin(targets = {"net.minecraft.world.level.block.entity.SculkSensorBlockEntity$VibrationUser",
        "net.minecraft.world.level.block.entity.SculkShriekerBlockEntity$VibrationUser"})
abstract class ChronosReceiptProbe {
    @Inject(method = "requiresAdjacentChunksToBeTicking", at = @At("HEAD"))
    private void chronosSmoke$receive(CallbackInfoReturnable<Boolean> info) {
        EngineReplay.receipt(this);
    }
}

@Mixin(SculkCatalystBlockEntity.class)
abstract class ChronosCatalystProbe {
    @Inject(method = "serverTick", at = @At("HEAD"))
    private static void chronosSmoke$body(Level world, BlockPos pos, BlockState state, SculkCatalystBlockEntity live, CallbackInfo info) {
        EngineReplay.visit(live, true);
    }
}

@Mixin(SculkSpreader.ChargeCursor.class)
abstract class ChronosCursorProbe {
    @Inject(method = "update", at = @At("HEAD"))
    private void chronosSmoke$update(LevelAccessor world, BlockPos pos, RandomSource random, SculkSpreader spreader,
                                     boolean spread, CallbackInfo info) {
        if (world instanceof ServerLevel level && !spreader.isWorldGeneration()) EngineReplay.effect(level.getBlockEntity(pos), "cursor");
    }
}
