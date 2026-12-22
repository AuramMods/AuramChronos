package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "cofh.thermal.lib.common.block.entity.MachineBlockEntity", remap = false)
abstract class ChronosThermalProbe {
    @Inject(method = "tickServer", at = @At("HEAD"))
    private void chronosSmoke$entered(CallbackInfo info) { EngineReplay.visit((BlockEntity) (Object) this, true); }

    @Inject(method = "canProcessStart", at = @At("HEAD"))
    private void chronosSmoke$checked(CallbackInfoReturnable<Boolean> info) { EngineReplay.effect((BlockEntity) (Object) this, "check"); }

    @Inject(method = "processStart", at = @At("HEAD"))
    private void chronosSmoke$started(CallbackInfo info) { EngineReplay.effect((BlockEntity) (Object) this, "start"); }

    @Inject(method = "processFinish", at = @At("HEAD"))
    private void chronosSmoke$finished(CallbackInfo info) { EngineReplay.effect((BlockEntity) (Object) this, "finish"); }
}
