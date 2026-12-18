package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Chronos;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.sensing.NearestLivingEntitySensor;
import net.minecraft.world.entity.npc.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Comparator;
import java.util.List;

@Mixin(NearestLivingEntitySensor.class)
abstract class ChronosLivingSensor {
    @WrapOperation(method = "doTick", at = @At(value = "INVOKE", target = "Ljava/util/List;sort(Ljava/util/Comparator;)V", remap = false))
    private void auramchronos$order(List<Entity> candidates, Comparator<Entity> comparator, Operation<Void> original,
                             ServerLevel world, LivingEntity observer) {
        if (observer instanceof Villager villager && observer.getClass() == Villager.class) {
            var runtime = Chronos.current(world, Chronos.Site.LIVING);
            if (runtime != null) {
                runtime.sort(Chronos.Site.LIVING, villager, candidates, comparator, original);
                return;
            }
        }
        original.call(candidates, comparator);
    }
}
