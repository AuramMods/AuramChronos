package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.Chronos;
import art.arcane.auramchronos.PoiColumns;
import art.arcane.auramchronos.PoiRetryScan;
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
import net.minecraft.world.entity.npc.Villager;
import org.apache.commons.lang3.mutable.MutableLong;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collector;
import java.util.stream.Stream;

@Mixin(AcquirePoi.class)
abstract class ChronosAcquirePoi {
    @WrapMethod(method = {"lambda$create$6", "m_257163_"}, remap = false)
    private static boolean auramchronos$scan(boolean adults, MutableLong next, Long2ObjectMap<?> retries,
                                            Predicate<?> types, MemoryAccessor<?, ?> memory, Optional<?> event,
                                            ServerLevel level, PathfinderMob mob, long time, Operation<Boolean> original) {
        var runtime = next.longValue() != 0 && next.longValue() <= time ? Chronos.current(level, Chronos.Site.ROUTES) : null;
        if (runtime == null || mob.getClass() != Villager.class)
            return original.call(adults, next, retries, types, memory, event, level, mob, time);
        return runtime.routes().scan(level, (Villager) mob, retries, next, time,
                () -> original.call(adults, next, retries, types, memory, event, level, mob, time));
    }

    @Inject(method = {"lambda$create$1", "m_257159_"}, remap = false, at = @At("HEAD"))
    private static void auramchronos$visit(Long2ObjectMap<?> retries, long time, BlockPos position,
                                           CallbackInfoReturnable<Boolean> callback) {
        PoiRetryScan.visit(retries, position);
    }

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
