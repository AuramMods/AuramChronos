package art.arcane.auramchronos.smoke.mixin;

import art.arcane.auramchronos.smoke.ChronosLab;
import art.arcane.auramchronos.smoke.SearchDemand;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.behavior.AcquirePoi;
import net.minecraft.world.entity.ai.behavior.declarative.MemoryAccessor;
import org.apache.commons.lang3.mutable.MutableLong;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collector;
import java.util.stream.Stream;

@Mixin(value = AcquirePoi.class, priority = 800)
abstract class ChronosPoiProbe {
    @WrapMethod(method = {"lambda$create$6", "m_257163_"}, remap = false)
    private static boolean chronosSmoke$scan(boolean adults, MutableLong next, Long2ObjectMap<?> retries,
                                             Predicate<?> types, MemoryAccessor<?, ?> memory, Optional<?> event,
                                             ServerLevel level, PathfinderMob mob, long time, Operation<Boolean> original) {
        var sample = SearchDemand.DEADLINES && next.longValue() != 0 && next.longValue() <= time
                ? ChronosLab.observer(mob) : null;
        var demand = sample == null ? null : sample.searchDemand();
        if (demand == null) return original.call(adults, next, retries, types, memory, event, level, mob, time);
        return demand.scan(mob, retries, next, time,
                () -> original.call(adults, next, retries, types, memory, event, level, mob, time));
    }

    @Inject(method = {"lambda$create$1", "m_257159_"}, remap = false, at = @At("HEAD"))
    private static void chronosSmoke$visit(Long2ObjectMap<?> retries, long time, BlockPos position,
                                           CallbackInfoReturnable<Boolean> callback) {
        if (SearchDemand.DEADLINES) SearchDemand.visit(retries, position);
    }

    @WrapOperation(method = {"lambda$create$6", "m_257163_"}, remap = false, require = 1, at = @At(value = "INVOKE",
            target = "Ljava/util/stream/Stream;collect(Ljava/util/stream/Collector;)Ljava/lang/Object;"))
    private static Object chronosSmoke$collect(Stream<?> stream, Collector<?, ?, ?> collector, Operation<Object> original,
                                             @Local(argsOnly = true) PathfinderMob mob) {
        var sample = ChronosLab.observer(mob);
        if (sample == null) return original.call(stream, collector);
        long start = sample.clock();
        Object result = original.call(stream, collector);
        sample.collected(((Set<?>) result).size(), sample.clock() - start);
        return result;
    }
}
