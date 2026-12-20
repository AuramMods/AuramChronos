package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.api.Inputs;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BarrelBlockEntity.class)
abstract class ChronosBarrel {
    @Inject(method = "setItems", at = @At("HEAD"))
    private void auramchronos$replace(CallbackInfo info) { Inputs.change(this); }
}
