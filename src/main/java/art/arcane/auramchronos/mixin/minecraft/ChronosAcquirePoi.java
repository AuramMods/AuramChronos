package art.arcane.auramchronos.mixin.minecraft;

import art.arcane.auramchronos.DeferredPath;
import art.arcane.auramchronos.MachineEngine;
import art.arcane.auramchronos.Places;
import art.arcane.auramchronos.Routes;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.datafixers.util.Pair;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.behavior.AcquirePoi;
import net.minecraft.world.entity.ai.behavior.declarative.MemoryAccessor;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.level.pathfinder.Path;
import org.apache.commons.lang3.mutable.MutableLong;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collector;
import java.util.stream.Stream;

@Mixin(AcquirePoi.class)
abstract class ChronosAcquirePoi {
    @WrapMethod(method = {"lambda$create$6", "m_257163_"}, remap = false)
    private static boolean auramchronos$scan(boolean adults, MutableLong next, Long2ObjectMap<?> retries,
                                            Predicate<?> types, MemoryAccessor<?, ?> memory, Optional<?> event,
                                            ServerLevel level, PathfinderMob mob, long time, Operation<Boolean> original) {
        if (!MachineEngine.INSTALLED) return original.call(adults, next, retries, types, memory, event, level, mob, time);
        var desk = ((Routes.Navigator) mob.getNavigation()).auramchronos$desk();
        var scout = desk.scouts.get(retries);
        var search = desk.searches.get(retries);
        if (scout != null && scout.path().pending() || search != null && search.pending()) return false;
        boolean ran = original.call(adults, next, retries, types, memory, event, level, mob, time);
        // The villager comes back once it knows which places there are, and again once it knows the way to them.
        boolean waiting = desk.searches.get(retries) != null && desk.searches.get(retries) != search;
        if (desk.scouts.get(retries) != scout) waiting = true;
        else desk.scouts.remove(retries);
        if (waiting) next.setValue(time + 1);
        return ran;
    }

    @WrapOperation(method = {"lambda$create$6", "m_257163_"}, remap = false, at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/entity/ai/behavior/AcquirePoi;findPathToPois(Lnet/minecraft/world/entity/Mob;Ljava/util/Set;)Lnet/minecraft/world/level/pathfinder/Path;"))
    private static Path auramchronos$route(Mob mob, Set<?> places, Operation<Path> original, @Local(argsOnly = true) Long2ObjectMap<?> retries) {
        if (!MachineEngine.INSTALLED) return original.call(mob, places);
        var desk = ((Routes.Navigator) mob.getNavigation()).auramchronos$desk();
        var scout = desk.scouts.get(retries);
        if (scout != null) return scout.path();
        var path = original.call(mob, places);
        if (!Routes.pending(path)) return path;
        desk.scouts.put(retries, new Routes.Scout((DeferredPath) path, new HashSet<>(places)));
        places.clear();
        return null;
    }

    @WrapOperation(method = {"lambda$create$6", "m_257163_"}, remap = false, require = 1, at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/entity/ai/village/poi/PoiManager;findAllClosestFirstWithType(Ljava/util/function/Predicate;Ljava/util/function/Predicate;Lnet/minecraft/core/BlockPos;ILnet/minecraft/world/entity/ai/village/poi/PoiManager$Occupancy;)Ljava/util/stream/Stream;"))
    private static Stream<Pair<Holder<PoiType>, BlockPos>> auramchronos$search(PoiManager manager, Predicate<Holder<PoiType>> types, Predicate<BlockPos> allowed,
            BlockPos center, int range, PoiManager.Occupancy occupancy, Operation<Stream<Pair<Holder<PoiType>, BlockPos>>> original,
            @Local(argsOnly = true) ServerLevel world, @Local(argsOnly = true) PathfinderMob mob, @Local(argsOnly = true) Long2ObjectMap<?> retries) {
        if (MachineEngine.INSTALLED) {
            // It already knows the places and has come back for the way to them.
            if (((Routes.Navigator) mob.getNavigation()).auramchronos$desk().scouts.get(retries) != null) return Stream.empty();
            var found = Places.find(world, manager, mob, retries, types, allowed, center, range);
            if (found != null) return found;
        }
        return original.call(manager, types, allowed, center, range, occupancy);
    }

    @WrapOperation(method = {"lambda$create$6", "m_257163_"}, remap = false, require = 1, at = @At(value = "INVOKE",
            target = "Ljava/util/stream/Stream;collect(Ljava/util/stream/Collector;)Ljava/lang/Object;"))
    private static Object auramchronos$collect(Stream<?> stream, Collector<?, ?, ?> collector, Operation<Object> original,
                                               @Local(argsOnly = true) PathfinderMob mob, @Local(argsOnly = true) Long2ObjectMap<?> retries) {
        var scout = MachineEngine.INSTALLED ? ((Routes.Navigator) mob.getNavigation()).auramchronos$desk().scouts.get(retries) : null;
        return scout != null ? scout.places() : original.call(stream, collector);
    }
}
