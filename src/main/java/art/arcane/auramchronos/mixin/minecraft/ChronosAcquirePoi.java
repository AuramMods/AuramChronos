package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Chronos;
import art.arcane.auramchronos.PoiColumns;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.behavior.AcquirePoi;
import net.minecraft.world.entity.npc.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Predicate;
import java.util.stream.Collector;
import java.util.stream.Stream;

@Mixin(AcquirePoi.class)
abstract class ChronosAcquirePoi {
    @WrapOperation(method = {"lambda$create$6", "m_257163_"}, remap = false, require = 1, at = @At(value = "INVOKE",
            target = "Ljava/util/stream/Stream;collect(Ljava/util/stream/Collector;)Ljava/lang/Object;"))
    private static Object auramchronos$collect(Stream<?> stream, Collector<?, ?, ?> collector, Operation<Object> original,
                                        @Local(argsOnly = true) ServerLevel world, @Local(argsOnly = true) PathfinderMob mob,
                                        @Local(argsOnly = true) Predicate<?> types) {
        if (Chronos.current(world, Chronos.Site.POI) == null || mob.getClass() != Villager.class)
            return original.call(stream, collector);
        return PoiColumns.collect(world, (Villager) mob, types, () -> original.call(stream, collector));
    }
}
