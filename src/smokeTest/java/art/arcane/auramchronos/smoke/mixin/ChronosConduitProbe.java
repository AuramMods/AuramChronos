package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.ConduitBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(ConduitBlockEntity.class)
abstract class ChronosConduitProbe {
    @Inject(method = "serverTick", at = @At("HEAD"))
    private static void chronosSmoke$body(Level world, BlockPos pos, BlockState state, ConduitBlockEntity live, CallbackInfo info) {
        EngineReplay.visit(live, true);
    }
    @Inject(method = "updateShape", at = @At("HEAD"))
    private static void chronosSmoke$shape(Level world, BlockPos pos, List<BlockPos> frame, CallbackInfoReturnable<Boolean> info) {
        if (!world.isClientSide) EngineReplay.effect(world.getBlockEntity(pos), "shape");
    }
    @Inject(method = "applyEffects", at = @At("HEAD"))
    private static void chronosSmoke$effects(Level world, BlockPos pos, List<BlockPos> frame, CallbackInfo info) {
        EngineReplay.effect(world.getBlockEntity(pos), "effects");
    }
    @Inject(method = "updateDestroyTarget", at = @At("HEAD"))
    private static void chronosSmoke$target(Level world, BlockPos pos, BlockState state, List<BlockPos> frame,
                                            ConduitBlockEntity live, CallbackInfo info) { EngineReplay.effect(live, "target"); }
}
