package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ClientWatch;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class ClientHandMixin {
    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void auramchronos$hold(boolean pressed, CallbackInfo info) { if (ClientWatch.digging) info.cancel(); }
}
