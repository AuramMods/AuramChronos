package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractFurnaceBlockEntity.class)
abstract class ChronosOvenProbe {
    @Inject(method = "burn", at = @At("RETURN"))
    private void chronosSmoke$smelt(CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ()) EngineReplay.effect((AbstractFurnaceBlockEntity) (Object) this, "smelt");
    }

    @Inject(method = "canBurn", at = @At("HEAD"))
    private void chronosSmoke$check(CallbackInfoReturnable<Boolean> result) {
        EngineReplay.effect((AbstractFurnaceBlockEntity) (Object) this, "canBurn");
    }

    @Inject(method = "serverTick", at = @At("HEAD"))
    private static void chronosSmoke$entered(Level world, BlockPos pos, BlockState state, AbstractFurnaceBlockEntity oven, CallbackInfo info) {
        EngineReplay.visit(oven, true);
    }
}
