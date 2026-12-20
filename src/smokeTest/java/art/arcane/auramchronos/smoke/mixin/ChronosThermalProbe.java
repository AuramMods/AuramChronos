package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.EngineReplay;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "cofh.thermal.lib.common.block.entity.MachineBlockEntity", remap = false)
abstract class ChronosThermalProbe {
    @Inject(method = "tickServer", at = @At("HEAD"))
    private void chronosSmoke$entered(CallbackInfo info) { EngineReplay.visit((BlockEntity) (Object) this, true); }
}
