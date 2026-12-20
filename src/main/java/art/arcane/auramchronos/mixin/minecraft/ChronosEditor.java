package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.api.Inputs;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SignBlockEntity.class)
abstract class ChronosEditor {
    @Inject(method = "setAllowedPlayerEditor", at = @At("HEAD"))
    private void auramchronos$editor(CallbackInfo info) { Inputs.change(this); }
}
