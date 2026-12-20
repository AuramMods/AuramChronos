package art.arcane.auramchronos.mixin.compat;

import art.arcane.auramchronos.api.Inputs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.supermartijn642.entangled.EntangledBlockEntity", remap = false)
abstract class ChronosEntangled {
    @Inject(method = {"bind", "unbind", "readData", "updateStateAndNeighbors"}, at = @At("HEAD"))
    private void auramchronos$relink(CallbackInfo info) { Inputs.change(this); }
}
