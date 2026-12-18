package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.PoiColumns;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

@Mixin(PoiManager.class)
abstract class ChronosPoiQuery {
    @ModifyArg(method = "getInSquare", index = 0, require = 1, allow = 1, at = @At(value = "INVOKE",
            target = "Ljava/util/stream/Stream;flatMap(Ljava/util/function/Function;)Ljava/util/stream/Stream;", remap = false))
    private Function<ChunkPos, Stream<PoiRecord>> auramchronos$skipEmpty(Function<ChunkPos, Stream<PoiRecord>> original,
            @Local(argsOnly = true) Predicate<?> types, @Local(argsOnly = true) PoiManager.Occupancy occupancy) {
        return PoiColumns.mapper((PoiManager) (Object) this, types, occupancy, original);
    }
}
