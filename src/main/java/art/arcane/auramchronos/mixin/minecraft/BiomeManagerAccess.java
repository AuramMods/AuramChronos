package art.arcane.auramchronos.mixin.minecraft;

import net.minecraft.world.level.biome.BiomeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(BiomeManager.class)
public interface BiomeManagerAccess {
    @Accessor("biomeZoomSeed")
    long auramchronos$biomeZoomSeed();

    @Accessor("noiseBiomeSource")
    BiomeManager.NoiseBiomeSource auramchronos$noiseBiomeSource();
}
