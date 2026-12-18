package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.MapGeometry;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BiomeManager.class)
abstract class ChronosGeometryProbe {
    @Inject(method = "getBiome", at = @At("HEAD"), cancellable = true)
    private void chronosSmoke$reuse(BlockPos pos, CallbackInfoReturnable<Holder<Biome>> callback) {
        if (!MapGeometry.ENABLED) return;
        var probe = MapGeometry.active(this);
        if (probe == null) return;
        var biome = probe.lookup(pos);
        if (biome != null) callback.setReturnValue(biome);
    }

    @Inject(method = "getBiome", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/biome/BiomeManager$NoiseBiomeSource;getNoiseBiome(III)Lnet/minecraft/core/Holder;"))
    private void chronosSmoke$corner(BlockPos pos, CallbackInfoReturnable<Holder<Biome>> callback,
            @Local(index = 17) int quartX, @Local(index = 18) int quartY, @Local(index = 19) int quartZ) {
        if (!MapGeometry.ENABLED) return;
        var probe = MapGeometry.active(this);
        if (probe != null) probe.computed(pos, quartX, quartY, quartZ);
    }
}
