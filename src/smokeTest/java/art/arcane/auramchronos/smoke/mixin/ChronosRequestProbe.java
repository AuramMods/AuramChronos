package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosLab;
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

@Mixin(value = PathNavigation.class, priority = 800)
abstract class ChronosRequestProbe {
    @Shadow @Final protected Mob mob;

    @WrapMethod(method = "createPath(Ljava/util/Set;IZIF)Lnet/minecraft/world/level/pathfinder/Path;")
    private Path chronosSmoke$request(Set<BlockPos> targets, int padding, boolean above, int tolerance, float range,
                                    Operation<Path> original) {
        var sample = ChronosLab.observer(mob);
        if (sample == null) return original.call(targets, padding, above, tolerance, range);
        boolean outer = sample.enter();
        try {
            if (!outer) return original.call(targets, padding, above, tolerance, range);
            long cpu = sample.clock();
            long start = System.nanoTime();
            Path result = original.call(targets, padding, above, tolerance, range);
            sample.complete(result, System.nanoTime() - start, sample.clock() - cpu);
            return result;
        } finally {
            sample.leave();
        }
    }
}
