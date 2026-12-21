package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosLab;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.function.Predicate;

@Mixin(Level.class)
abstract class ChronosAreaProbe {
    @Inject(method = "getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;", at = @At("HEAD"))
    private <Target extends Entity> void chronosSmoke$query(EntityTypeTest<Entity, Target> type, AABB bounds,
            Predicate<? super Target> filter, CallbackInfoReturnable<List<Target>> info) {
        var trial = ChronosLab.engine();
        if (trial != null && (Object) this instanceof ServerLevel world) trial.areaQuery(world, bounds);
    }
}
