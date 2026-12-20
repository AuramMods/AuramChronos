package art.arcane.auramchronos.mixin.compat;

import art.arcane.auramchronos.BrewingHeat;
import art.arcane.auramchronos.MachineEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "zabi.minecraft.extraalchemy.config.ModConfig", remap = false)
abstract class ChronosHeatConfig {
    @Inject(method = {"loadDefaults", "readJson"}, at = @At("RETURN"), require = 0)
    private static void auramchronos$changed(CallbackInfo info) {
        if (MachineEngine.INSTALLED) BrewingHeat.changed();
    }
}
