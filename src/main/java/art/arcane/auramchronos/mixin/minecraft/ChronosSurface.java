package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.MapSurvey;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.BiomeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(BiomeManager.class)
abstract class ChronosSurface implements MapSurvey.Scope {
    @Unique private static final int AURAMCHRONOS_SELECTED = 8;
    @Unique private volatile MapSurvey auramchronos$survey;

    @Override public MapSurvey auramchronos$exchange(MapSurvey next) {
        var previous = auramchronos$survey;
        auramchronos$survey = next;
        return previous;
    }

    @ModifyVariable(method = "getBiome", at = @At(value = "STORE", ordinal = 0), index = 14)
    private int auramchronos$nearest(int initial, BlockPos pos) {
        var survey = auramchronos$survey;
        if (survey == null || (pos.getClass() != BlockPos.class && pos.getClass() != BlockPos.MutableBlockPos.class))
            return initial;
        int corner = survey.corner(pos);
        return corner < 0 ? initial : corner | AURAMCHRONOS_SELECTED;
    }

    @ModifyVariable(method = "getBiome", at = @At(value = "STORE", ordinal = 0), index = 17)
    private int auramchronos$firstCorner(int first, @Local(index = 14) int nearest) {
        return (nearest & AURAMCHRONOS_SELECTED) == 0 ? first : 8;
    }
}
