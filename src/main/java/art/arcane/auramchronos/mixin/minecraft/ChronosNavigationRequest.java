package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Chronos;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.pathfinder.Path;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.Set;

@Mixin(PathNavigation.class)
abstract class ChronosNavigationRequest {
    @Shadow @Final protected Mob mob;
    @Shadow protected Path path;

    @WrapMethod(method = "createPath(Ljava/util/Set;IZIF)Lnet/minecraft/world/level/pathfinder/Path;")
    private Path auramchronos$navigate(Set<BlockPos> targets, int padding, boolean above, int tolerance, float range,
                                Operation<Path> original) {
        var runtime = Chronos.current(mob.level(), Chronos.Site.GROUND);
        if (runtime == null) return original.call(targets, padding, above, tolerance, range);
        Path before = path;
        try (var request = runtime.navigation().enter(mob, this)) {
            Path result = original.call(targets, padding, above, tolerance, range);
            request.finish(result, before);
            return result;
        }
    }
}
