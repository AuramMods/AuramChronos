package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SignBlockEntity.class)
abstract class ChronosEditorProbe {
    @Inject(method = "tick", at = @At("HEAD"))
    private static void chronosSmoke$body(Level world, BlockPos pos, BlockState state, SignBlockEntity sign, CallbackInfo info) {
        EngineReplay.visit(sign, true);
    }

    @Inject(method = "playerIsTooFarAwayToEdit", at = @At("HEAD"))
    private void chronosSmoke$check(CallbackInfoReturnable<Boolean> info) {
        EngineReplay.effect((SignBlockEntity) (Object) this, "editor-check");
    }
}
