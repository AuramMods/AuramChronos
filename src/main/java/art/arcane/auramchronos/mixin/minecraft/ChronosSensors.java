package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Chronos;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.sensing.NearestItemSensor;
import net.minecraft.world.entity.Mob;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Comparator;
import java.util.List;

@Mixin(NearestItemSensor.class)
abstract class ChronosSensors {
    @WrapOperation(method = "doTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;)V",
            at = @At(value = "INVOKE", target = "Ljava/util/List;sort(Ljava/util/Comparator;)V", remap = false))
    private void auramchronos$order(List<Entity> candidates, Comparator<Entity> comparator, Operation<Void> original,
                             ServerLevel world, Mob observer) {
        if (observer instanceof Villager villager && observer.getClass() == Villager.class) {
            var site = Chronos.Site.FORAGE;
            var runtime = Chronos.current(villager.level(), site);
            if (runtime == null) {
                site = Chronos.Site.ITEMS;
                runtime = Chronos.current(villager.level(), site);
            }
            if (runtime != null) {
                runtime.sort(site, villager, candidates, comparator, original);
                return;
            }
        }
        original.call(candidates, comparator);
    }
}
