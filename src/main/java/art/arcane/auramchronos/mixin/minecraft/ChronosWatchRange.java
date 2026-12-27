package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Patch;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** How far away somebody can be seen depends on who rides along. This is asked for every entity near a player who moves, and most carry nobody. */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
abstract class ChronosWatchRange {
    @Unique private static final Patch auramchronos$riders = Patch.named("riders");

    @WrapOperation(method = "getEffectiveRange", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getIndirectPassengers()Ljava/lang/Iterable;"))
    private Iterable<Entity> auramchronos$riders(Entity entity, Operation<Iterable<Entity>> original) {
        if (!auramchronos$riders.on() || !entity.getPassengers().isEmpty()) return original.call(entity);
        if (!auramchronos$riders.checking()) return List.of();
        long start = System.nanoTime();
        var riders = original.call(entity);
        boolean none = !riders.iterator().hasNext();
        auramchronos$riders.compare(1, System.nanoTime() - start);
        if (!none) auramchronos$riders.wrong(() -> entity + " has riders it does not list");
        return riders;
    }
}
